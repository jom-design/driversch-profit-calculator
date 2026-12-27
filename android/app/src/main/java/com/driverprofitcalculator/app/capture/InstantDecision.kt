package com.driverprofitcalculator.app.capture

import org.json.JSONObject

/**
 * The three states the driver sees. The decision is advice only: it never accepts, rejects or taps
 * anything in the ride app, and the driver's own choice is final.
 */
enum class InstantState(val wire: String, val label: String) {
    ACCEPT("accept", "أيوه، اقبل"),
    REJECT("reject", "لأ، ارفض"),
    INSUFFICIENT("insufficient", "بيانات غير كافية — لا تقبل حاليًا"),
}

data class InstantDecision(
    val state: InstantState,
    val reason: String,
    val netProfit: Double?,
    val filterStatus: FilterStatus,
    val filterReasons: List<String>,
    /** Milliseconds: from the platform post/event time to capture, and the native analysis and decision time. */
    val sincePostedMs: Long?,
    val decideMs: Double,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("state", state.wire)
        .put("label", state.label)
        .put("reason", reason)
        .put("netProfit", netProfit ?: JSONObject.NULL)
        .put("filterStatus", filterStatus.name.lowercase())
        .put("filterReasons", org.json.JSONArray(filterReasons))
        .put("timingsMs", JSONObject()
            .put("sincePosted", sincePostedMs ?: JSONObject.NULL)
            .put("decide", decideMs))
}

object InstantDecisionRules {
    /**
     * Rules, in order:
     * 1. Format not verified on a real device: no decision at all. Accept is never issued on it.
     * 2. The analyzer says data is insufficient, or an enabled filter lacks its source data: INSUFFICIENT.
     * 3. Analyzer REJECT, or an enabled filter is below its threshold: REJECT.
     * 4. Analyzer REVIEW (profitable but hourly unknown or under target): INSUFFICIENT, the driver decides.
     * 5. Analyzer ACCEPT and every enabled filter matches: ACCEPT.
     */
    fun decide(analysis: NativeTripAnalysis, filter: FilterOutcome): Pair<InstantState, String> = when {
        !analysis.payloadVerified ->
            InstantState.INSUFFICIENT to "صيغة إشعارات هذا التطبيق لم تُتحقق على هاتف حقيقي بعد، فلا يصدر قرار."
        analysis.recommendation == OfferRecommendation.INSUFFICIENT_DATA ->
            InstantState.INSUFFICIENT to analysis.reason
        filter.status == FilterStatus.INCOMPLETE ->
            InstantState.INSUFFICIENT to "فلتر مفعّل يحتاج بيانات غير متوفرة في هذا العرض."
        analysis.recommendation == OfferRecommendation.REJECT ->
            InstantState.REJECT to analysis.reason
        filter.status == FilterStatus.BELOW ->
            InstantState.REJECT to "لا يحقق أحد فلاترك المفعّلة."
        analysis.recommendation == OfferRecommendation.REVIEW ->
            InstantState.INSUFFICIENT to analysis.reason
        analysis.recommendation == OfferRecommendation.ACCEPT && filter.status == FilterStatus.MATCH ->
            InstantState.ACCEPT to analysis.reason
        else -> InstantState.INSUFFICIENT to "لا يمكن تحديد قرار موثوق لهذا العرض."
    }

    fun build(
        analysis: NativeTripAnalysis,
        filter: FilterOutcome,
        sincePostedMs: Long?,
        decideNanos: Long,
    ): InstantDecision {
        val (state, reason) = decide(analysis, filter)
        return InstantDecision(
            state = state,
            reason = reason,
            netProfit = analysis.netProfit,
            filterStatus = filter.status,
            filterReasons = filter.reasons,
            sincePostedMs = sincePostedMs,
            decideMs = decideNanos / 1_000_000.0,
        )
    }
}
