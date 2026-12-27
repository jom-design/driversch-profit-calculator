package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** All values here are SYNTHETIC or taken from the verified Uber card 90.11 EGP. No passenger data. */
class InstantDecisionTest {
    private fun field(value: Double?) =
        ExtractedRideField(value, if (value == null) 0.0 else 0.95, null, if (value == null) "missing" else "candidate")

    private fun offer(fare: Double? = 90.11, pickupKm: Double? = 4.2, tripKm: Double? = 8.1, tripMin: Double? = 15.0) =
        NormalizedRideOffer(
            providerId = "uber",
            fare = field(fare),
            pickupDistanceKm = field(pickupKm),
            distanceKm = field(tripKm),
            durationMinutes = field(tripMin),
            currency = "EGP",
            fareMode = com.driverprofitcalculator.app.calc.FareMode.NET,
            pickupMinutes = field(9.0),
        )

    private fun analysis(
        rec: OfferRecommendation,
        net: Double? = 40.0,
        verified: Boolean = true,
    ) = NativeTripAnalysis(
        recommendation = rec,
        netProfit = net,
        hourlyProfit = 90.0,
        totalCost = null,
        requiredFare = null,
        partialCost = null,
        missingFields = emptyList(),
        reason = "test reason",
        payloadVerified = verified,
    )

    private val match = FilterOutcome(FilterStatus.MATCH, emptyList())
    private val below = FilterOutcome(FilterStatus.BELOW, listOf("minimumFare: 50.0 does not satisfy 80.0"))
    private val incomplete = FilterOutcome(FilterStatus.INCOMPLETE, listOf("minimumNetProfit: source data missing or invalid"))

    // Rule 1: an unverified format never produces a decision, even for a profitable-looking analysis.
    @Test fun unverifiedFormatIsInsufficientEvenWhenAnalyzerWouldAccept() {
        val (state, _) = InstantDecisionRules.decide(analysis(OfferRecommendation.ACCEPT, verified = false), match)
        assertEquals(InstantState.INSUFFICIENT, state)
    }

    @Test fun acceptRequiresVerifiedFormatAndMatchingFilters() {
        assertEquals(InstantState.ACCEPT, InstantDecisionRules.decide(analysis(OfferRecommendation.ACCEPT), match).first)
    }

    @Test fun analyzerInsufficientDataIsInsufficient() {
        assertEquals(InstantState.INSUFFICIENT,
            InstantDecisionRules.decide(analysis(OfferRecommendation.INSUFFICIENT_DATA, net = null), match).first)
    }

    @Test fun incompleteFilterSourceIsInsufficientNotReject() {
        assertEquals(InstantState.INSUFFICIENT,
            InstantDecisionRules.decide(analysis(OfferRecommendation.ACCEPT), incomplete).first)
    }

    @Test fun analyzerRejectIsReject() {
        assertEquals(InstantState.REJECT, InstantDecisionRules.decide(analysis(OfferRecommendation.REJECT), match).first)
    }

    @Test fun belowFilterIsRejectEvenWhenAnalyzerWouldAccept() {
        assertEquals(InstantState.REJECT, InstantDecisionRules.decide(analysis(OfferRecommendation.ACCEPT), below).first)
    }

    @Test fun reviewLeavesTheDecisionToTheDriverAsYellow() {
        assertEquals(InstantState.INSUFFICIENT,
            InstantDecisionRules.decide(analysis(OfferRecommendation.REVIEW), match).first)
    }

    @Test fun buildCarriesTimingsAndNeverAcceptsOrRejectsOnItsOwn() {
        val decision = InstantDecisionRules.build(analysis(OfferRecommendation.ACCEPT, verified = false), match, 1200, 2_500_000)
        assertEquals(InstantState.INSUFFICIENT, decision.state)
        assertEquals(1200L, decision.sincePostedMs)
        assertEquals(2.5, decision.decideMs, 0.0001)
        assertTrue(decision.toJson().getJSONObject("timingsMs").has("decide"))
    }

