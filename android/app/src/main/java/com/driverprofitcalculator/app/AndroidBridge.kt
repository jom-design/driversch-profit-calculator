package com.driverprofitcalculator.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.webkit.JavascriptInterface
import com.driverprofitcalculator.app.capture.BackgroundOfferAnnouncer
import com.driverprofitcalculator.app.capture.CaptureDiagnostics
import com.driverprofitcalculator.app.capture.EncryptedNotificationStore
import com.driverprofitcalculator.app.capture.EventJournal
import com.driverprofitcalculator.app.capture.NotificationCaptureService
import com.driverprofitcalculator.app.capture.NotificationSpeechPreferences
import com.driverprofitcalculator.app.capture.OfferFilterPreferences
import com.driverprofitcalculator.app.capture.ProviderPreferences
import com.driverprofitcalculator.app.capture.ProviderRegistry
import com.driverprofitcalculator.app.capture.TripAnalysisPreferences
import org.json.JSONArray
import org.json.JSONObject

class AndroidBridge(private val activity: MainActivity, private val voice: NativeVoiceController) {
    private val context: Context get() = activity
    @JavascriptInterface fun startSpeechRecognition(languageTag: String): Boolean { voice.startListening(languageTag); return true }
    @JavascriptInterface fun setVoiceLanguage(languageTag: String): Boolean { voice.setLanguage(languageTag); return true }
    @JavascriptInterface fun setSystemTheme(theme: String): Boolean { activity.applySystemTheme(theme == "light"); return true }
    @JavascriptInterface fun stopSpeechRecognition(): Boolean { voice.stopListening(); return true }
    @JavascriptInterface fun speakText(text: String): Boolean { voice.speak(text); return true }
    @JavascriptInterface fun stopSpeaking(): Boolean { voice.stopSpeaking(); return true }

