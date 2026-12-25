package com.driverprofitcalculator.app.capture

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.accessibility.AccessibilityEvent

/**
 * Read-only capture of Uber Driver offer cards. It reads visible text from the window tree and
 * hands it to the same journal and processor as notifications. It never clicks, gestures, or
 * changes anything inside Uber. It stays idle until the driver has explicitly consented.
 */
class UberCardAccessibilityService : AccessibilityService() {

    private var lastCardText: String? = null
    private var lastCardAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        connectedInProcess = true
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        connectedInProcess = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connectedInProcess = false
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != UBER_PACKAGE) return
        try {
            handleCardEvent()
        } catch (_: Exception) {
            // Only a stable code is recorded; exception text may contain screen content.
            lastReasonCode = "error"
        }
    }

    private fun handleCardEvent() {
        val now = System.currentTimeMillis()
        // Nothing is read from the window unless the driver has consented.
        val consented = AccessibilityCapturePreferences.consented(this)
        val root = if (consented) rootInActiveWindow else null
        val lines = root?.let { UberCardTextReader.readLines(it) }.orEmpty()
        val decision = UberCardPolicy.decide(consented, root != null, lines, lastCardText, lastCardAt, now)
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
                key = CARD_KEY,
                title = "",
                text = decision.text,
                postedAtMillis = now,
                isGroupSummary = false,
            ),
        )
    }

    override fun onInterrupt() = Unit

    companion object {
        const val UBER_PACKAGE = "com.ubercab.driver"
        private const val CARD_KEY = "accessibility:uber:card"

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