    // Filter evaluator: missing values are never zero.
    @Test fun missingMetricMakesFilterIncomplete() {
        val rules = mapOf(FilterKey.MIN_NET_PROFIT to FilterRule(true, 50.0))
        val outcome = OfferFilterEvaluator.evaluate(offer(), analysis(OfferRecommendation.ACCEPT, net = null), rules)
        assertEquals(FilterStatus.INCOMPLETE, outcome.status)
    }

    @Test fun disabledFilterIsIgnored() {
        val rules = mapOf(FilterKey.MIN_FARE to FilterRule(false, 500.0))
        assertEquals(FilterStatus.MATCH, OfferFilterEvaluator.evaluate(offer(), analysis(OfferRecommendation.ACCEPT), rules).status)
    }

    @Test fun belowMinimumFareIsBelow() {
        val rules = mapOf(FilterKey.MIN_FARE to FilterRule(true, 100.0))
        assertEquals(FilterStatus.BELOW, OfferFilterEvaluator.evaluate(offer(fare = 90.11), analysis(OfferRecommendation.ACCEPT), rules).status)
    }

    @Test fun maximumPickupAboveLimitIsBelow() {
        val rules = mapOf(FilterKey.MAX_PICKUP_KM to FilterRule(true, 3.0))
        assertEquals(FilterStatus.BELOW, OfferFilterEvaluator.evaluate(offer(pickupKm = 4.2), analysis(OfferRecommendation.ACCEPT), rules).status)
    }

    @Test fun invalidThresholdIsIncomplete() {
        val rules = mapOf(FilterKey.MIN_FARE to FilterRule(true, -1.0))
        assertEquals(FilterStatus.INCOMPLETE, OfferFilterEvaluator.evaluate(offer(), analysis(OfferRecommendation.ACCEPT), rules).status)
    }

    @Test fun returnPerKmUsesTripKmNotPickup() {
        // 40 EGP net over 8.1 km trip = 4.94 per km. Displayed rate 7.33 is never used here.
        val rules = mapOf(FilterKey.MIN_RETURN_PER_KM to FilterRule(true, 5.0))
        assertEquals(FilterStatus.BELOW, OfferFilterEvaluator.evaluate(offer(), analysis(OfferRecommendation.ACCEPT, net = 40.0), rules).status)
    }

    // Settings normalisation mirrors the web app.
    @Test fun invalidSettingsFallBackToDisabledDefaults() {
        val rules = OfferFilterRules.normalize("not json")
        assertEquals(OfferFilterRules.defaults(), rules)
        assertEquals(false, rules.getValue("uber").getValue(FilterKey.MIN_FARE).enabled)
    }

    @Test fun ruleWithoutBooleanEnabledIsNotAccepted() {
        val rules = OfferFilterRules.normalize("""{"uber":{"minimumFare":{"enabled":"yes","value":80}}}""")
        assertEquals(false, rules.getValue("uber").getValue(FilterKey.MIN_FARE).enabled)
    }

    @Test fun validRuleIsKept() {
        val rules = OfferFilterRules.normalize("""{"uber":{"minimumFare":{"enabled":true,"value":80}}}""")
        assertEquals(FilterRule(true, 80.0), rules.getValue("uber").getValue(FilterKey.MIN_FARE))
    }

    // Latency: compute time only. This is NOT a phone measurement.
    @Test fun decisionComputeIsWellUnderThreeSecondsPerCall() {
        val a = analysis(OfferRecommendation.ACCEPT)
        val start = System.nanoTime()
        repeat(1000) { InstantDecisionRules.build(a, match, 0, System.nanoTime()) }
        val avgMs = (System.nanoTime() - start) / 1_000_000.0 / 1000
        assertTrue("compute average $avgMs ms", avgMs < 3000.0)
    }
}
