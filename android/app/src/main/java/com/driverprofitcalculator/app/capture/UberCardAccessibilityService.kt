package com.driverprofitcalculator.app.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Read-only capture of Uber Driver offer cards. It reads visible text from Uber windows and hands
 * it to the same journal and processor as notifications. It never clicks, gestures, or changes
 * anything inside Uber. It reads nothing until the driver has explicitly consented.
 */
class UberCardAccessibilityService : AccessibilityService() {

    private var lastCardText: String? = null
    private var lastCardAt = 0L

    override fun onCreate() {
        super.onCreate()
        UberCaptureDiagnostics.lastLifecycle = "created"
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connectedInProcess = true
        UberCaptureDiagnostics.connectedAtMillis = System.currentTimeMillis()
        UberCaptureDiagnostics.connectCount += 1
        // Checks the live config Android applied, not just the XML file.
        UberCaptureDiagnostics.liveFlagsOk =
            (serviceInfo?.flags ?: 0) and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS != 0
        UberCaptureDiagnostics.lastLifecycle = "connected"
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        connectedInProcess = false
        UberCaptureDiagnostics.unbindCount += 1
        UberCaptureDiagnostics.lastLifecycle = "unbound"
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connectedInProcess = false
        UberCaptureDiagnostics.lastLifecycle = "destroyed"
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != UBER_PACKAGE) return
        UberCaptureDiagnostics.eventsFromUber += 1
        UberCaptureDiagnostics.lastEventAtMillis = System.currentTimeMillis()
        UberCaptureDiagnostics.lastEventType = AccessibilityEvent.eventTypeToString(event.eventType)
        try {
            handleCardEvent()
        } catch (_: Exception) {
            // Only a stable code is recorded; exception text may contain screen content.
            lastReasonCode = "error"
        }
    }

    private fun handleCardEvent() {
        val now = System.currentTimeMillis()
        val consented = AccessibilityCapturePreferences.consented(this)
        // Nothing is read from any window unless the driver has consented.
        val roots = if (consented) uberRoots() else emptyList()
        val reads = roots.map { UberCardTextReader.readLines(it) }
        val lines = reads.flatMap { it.lines }
        UberCaptureDiagnostics.lastWindowCount = roots.size
        UberCaptureDiagnostics.lastNodeCount = reads.sumOf { it.nodeCount }
        UberCaptureDiagnostics.lastLineCount = lines.size
        UberCaptureDiagnostics.lastTruncated = reads.any { it.truncated }
        val fields = UberCardOfferExtractor.extract(lines)
        UberCaptureDiagnostics.lastFareCandidates = fields.fareCandidates
        UberCaptureDiagnostics.lastFareFound = fields.fareEgp != null
        UberCaptureDiagnostics.lastTripKmFound = fields.tripKm != null
        UberCaptureDiagnostics.lastPickupKmFound = fields.pickupKm != null
        UberCaptureDiagnostics.lastTripMinutesFound = fields.tripMinutes != null
        UberCaptureDiagnostics.lastUnlabelledValues = fields.rawUnlabelledKm.size + fields.rawUnlabelledMinutes.size
        val missing = fields.missingFields()
        UberCaptureDiagnostics.lastMissingFields = missing.joinToString(",").ifEmpty { "none" }
        UberCaptureDiagnostics.lastIncomplete = !fields.isComplete
        UberCaptureDiagnostics.lastRawValues = listOf(
            "fares" to fields.rawFares, "tripKm" to fields.rawTripKm, "pickupKm" to fields.rawPickupKm,
            "tripMin" to fields.rawTripMinutes, "pickupMin" to fields.rawPickupMinutes,
            "unlabelledKm" to fields.rawUnlabelledKm, "unlabelledMin" to fields.rawUnlabelledMinutes,
            "hours" to fields.rawHours,
        ).joinToString(" ") { (name, values) -> "$name=${values.joinToString("|")}" }
        val decision = UberCardPolicy.decide(consented, roots.isNotEmpty(), lines, lastCardText, lastCardAt, now)
        lastReasonCode = decision.reason.code
        if (decision.reason != UberCardReason.SUBMITTED || decision.text == null) return
        lastCardText = decision.text
        lastCardAt = now
        lastCardAtMillis = now
        NotificationCaptureService.submitAccessibilityEvent(
            this,
            RawNotificationEvent(
                kind = CaptureEventKind.POSTED,
                packageName = UBER_PACKAGE,
                key = cardKeyFor(decision.text),
                title = "",
                text = decision.text,
                postedAtMillis = now,
                isGroupSummary = false,
            ),
        )
    }

    /**
     * Every window that belongs to Uber. An offer card can sit in its own window, so the active
     * window alone is not enough. Requires flagRetrieveInteractiveWindows in the service config.
     */
    @Suppress("DEPRECATION")
    private fun uberRoots(): List<AccessibilityNodeInfo> {
        val found = ArrayList<AccessibilityNodeInfo>()
        val windowList = try { windows } catch (_: Exception) { null }.orEmpty()
        for (window in windowList) {
            val root = window.root ?: continue
            if (root.packageName?.toString() == UBER_PACKAGE) found += root else root.recycle()
        }
        if (found.isEmpty()) {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() == UBER_PACKAGE) found += active
        }
        return found
    }

    override fun onInterrupt() {
        UberCaptureDiagnostics.interruptCount += 1
        UberCaptureDiagnostics.lastLifecycle = "interrupted"
    }

    companion object {
        const val UBER_PACKAGE = "com.ubercab.driver"
        private const val CARD_KEY_PREFIX = "accessibility:uber:card:"

        /**
         * One store id per distinct card. The store keys pending offers and acknowledgements by id, so a
         * shared constant key would let a newer card replace an older one the app has not imported yet.
         * An identical card keeps the same key, so re-delivery is still detected as a duplicate.
         */
        internal fun cardKeyFor(text: String): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return CARD_KEY_PREFIX + digest.joinToString("") { "%02x".format(it) }.take(32)
        }

        /** Process-scoped state for the settings screen. Set only by the service lifecycle. */
        @Volatile var connectedInProcess: Boolean = false
            internal set
        @Volatile var lastCardAtMillis: Long = 0L
            internal set
        @Volatile var lastReasonCode: String = "not_started"
            internal set
    }
}

/** Explicit, revocable consent for reading app screens. Off until the driver turns it on. */
object AccessibilityCapturePreferences {
    private const val PREFS = "accessibility_capture"
    private const val KEY_CONSENTED = "uber_card_consent_v1"

    fun consented(context: Context): Boolean =
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CONSENTED, false)
        } catch (_: Exception) {
            false
        }

    fun setConsented(context: Context, value: Boolean): Boolean =
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CONSENTED, value).commit()
        } catch (_: Exception) {
            false
        }
}
