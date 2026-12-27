package com.driverprofitcalculator.app.capture

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Android entry point for notification capture. It translates platform events into
 * RawNotificationEvent, journals them durably, and processes them in order on one background worker.
 * Capture works whether or not the calculator UI is open. Nothing here logs notification content.
 */
class NotificationCaptureService : NotificationListenerService() {

    companion object {
        private const val MAX_ANNOUNCEMENT_AGE_MS = 120_000L
        @Volatile private var activeAnnouncer: BackgroundOfferAnnouncer? = null
        @Volatile private var activeNotificationAnnouncer: NotificationAnnouncer? = null
        fun stopBackgroundAnnouncements() { activeAnnouncer?.stop(); activeNotificationAnnouncer?.stop() }
        /** Reads the stored analysis code for one saved offer. Returns "unknown" when it cannot be read. */
        private fun analysisRecommendationFor(rt: CaptureRuntime, notificationId: String): String = try {
            val array = org.json.JSONArray(rt.store.pendingJson())
            (0 until array.length()).firstNotNullOfOrNull { index ->
                array.optJSONObject(index)?.takeIf { it.optString("notificationId") == notificationId }
            }?.optJSONObject("analysis")?.optString("recommendation")?.takeIf { it.isNotEmpty() } ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }

        /** Shared by all service instances so posted and removed events keep their order. */
        private val worker: ExecutorService = Executors.newSingleThreadExecutor { task ->
            Thread(task, "notification-capture").apply { isDaemon = true }
        }

        private val runtimeLock = Any()
        @Volatile private var runtime: CaptureRuntime? = null

        /** One journal and processor per process, shared by notification and accessibility capture. */
        internal fun runtimeFor(context: Context): CaptureRuntime = synchronized(runtimeLock) {
            runtime ?: CaptureRuntime(context.applicationContext).also { runtime = it }
        }

        /**
         * Accessibility-derived offers join the same journal, deduplication and processing as
         * notifications. Everything runs on the single capture worker, so writes stay ordered.
         */
        fun submitAccessibilityEvent(context: Context, event: RawNotificationEvent) {
            val rt = runtimeFor(context)
            try {
                worker.execute {
                    try {
                        if (rt.journal.append(event) == null) rt.diagnostics.recordError("journal_write_failed")
                        drainJournal(rt.journal) { pending ->
                            try {
                                val outcome = rt.processor.process(pending)
                                if (pending.key.startsWith("accessibility:")) {
                                    UberCaptureDiagnostics.lastOutcome = UberCaptureDiagnostics.outcomeCode(outcome)
                                    UberCaptureDiagnostics.lastAnalysis = if (outcome is CaptureOutcome.Stored) {
                                        analysisRecommendationFor(rt, outcome.notificationId)
                                    } else "none"
                                }
                                outcome
                            } catch (_: Exception) {
                                rt.diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
                                rt.diagnostics.recordError("accessibility_process_failed")
                                null
                            }
                        }
                    } catch (_: Exception) {
                        rt.diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
                        rt.diagnostics.recordError("accessibility_drain_failed")
                    }
                }
            } catch (_: RejectedExecutionException) {
                rt.diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
                rt.diagnostics.recordError("worker_rejected")
            }
        }

        /**
         * True only while this process has an active listener connection. It is process-scoped on
         * purpose: a persisted flag can still say "connected" after the process has been killed.
         */
        @Volatile
        var listenerConnectedInProcess: Boolean = false
            private set
    }

    private val diagnostics: CaptureDiagnostics get() = runtimeFor(this).diagnostics
    private val store: EncryptedNotificationStore get() = runtimeFor(this).store
    private val journal: EventJournal get() = runtimeFor(this).journal
    private var announcer: BackgroundOfferAnnouncer? = null
    private var notificationAnnouncer: NotificationAnnouncer? = null
    private val processor: NotificationEventProcessor get() = runtimeFor(this).processor

    override fun onListenerConnected() {
        super.onListenerConnected()
        listenerConnectedInProcess = true
        ProviderPreferences.setServiceConnected(this, true)
        // Notifications already in the tray when the listener (re)connects are processed too.
        // Deduplication by fingerprint prevents duplicate processing results.
        val active = try { activeNotifications } catch (_: Exception) { null }
        active?.forEach { handle(it, CaptureEventKind.POSTED, null) }
        // Events journaled before a process death are processed now, in their original order.
        submit { drain() }
    }

    override fun onListenerDisconnected() {
        listenerConnectedInProcess = false
        ProviderPreferences.setServiceConnected(this, false)
        super.onListenerDisconnected()
        // Rebind after transient system disconnects; this does not bypass the user's authorization.
        try {
            NotificationListenerService.requestRebind(
                android.content.ComponentName(this, NotificationCaptureService::class.java),
            )
        } catch (_: Exception) {
            diagnostics.recordError("rebind_failed")
        }
    }

