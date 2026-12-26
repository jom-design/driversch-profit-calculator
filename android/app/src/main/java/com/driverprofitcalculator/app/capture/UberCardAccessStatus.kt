package com.driverprofitcalculator.app.capture

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import org.json.JSONObject

/** Status the settings screen shows. "Enabled" means Android itself reports the service as enabled. */
internal object UberCardAccessStatus {

    /** True only when Android's accessibility manager lists this service as enabled. */
    fun enabledInSettings(context: Context): Boolean = try {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        manager?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty().any { info ->
            val service = info.resolveInfo?.serviceInfo
            service != null && service.packageName == context.packageName &&
                service.name == UberCardAccessibilityService::class.java.name
        }
    } catch (_: Exception) {
        false
    }

    fun json(context: Context): String {
        val enabled = enabledInSettings(context)
        val connected = UberCardAccessibilityService.connectedInProcess
        val consented = AccessibilityCapturePreferences.consented(context)
        val reason = UberCardAccessibilityService.lastReasonCode
        val outcome = UberCaptureDiagnostics.lastOutcome
        val diagnosis = UberCaptureDiagnostics.diagnose(
            enabled, connected, consented, UberCaptureDiagnostics.eventsFromUber, reason, outcome,
        )
        return JSONObject()
            .put("installed", true)
            .put("enabledInSettings", enabled)
            .put("connected", connected)
            .put("consented", consented)
            .put("lastCardAt", UberCardAccessibilityService.lastCardAtMillis)
            .put("lastReason", reason)
            .put("eventsFromUber", UberCaptureDiagnostics.eventsFromUber)
            .put("lastEventAt", UberCaptureDiagnostics.lastEventAtMillis)
            .put("lastEventType", UberCaptureDiagnostics.lastEventType)
            .put("lastWindowCount", UberCaptureDiagnostics.lastWindowCount)
            .put("lastNodeCount", UberCaptureDiagnostics.lastNodeCount)
            .put("lastLineCount", UberCaptureDiagnostics.lastLineCount)
            .put("lastTruncated", UberCaptureDiagnostics.lastTruncated)
            .put("lastOutcome", outcome)
            .put("lastAnalysis", UberCaptureDiagnostics.lastAnalysis)
            .put("lastFareFound", UberCaptureDiagnostics.lastFareFound)
            .put("lastFareCandidates", UberCaptureDiagnostics.lastFareCandidates)
            .put("lastTripKmFound", UberCaptureDiagnostics.lastTripKmFound)
            .put("lastPickupKmFound", UberCaptureDiagnostics.lastPickupKmFound)
            .put("lastTripMinutesFound", UberCaptureDiagnostics.lastTripMinutesFound)
            .put("lastUnlabelledValues", UberCaptureDiagnostics.lastUnlabelledValues)
            .put("diagnosis", diagnosis)
            .toString()
    }
}
