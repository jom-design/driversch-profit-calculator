package com.driverprofitcalculator.app.capture

import android.content.Context
import org.json.JSONObject

/**
 * Persistent aggregate counters for the capture pipeline. Stores integers only,
 * never notification text, package-level trip details or identifiers.
 */
class CaptureDiagnostics(context: Context) : CaptureCounters {
    private val prefs = context.getSharedPreferences("capture_diagnostics", Context.MODE_PRIVATE)

    @Synchronized override fun increment(name: String) {
        if (name !in CaptureCounterNames.ALL) return
        val current = prefs.getLong(name, 0L)
        prefs.edit().putLong(name, current + 1).apply()
    }

    @Synchronized fun recordListenerEvent(packageName: String, postedAtMillis: Long) {
        increment(CaptureCounterNames.LISTENER_RECEIVED)
        val providerCounter = when (packageName) {
            "com.ubercab.driver" -> CaptureCounterNames.UBER_RECEIVED
            "com.careem.adma" -> CaptureCounterNames.CAREEM_RECEIVED
            "com.didiglobal.driver" -> CaptureCounterNames.DIDI_RECEIVED
            "sinet.startup.inDriver" -> CaptureCounterNames.INDRIVE_RECEIVED
            else -> null
        }
        if (providerCounter != null) increment(providerCounter)
        if (postedAtMillis > 0L) prefs.edit().putLong("lastEventAtMillis", postedAtMillis).apply()
    }

    @Synchronized fun recordError(code: String) {
        val safeCode = code.takeIf { it in SAFE_ERROR_CODES } ?: "unknown_error"
        prefs.edit()
            .putLong("lastErrorAtMillis", System.currentTimeMillis())
            .putString("lastErrorCode", safeCode)
            .apply()
    }

    fun snapshotJson(): JSONObject {
        val json = JSONObject()
        for (name in CaptureCounterNames.ALL) json.put(name, prefs.getLong(name, 0L))
        json.put("lastEventAtMillis", prefs.getLong("lastEventAtMillis", 0L))
        json.put("lastErrorAtMillis", prefs.getLong("lastErrorAtMillis", 0L))
        json.put("lastErrorCode", prefs.getString("lastErrorCode", "") ?: "")
        return json
    }

    companion object {
        private val SAFE_ERROR_CODES = setOf(
            "event_copy_failed", "worker_rejected", "journal_write_failed",
            "journal_drain_failed", "process_failed", "rebind_failed", "synthetic_test_failed",
        )
    }
}
