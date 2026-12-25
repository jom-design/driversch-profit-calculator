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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != UBER_PACKAGE) return
        if (!AccessibilityCapturePreferences.consented(this)) return
        val root = rootInActiveWindow ?: return
        val lines = UberCardTextReader.readLines(root)
        val cardText = UberCardTextParser.cardTextOrNull(lines) ?: return
        val now = System.currentTimeMillis()
        // Repeated events for the same card within a short window add nothing new.
        if (cardText == lastCardText && now - lastCardAt < DEBOUNCE_MS) return
        lastCardText = cardText
        lastCardAt = now
        NotificationCaptureService.submitAccessibilityEvent(
            this,
            RawNotificationEvent(
                kind = CaptureEventKind.POSTED,
                packageName = UBER_PACKAGE,
                key = CARD_KEY,
                title = "",
                text = cardText,
                postedAtMillis = now,
                isGroupSummary = false,
            ),
        )
    }

    override fun onInterrupt() = Unit

    companion object {
        const val UBER_PACKAGE = "com.ubercab.driver"
        private const val CARD_KEY = "accessibility:uber:card"
        private const val DEBOUNCE_MS = 3_000L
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
