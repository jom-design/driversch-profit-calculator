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

    fun json(context: Context): String = JSONObject()
        .put("installed", true)
        .put("enabledInSettings", enabledInSettings(context))
        .put("connected", UberCardAccessibilityService.connectedInProcess)
        .put("consented", AccessibilityCapturePreferences.consented(context))
        .put("lastCardAt", UberCardAccessibilityService.lastCardAtMillis)
        .put("lastReason", UberCardAccessibilityService.lastReasonCode)
        .toString()
}
