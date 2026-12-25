package com.driverprofitcalculator.app.capture

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.Locale

/** Optional, privacy-preserving spoken alert for newly captured offers. Disabled by default. */
class BackgroundOfferAnnouncer(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var initFinished = false
    private var pending: Triple<String, String, String>? = null

    init {
        main.post { engine = TextToSpeech(appContext, this) }
    }

    fun announce(notificationId: String, payload: JSONObject) {
        val providerId = payload.optJSONObject("offer")?.optString("provider").orEmpty()
        if (!enabled(appContext, providerId) || notificationId.isBlank()) return
        val announcementKey = notificationId + ":" + payload.optString("postedAt", payload.optString("capturedAt"))
        val recentIds = prefs.getString(KEY_RECENT_IDS, "").orEmpty().split("|")
        if (announcementKey in recentIds) return
        val text = BackgroundOfferSpeech.build(payload) ?: return
        main.post {
            if (!enabled(appContext, providerId) || announcementKey in prefs.getString(KEY_RECENT_IDS, "").orEmpty().split("|")) return@post
            if (ready) speak(announcementKey, text, providerId) else if (!initFinished) pending = Triple(announcementKey, text, providerId)
        }
    }

    override fun onInit(status: Int) {
        main.post {
            initFinished = true
            if (status != TextToSpeech.SUCCESS) { ready = false; pending = null; return@post }
            val result = engine?.setLanguage(Locale.forLanguageTag("ar-EG")) ?: TextToSpeech.ERROR
            ready = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED && result != TextToSpeech.ERROR
            if (!ready) { pending = null; return@post }
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = Unit
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = Unit
            })
            pending?.also { pending = null; if (enabled(appContext, it.third)) speak(it.first, it.second, it.third) }
        }
    }

    private fun speak(id: String, text: String, providerId: String) {
        if (!enabled(appContext, providerId)) return
        // Persist the deduplication marker before handing text to the platform TTS engine.
        val recent = prefs.getString(KEY_RECENT_IDS, "").orEmpty().split("|").filter { it.isNotBlank() }
        if (id in recent) return
        val updated = (recent + id).takeLast(MAX_RECENT_IDS).joinToString("|")
        if (!prefs.edit().putString(KEY_RECENT_IDS, updated).commit()) return
        engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "offer-" + id.hashCode())
    }

    fun stop() {
        main.post {
            pending = null
            engine?.stop()
        }
    }

    fun shutdown() {
        main.post {
            pending = null
            engine?.stop()
            engine?.shutdown()
            engine = null
            ready = false
        }
    }

    companion object {
        private const val PREFERENCES = "background_offer_announcements"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_RECENT_IDS = "recent_announced_ids"
        private const val MAX_RECENT_IDS = 100

        fun enabled(context: Context): Boolean =
            context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

        fun enabled(context: Context, providerId: String): Boolean {
            if (providerId !in setOf("uber", "careem", "didi", "indrive")) return false
            val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_ENABLED, false) && prefs.getBoolean("provider:$providerId", true)
        }

        fun providerEnabled(context: Context, providerId: String): Boolean =
            providerId in setOf("uber", "careem", "didi", "indrive") &&
                context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .getBoolean("provider:$providerId", true)

        fun setProviderEnabled(context: Context, providerId: String, enabled: Boolean): Boolean {
            if (providerId !in setOf("uber", "careem", "didi", "indrive")) return false
            return context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putBoolean("provider:$providerId", enabled).commit()
        }

        fun setEnabled(context: Context, enabled: Boolean): Boolean =
            context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).commit()
    }
}

/** Speaks only explicit extracted values. It never reads raw notification text or invents missing fields. */
internal object BackgroundOfferSpeech {
    fun build(payload: JSONObject): String? {
        val offer = payload.optJSONObject("offer") ?: return null
        val provider = when (offer.optString("provider")) {
            "uber" -> "أوبر"
            "careem" -> "كريم"
            "didi" -> "ديدي"
            "indrive" -> "إن درايف"
            else -> return null
        }
        val parts = mutableListOf("عرض رحلة جديد من $provider")
        appendField(parts, offer, "fare", "الأجرة", "جنيه")
        appendField( parts, offer, "pickupDistanceKm", "مسافة الوصول", "كيلومتر")
        appendField(parts, offer, "distanceKm", "مسافة الرحلة", "كيلومتر")
        appendField(parts, offer, "pickupMinutes", "وقت الوصول", "دقيقة")
        appendField(parts, offer, "durationMinutes", "مدة الرحلة", "دقيقة")
        if (parts.size == 1) return null
        return parts.joinToString("، ")
    }

    private fun appendField(parts: MutableList<String>, offer: JSONObject, key: String, label: String, unit: String) {
        val field = offer.optJSONObject(key) ?: return
        if (!field.has("value") || field.isNull("value")) return
        val value = field.optDouble("value", Double.NaN)
        if (!value.isFinite() || value < 0.0 || value >= 1e9) return
        val rounded = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.US, "%.1f", value)
        parts += "$label $rounded $unit"
    }
}
