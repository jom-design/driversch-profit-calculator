package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Real Uber card from the phone test of 26-12-2026 (UberX Saver). Text is written as shown on the card.
 * Passenger name and addresses are deliberately not stored and must never appear in the output text.
 * Real-device capture is still not verified: this only proves the extraction of this card's text.
 */
class UberCardSample3Test {

    private val single = listOf(
        "UberX Saver",
        "٨٠,٦٨ ج.م.",
        "5.38ج.م./ كم تقريباً",
        "الدفع النقدي",
        "4.73",
        "صافي رسوم الخدمة",
        "على بُعد 3 د (0.5 كلم)",
        "PASSENGER-NAME, PLACE",
        "مشوار لمدة 24 د (لمسافة 14.5 كلم)",
        "DROP-OFF-ADDRESS",
    )

    /** Same card where Accessibility gives the amount and its unit as separate text nodes. */
    private val split = single.toMutableList().apply {
        removeAt(1)
        addAll(1, listOf("٨٠,٦٨", "ج.م."))
    }

    @Test
    fun singleNodeCardGivesAllFiveFieldsAndKeepsTheDisplayedRateSeparate() {
        val f = UberCardOfferExtractor.extract(single)
        assertEquals(80.68, f.fareEgp!!, 0.0001)
        assertEquals(1, f.fareCandidates)
        assertEquals(0.5, f.pickupKm!!, 0.0001)
        assertEquals(3.0, f.pickupMinutes!!, 0.0001)
        assertEquals(14.5, f.tripKm!!, 0.0001)
        assertEquals(24.0, f.tripMinutes!!, 0.0001)
        assertEquals(5.38, f.displayedReturnPerKm!!, 0.0001)
        assertTrue(f.paymentCash)
        assertTrue(f.serviceFeeLabelSeen)
        assertTrue(f.isComplete)
    }

    @Test
    fun splitNodeCardStillReadsTheFareWithoutCountingThePerKmFigure() {
        val f = UberCardOfferExtractor.extract(split)
        assertEquals(80.68, f.fareEgp!!, 0.0001)
        assertEquals(1, f.fareCandidates)
        assertTrue(f.isComplete)
    }

    @Test
    fun canonicalTextHoldsOnlyLabelledNumbersAndNoNamesOrAddresses() {
        val text = UberCardOfferExtractor.canonicalText(UberCardOfferExtractor.extract(single))!!
        assertEquals(
            "Fare: 80.68 EGP\nTrip distance: 14.50 km\nPickup distance: 0.50 km\nTrip duration: 24.00 min\nPickup time: 3.00 min",
            text,
        )
        assertFalse(text.contains("PASSENGER"))
        assertFalse(text.contains("DROP-OFF"))
        assertFalse(text.contains("5.38"))
    }

    @Test
    fun policySubmitsTheCardOnceWithTheCanonicalTextOnly() {
        val decision = UberCardPolicy.decide(true, true, single, null, 0L, 10_000L)
        assertEquals(UberCardReason.SUBMITTED, decision.reason)
        assertEquals(UberCardOfferExtractor.canonicalText(UberCardOfferExtractor.extract(single)), decision.text)
        assertFalse(decision.text!!.contains("PASSENGER"))
    }

    @Test
    fun splitNodeCardIsSubmittedNotDroppedAsNoFare() {
        val decision = UberCardPolicy.decide(true, true, split, null, 0L, 10_000L)
        assertEquals(UberCardReason.SUBMITTED, decision.reason)
        assertNull(UberCardOfferExtractor.extract(listOf("5.38ج.م./ كم تقريباً")).fareEgp)
    }
}
