package com.driverprofitcalculator.app.capture

import android.content.Context
import org.json.JSONObject

/**
 * The seven per-provider filters, as set in the app's settings screen. Same keys, meaning and
 * semantics as src/assistant/offerFilterSettings.ts (evaluateProviderFilters). The web settings
 * are mirrored here through the bridge so the native decision can apply them at capture time.
 */
enum class FilterKey(val wire: String, val isMaximum: Boolean) {
    MIN_FARE("minimumFare", false),
    MIN_NET_PROFIT("minimumNetProfit", false),
    MIN_HOURLY_PROFIT("minimumHourlyProfit", false),
    MIN_RETURN_PER_KM("minimumReturnPerKm", false),
    MAX_PICKUP_KM("maximumPickupKm", true),
    MAX_TRIP_KM("maximumTripKm", true),
    MAX_DURATION_MINUTES("maximumDurationMinutes", true),
}

data class FilterRule(val enabled: Boolean, val value: Double)

object OfferFilterRules {
    val providers: List<String> = listOf("uber", "careem", "didi", "indrive")

    fun defaults(): Map<String, Map<FilterKey, FilterRule>> =
        providers.associateWith { FilterKey.values().associateWith { FilterRule(false, 0.0) } }

    /**
     * Normalises a settings payload the way the web app does: anything invalid keeps its default
     * (disabled). A rule is accepted only with a boolean enabled flag and a finite value >= 0.
     */
    fun normalize(json: String?): Map<String, Map<FilterKey, FilterRule>> {
        val result = defaults().mapValues { it.value.toMutableMap() }.toMutableMap()
        val root = try { JSONObject(json ?: return defaults()) } catch (_: Exception) { return defaults() }
        for (provider in providers) {
            val rules = root.optJSONObject(provider) ?: continue
            for (key in FilterKey.values()) {
                val rule = rules.optJSONObject(key.wire) ?: continue
                val enabled = rule.opt("enabled") as? Boolean ?: continue
                val value = rule.opt("value") as? Number ?: continue
                val number = value.toDouble()
                if (number.isFinite() && number >= 0.0) result[provider]!![key] = FilterRule(enabled, number)
            }
        }
        return result.mapValues { it.value.toMap() }
    }

    fun toJson(rules: Map<String, Map<FilterKey, FilterRule>>): String {
        val root = JSONObject()
        for ((provider, byKey) in rules) {
            val p = JSONObject()
            for ((key, rule) in byKey) {
                p.put(key.wire, JSONObject().put("enabled", rule.enabled).put("value", rule.value))
            }
            root.put(provider, p)
        }
        return root.toString()
    }
}

/** Stores the mirrored filter settings. Missing or unreadable storage means every filter is off. */
class OfferFilterPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("offer_filter_settings", Context.MODE_PRIVATE)

    fun saveFromJson(json: String): Boolean = try {
        prefs.edit().putString(KEY, OfferFilterRules.toJson(OfferFilterRules.normalize(json))).commit()
    } catch (_: Exception) {
        false
    }

    fun load(): Map<String, Map<FilterKey, FilterRule>> = try {
        OfferFilterRules.normalize(prefs.getString(KEY, null))
    } catch (_: Exception) {
        OfferFilterRules.defaults()
    }

    private companion object { const val KEY = "rules_json" }
}

enum class FilterStatus { MATCH, BELOW, INCOMPLETE }

data class FilterOutcome(val status: FilterStatus, val reasons: List<String>)

/**
 * Evaluates every enabled filter independently. A missing or invalid metric is never treated as
 * zero: it makes the outcome INCOMPLETE. Mirrors evaluateProviderFilters in offerFilterSettings.ts.
 */
object OfferFilterEvaluator {
    fun evaluate(
        offer: NormalizedRideOffer,
        analysis: NativeTripAnalysis,
        rules: Map<FilterKey, FilterRule>,
    ): FilterOutcome {
        val trip = offer.distanceKm.value
        val metrics: Map<FilterKey, Double?> = mapOf(
            FilterKey.MIN_FARE to offer.fare.value,
            FilterKey.MIN_NET_PROFIT to analysis.netProfit,
            FilterKey.MIN_HOURLY_PROFIT to analysis.hourlyProfit,
            FilterKey.MIN_RETURN_PER_KM to
                if (analysis.netProfit != null && trip != null && trip > 0.0) analysis.netProfit / trip else null,
            FilterKey.MAX_PICKUP_KM to offer.pickupDistanceKm.value,
            FilterKey.MAX_TRIP_KM to trip,
            FilterKey.MAX_DURATION_MINUTES to offer.durationMinutes.value,
        )
        val reasons = mutableListOf<String>()
        var incomplete = false
        var below = false
        for (key in FilterKey.values()) {
            val rule = rules[key] ?: continue
            if (!rule.enabled) continue
            if (!rule.value.isFinite() || rule.value < 0.0) {
                incomplete = true
                reasons += "${key.wire}: invalid configured threshold"
                continue
            }
            val metric = metrics[key]
            if (metric == null || !metric.isFinite() || metric < 0.0) {
                incomplete = true
                reasons += "${key.wire}: source data missing or invalid"
                continue
            }
            val isBelow = if (key.isMaximum) metric > rule.value else metric < rule.value
            if (isBelow) {
                below = true
                reasons += "${key.wire}: $metric does not satisfy ${rule.value}"
            } else {
                reasons += "${key.wire}: satisfied ($metric / ${rule.value})"
            }
        }
        val status = when {
            incomplete -> FilterStatus.INCOMPLETE
            below -> FilterStatus.BELOW
            else -> FilterStatus.MATCH
        }
        return FilterOutcome(status, reasons)
    }
}