    override fun onDestroy() {
        listenerConnectedInProcess = false
        announcer?.shutdown()
        notificationAnnouncer?.shutdown()
        if (activeAnnouncer === announcer) activeAnnouncer = null
        if (activeNotificationAnnouncer === notificationAnnouncer) activeNotificationAnnouncer = null
        announcer = null
        notificationAnnouncer = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn, CaptureEventKind.POSTED, null)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        if (sbn != null) handle(sbn, CaptureEventKind.REMOVED, reason)
    }

    /**
     * Copies the platform event on the listener callback (cheap), then hands it to the worker.
     * Journaling, parsing, analysis and encrypted storage never run on the callback thread.
     */
    private fun handle(sbn: StatusBarNotification, kind: CaptureEventKind, reason: Int?) {
        if (kind == CaptureEventKind.POSTED) diagnostics.recordListenerEvent(sbn.packageName, sbn.postTime)
        val event: RawNotificationEvent
        try {
            event = toRawEvent(sbn, kind, reason) ?: run {
                diagnostics.increment(CaptureCounterNames.EMPTY_PAYLOAD)
                return
            }
        } catch (_: Exception) {
            // Only a stable error code is recorded; exception messages may contain private content.
            diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
            diagnostics.recordError("event_copy_failed")
            return
        }
        submit { accept(event) }
    }

    /** Runs on the worker: journal first, then process everything pending in order. */
    private fun accept(event: RawNotificationEvent) {
        if (journal.append(event) == null) {
            // Not journaled: it is still processed now, but a process death before that would lose it.
            diagnostics.recordError("journal_write_failed")
            processSafely(event)
        }
        drain()
    }

    /** Processes every journaled event in order. A failed event is retried, then dropped with a counter. */
    private fun drain() {
        drainJournal(journal) { event ->
            try {
                processAndAnnounce(event)
            } catch (_: Exception) {
                // Counted without the message: exception text may contain notification content.
                diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
                diagnostics.recordError("journal_drain_failed")
                null
            }
        }
    }

    private fun processAndAnnounce(event: RawNotificationEvent): CaptureOutcome {
        if (event.kind == CaptureEventKind.POSTED &&
            NotificationSpeechPreferences.shouldSpeak(this, event.packageName)) {
            val text = event.text.take(4000)
            val title = event.title.take(500)
            val appLabel = try {
                val info = packageManager.getApplicationInfo(event.packageName, 0)
                packageManager.getApplicationLabel(info).toString()
            } catch (_: Exception) { event.packageName }
            if (NotificationSpeechText.hasContent(title, text)) {
                val speaker = notificationAnnouncer ?: NotificationAnnouncer(this).also {
                    notificationAnnouncer = it
                    activeNotificationAnnouncer = it
                }
                speaker.announce(event.key + ":" + event.postedAtMillis, event.packageName, appLabel, title, text)
            }
        }
        val outcome = processor.process(event)
        val isRecentPost = event.postedAtMillis > 0L &&
            System.currentTimeMillis() - event.postedAtMillis <= MAX_ANNOUNCEMENT_AGE_MS
        if (event.kind == CaptureEventKind.POSTED && isRecentPost && outcome is CaptureOutcome.Stored) {
            val payload = try {
                val array = org.json.JSONArray(store.pendingJson())
                (0 until array.length()).firstNotNullOfOrNull { index ->
                    array.optJSONObject(index)?.takeIf { it.optString("notificationId") == outcome.notificationId }
                }
            } catch (_: Exception) { null }
            val providerId = payload?.optJSONObject("offer")?.optString("provider").orEmpty()
            if (payload != null && BackgroundOfferAnnouncer.enabled(this, providerId)) {
                val speaker = announcer ?: BackgroundOfferAnnouncer(this).also {
                    announcer = it
                    activeAnnouncer = it
                }
                speaker.announce(outcome.notificationId, payload)
            }
        }
        return outcome
    }

    private fun processSafely(event: RawNotificationEvent) {
        try {
            processAndAnnounce(event)
        } catch (_: Exception) {
            diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
            diagnostics.recordError("process_failed")
        }
    }

    private fun submit(task: Runnable) {
        try {
            worker.execute(task)
        } catch (_: RejectedExecutionException) {
            diagnostics.increment(CaptureCounterNames.PROCESSING_EXCEPTION)
            diagnostics.recordError("worker_rejected")
        }
    }

    private fun toRawEvent(sbn: StatusBarNotification, kind: CaptureEventKind, reason: Int?): RawNotificationEvent? {
        val notification: Notification = sbn.notification ?: return null
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val isMessaging = extras?.containsKey(Notification.EXTRA_MESSAGES) == true ||
            extras?.containsKey(Notification.EXTRA_HISTORIC_MESSAGES) == true
        val bundledLines = if (!isMessaging) extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.take(12)?.joinToString("\n") { it.toString() }.orEmpty() else ""
        return RawNotificationEvent(
            kind = kind,
            packageName = sbn.packageName,
            key = sbn.key ?: (sbn.packageName + ":" + sbn.id),
            title = title,
            // Expanded text is preferred; ordinary text is the fallback for short notifications.
            text = listOf(bigText, text, bundledLines).firstOrNull { it.isNotBlank() }.orEmpty().take(4000),
            postedAtMillis = sbn.postTime,
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            isMessaging = isMessaging,
            removeReason = reason,
        )
    }
}

/** Process-wide capture objects. Built from the application context so every entry point shares them. */
internal class CaptureRuntime(context: Context) {
    val diagnostics = CaptureDiagnostics(context)
    val store = EncryptedNotificationStore(context)
    val journal = EventJournal(store, diagnostics)
    val processor = NotificationEventProcessor(
        store = store,
        isProviderEnabled = { id -> ProviderPreferences.enabled(context, id) },
        counters = diagnostics,
        analysisConfig = { TripAnalysisPreferences(context).load() },
        filterRules = { OfferFilterPreferences(context).load() },
        onStored = { payload -> InstantDecisionNotifier.show(context, payload) },
    )
}
