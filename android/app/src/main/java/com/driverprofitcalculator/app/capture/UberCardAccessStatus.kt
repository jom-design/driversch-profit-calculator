package com.driverprofitcalculator.app.capture

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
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
    } catch (e: Exception) {
        UberCaptureDiagnostics.lastStatusError = e.javaClass.simpleName
        false
    }

    /**
     * What Android stores in its enabled-services setting, read without listing any other app's
     * services. Returns (exact component of this app is stored, a different component of this app is stored).
     */
    fun storedState(context: Context): Pair<Boolean, Boolean> = try {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val components = raw.split(':').mapNotNull { ComponentName.unflattenFromString(it) }
        val exact = ComponentName(context, UberCardAccessibilityService::class.java)
        val exactFound = components.any { it == exact }
        val otherFound = components.any { it.packageName == context.packageName && it != exact }
        exactFound to otherFound
    } catch (e: Exception) {
        UberCaptureDiagnostics.lastStatusError = e.javaClass.simpleName
        false to false
    }

    fun json(context: Context): String {
        val enabled = enabledInSettings(context)
        val (storedExact, storedOtherClass) = storedState(context)
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val globalOn = try { manager?.isEnabled == true } catch (_: Exception) { false }
        val connected = UberCardAccessibilityService.connectedInProcess
        val consented = AccessibilityCapturePreferences.consented(context)
        val reason = UberCardAccessibilityService.lastReasonCode
        val outcome = UberCaptureDiagnostics.lastOutcome
        val stage = UberCaptureDiagnostics.setupStage(storedExact, storedOtherClass, enabled, connected)
        val diagnosis = UberCaptureDiagnostics.diagnose(
            enabled, connected, consented, UberCaptureDiagnostics.eventsFromUber, reason, outcome,
            storedExact = storedExact, storedOtherClass = storedOtherClass,
        )
        return JSONObject()
            .put("installed", true)
            .put("enabledInSettings", enabled)
            .put("storedExact", storedExact)
            .put("storedOtherClass", storedOtherClass)
            .put("managerGlobalEnabled", globalOn)
            .put("setupStage", stage)
            .put("connected", connected)
            .put("connectedAt", UberCaptureDiagnostics.connectedAtMillis)
            .put("connectCount", UberCaptureDiagnostics.connectCount)
            .put("unbindCount", UberCaptureDiagnostics.unbindCount)
            .put("interruptCount", UberCaptureDiagnostics.interruptCount)
            .put("lastLifecycle", UberCaptureDiagnostics.lastLifecycle)
            .put("liveFlagsOk", UberCaptureDiagnostics.liveFlagsOk)
            .put("lastStatusError", UberCaptureDiagnostics.lastStatusError)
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
            .put("lastMissingFields", UberCaptureDiagnostics.lastMissingFields)
            .put("lastIncomplete", UberCaptureDiagnostics.lastIncomplete)
            .put("lastRawValues", UberCaptureDiagnostics.lastRawValues)
            .put("diagnosis", diagnosis)
            .toString()
    }
}
