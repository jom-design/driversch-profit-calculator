package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fare guards for Uber cards. The card below uses the values reported from the phone on 27-12-2026:
 * fare 90.11, pickup 4.2 km / 9 min, trip 8.1 km / 15 min, displayed 7.33/km, rating 4.79, cash.
 * The line text is rebuilt from those values, not copied from the device's Accessibility text.
 * Passenger names and addresses are never stored and must not appear in the output.
 */
class UberFareGuardTest {

    private val card = listOf(
        "UberX Saver",
        "٩٠,١١ ج.م.",
        "7.33ج.م./ كم تقريباً",
        "الدفع النقدي",
        "4.79",
        "صافي رسوم الخدمة",
        "على بُعد 9 د (4.2 كلم)",
        "PASSENGER-NAME, PLACE",
        "مشوار لمدة 15 د (لمسافة 8.1 كلم)",
        "DROP-OFF-ADDRESS",
    )

    @Test
    fun realCardGivesFareSeparateFromDisplayedRateAndIsComplete() {
        val f = UberCardOfferExtractor.extract(card)
        assertEquals(90.11, f.fareEgp!!, 0.0001)
        assertEquals(7.33, f.displayedReturnPerKm!!, 0.0001)
        assertEquals(4.2, f.pickupKm!!, 0.0001)
        assertEquals(9.0, f.pickupMinutes!!, 0.0001)
        assertEquals(8.1, f.tripKm!!, 0.0001)
        assertEquals(15.0, f.tripMinutes!!, 0.0001)
        assertTrue(f.paymentCash)
        assertTrue(f.isComplete)
        assertNull(f.fareRejectedReason)
        assertEquals(
            "Fare: 90.11 EGP\nTrip distance: 8.10 km\nPickup distance: 4.20 km\nTrip duration: 15.00 min\nPickup time: 9.00 min",
            UberCardOfferExtractor.canonicalText(f),
        )
    }

    /** The reported wrong value 6,947.07 must never become the fare, even when the real fare is unread. */
    @Test
    fun strayLargeAmountOnScreenIsNotTakenAsTheFare() {
        val withoutRealFare = card.filterNot { it.startsWith("٩٠") } + "٦٬٩٤٧٫٠٧ ج.م."
        val f = UberCardOfferExtractor.extract(withoutRealFare)
        assertNull(f.fareEgp)
        assertEquals("fare_implausible", f.fareRejectedReason)
        assertTrue("fare_implausible" in f.missingFields())
        assertFalse(UberCardOfferExtractor.canonicalText(f)!!.contains("6947"))
    }

    @Test
    fun largeAmountThatContradictsTheDisplayedRateIsHeldBackAsInconsistent() {
        // Inside the plausible range, but 7.33 x 12.3 km = 90.16, so 1,500 cannot be this offer's fare.
        val f = UberCardOfferExtractor.extract(card.filterNot { it.startsWith("٩٠") } + "1,500 ج.م.")
        assertNull(f.fareEgp)
        assertEquals("fare_inconsistent", f.fareRejectedReason)
        assertTrue("fare_inconsistent" in f.missingFields())
    }

    /** Digits split across text nodes must not be joined into a larger number. */
    @Test
    fun splitDigitsDoNotCreateAFareThatContradictsTheCard() {
        val split = card.filterNot { it.startsWith("٩٠") } + listOf("٩", "٠٫١١ ج.م.")
        val f = UberCardOfferExtractor.extract(split)
        assertNull(f.fareEgp)
        assertTrue(f.fareRejectedReason == "fare_inconsistent" || f.fareCandidates > 1)
        assertFalse(UberCardOfferExtractor.canonicalText(f)!!.contains("Fare: 90.11"))
    }

    @Test
    fun amountOnAScreenWithoutTheCardsOwnLabelsIsNotTheFare() {
        val f = UberCardOfferExtractor.extract(listOf("Wallet", "6,947.07 ج.م.", "5 مشوار"))
        assertNull(f.fareEgp)
        assertNull(UberCardOfferExtractor.canonicalText(f))
    }

    /** A held-back fare keeps the card for manual review; nothing is saved as the fare. */
    @Test
    fun heldBackFareStillSubmitsTheCardForReviewWithoutAFareLine() {
        val stray = card.filterNot { it.startsWith("٩٠") } + "٦٬٩٤٧٫٠٧ ج.م."
        val decision = UberCardPolicy.decide(true, true, stray, null, 0L, 10_000L)
        assertEquals(UberCardReason.SUBMITTED, decision.reason)
        val text = decision.text!!
        assertTrue(text.startsWith("Trip offer (fare not verified)"))
        assertTrue(text.contains("Trip distance: 8.10 km"))
        assertFalse(text.contains("Fare:"))
        assertFalse(text.contains("PASSENGER"))
    }
}