    @JavascriptInterface fun getStatusJson(): String {
        val enabled = JSONArray()
        ProviderPreferences.enabledIds(context).forEach { enabled.put(it) }
        val store = EncryptedNotificationStore(context)
        return JSONObject().put("isAndroid", true).put("hasNotificationAccess", hasAccess())
            .put("enabledProviders", enabled)
            // Verified in this process: a persisted flag can outlive the listener it describes.
            .put("serviceConnected", NotificationCaptureService.listenerConnectedInProcess)
            .put("queuedEvents", EventJournal(store, CaptureDiagnostics(context)).count())
            .put("lastReceivedAt", store.lastReceivedAt())
            .put("queueHealthy", store.isHealthy())
            .put("backgroundAnnouncementsEnabled", BackgroundOfferAnnouncer.enabled(context))
            .put("notificationSpeechEnabled", NotificationSpeechPreferences.allEnabled(context))
            .put("captureCounters", CaptureDiagnostics(context).snapshotJson()).toString()
    }
    @JavascriptInterface fun getPendingNotificationsJson(): String = EncryptedNotificationStore(context).pendingJson()
    @JavascriptInterface fun getNotificationSpeechAppsJson(): String {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = context.packageManager.queryIntentActivities(launcher, 0)
            .mapNotNull { resolve ->
                val info = resolve.activityInfo?.applicationInfo ?: return@mapNotNull null
                if (info.packageName == context.packageName) return@mapNotNull null
                JSONObject()
                    .put("packageName", info.packageName)
                    .put("label", resolve.loadLabel(context.packageManager)?.toString() ?: info.packageName)
                    .put("enabled", NotificationSpeechPreferences.appEnabled(context, info.packageName))
            }
            .distinctBy { it.optString("packageName") }
            .sortedBy { it.optString("label").lowercase() }
        return JSONArray(apps).toString()
    }
    @JavascriptInterface fun setNotificationSpeechEnabled(enabled: Boolean): Boolean {
        val saved = NotificationSpeechPreferences.setAllEnabled(context, enabled)
        if (saved && !enabled) NotificationCaptureService.stopBackgroundAnnouncements()
        return saved
    }
    @JavascriptInterface fun setNotificationAppSpeechEnabled(packageName: String, enabled: Boolean): Boolean {
        val saved = NotificationSpeechPreferences.setAppEnabled(context, packageName, enabled)
        if (saved && !enabled) NotificationCaptureService.stopBackgroundAnnouncements()
        return saved
    }
    @JavascriptInterface fun acknowledgeNotification(id: String): Boolean = EncryptedNotificationStore(context).acknowledge(id)
    @JavascriptInterface fun setTripAnalysisSettings(json: String): Boolean =
        TripAnalysisPreferences(context).saveFromJson(json)
    @JavascriptInterface fun setOfferFilterSettings(json: String): Boolean =
        OfferFilterPreferences(context).saveFromJson(json)
    /** Full in-process synthetic capture pipeline test. It does not post a system notification or write a fake offer to the real inbox. */
    @JavascriptInterface fun runSyntheticUberParserTest(): String {
        val diagnostics = CaptureDiagnostics(context)
        return try {
            val fakeStore = object : com.driverprofitcalculator.app.capture.CaptureStore {
                val fingerprints = mutableMapOf<String, String>()
                var savedCount = 0
                override fun seenFingerprint(notificationId: String): String? = fingerprints[notificationId]
                override fun save(
                    payload: com.driverprofitcalculator.app.capture.NormalizedNotificationPayload,
                    fingerprint: String,
                    isUpdate: Boolean,
                ): Boolean {
                    fingerprints[payload.notificationId] = fingerprint
                    savedCount += 1
                    return true
                }
                override fun markRemoved(notificationId: String, reason: Int?) = true
            }
            val processor = com.driverprofitcalculator.app.capture.NotificationEventProcessor(
                store = fakeStore,
                isProviderEnabled = { it == "uber" },
                // Keep synthetic activity out of real received/stored/duplicate counters.
                counters = object : com.driverprofitcalculator.app.capture.CaptureCounters {
                    override fun increment(name: String) = Unit
                },
            )
            val synthetic = com.driverprofitcalculator.app.capture.RawNotificationEvent(
                kind = com.driverprofitcalculator.app.capture.CaptureEventKind.POSTED,
                packageName = "com.ubercab.driver",
                key = "synthetic-uber-diagnostic",
                title = "Ride request",
                text = "Fare: 120 EGP; pickup distance: 2 km; trip distance: 15 km; trip duration: 30 min",
                postedAtMillis = System.currentTimeMillis(),
                isGroupSummary = false,
            )
            val first = processor.process(synthetic)
            val second = processor.process(synthetic)
            val passed = first is com.driverprofitcalculator.app.capture.CaptureOutcome.Stored &&
                second is com.driverprofitcalculator.app.capture.CaptureOutcome.Duplicate &&
                fakeStore.savedCount == 1
            diagnostics.increment(if (passed) com.driverprofitcalculator.app.capture.CaptureCounterNames.SYNTHETIC_TEST_PASSED
                else com.driverprofitcalculator.app.capture.CaptureCounterNames.SYNTHETIC_TEST_FAILED)
            if (!passed) diagnostics.recordError("synthetic_test_failed")
            JSONObject().put("passed", passed).put("stage", "processor_parse_dedup")
                .put("storedOnce", fakeStore.savedCount == 1).put("duplicateRecognized", second is com.driverprofitcalculator.app.capture.CaptureOutcome.Duplicate)
                .put("syntheticOnly", true).toString()
        } catch (_: Exception) {
            diagnostics.increment(com.driverprofitcalculator.app.capture.CaptureCounterNames.SYNTHETIC_TEST_FAILED)
            diagnostics.recordError("synthetic_test_failed")
            JSONObject().put("passed", false).put("stage", "exception").put("syntheticOnly", true).toString()
        }
    }
    @JavascriptInterface fun setProviderEnabled(id: String, enabled: Boolean): Boolean =
        ProviderPreferences.setEnabled(context, id, enabled)
    @JavascriptInterface fun setBackgroundAnnouncementsEnabled(enabled: Boolean): Boolean {
        val saved = BackgroundOfferAnnouncer.setEnabled(context, enabled)
        if (saved && !enabled) NotificationCaptureService.stopBackgroundAnnouncements()
        return saved
    }
    @JavascriptInterface fun getBackgroundAnnouncementProvidersJson(): String =
        JSONArray(ProviderRegistry.providers.map { provider ->
            JSONObject().put("id", provider.id).put("label", provider.label)
                .put("enabled", BackgroundOfferAnnouncer.providerEnabled(context, provider.id))
        }).toString()
    @JavascriptInterface fun setBackgroundAnnouncementProviderEnabled(id: String, enabled: Boolean): Boolean =
        BackgroundOfferAnnouncer.setProviderEnabled(context, id, enabled)
    @JavascriptInterface fun stopBackgroundAnnouncementsNow(): Boolean {
        NotificationCaptureService.stopBackgroundAnnouncements()
        return true
    }
    @JavascriptInterface fun openNotificationAccessSettings(): Boolean = try {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) { false }

    @JavascriptInterface fun getUberCardAccessJson(): String = try {
        com.driverprofitcalculator.app.capture.UberCardAccessStatus.json(context)
    } catch (_: Exception) { "{\"installed\":true,\"lastReason\":\"error\"}" }
    @JavascriptInterface fun setUberCardConsent(enabled: Boolean): Boolean =
        com.driverprofitcalculator.app.capture.AccessibilityCapturePreferences.setConsented(context, enabled)
    @JavascriptInterface fun openAccessibilitySettings(): Boolean = try {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) { false }

    private fun hasAccess(): Boolean {
        val setting = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        val component = ComponentName(context, NotificationCaptureService::class.java).flattenToString()
        return setting.split(':').any { it.equals(component, true) }
    }
}
