package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two real Uber cards (UberX Saver) from the user's screenshots. The lines are the text shown on
 * each card. Passenger names and addresses are not stored in these fixtures and are not extracted.
 *
 * These tests prove the extraction of the labels shown on these two cards only. They do not prove
 * that Accessibility delivers this same text on a phone; that needs a real-device session.
 */
class UberRealCardSampleTest {

    /** Sample 1: 250.36 ج.م., pickup 3 min (0.2 km), trip 58 min (40.6 km), cash. */
    private val sampleOne = listOf(
        "250.36 ج.م.",
        "6.14ج.م./ كم تقريباً",
        "الدفع النقدي",
        "4.63",
        "صافي رسوم الخدمة",
        "على بُعد 3 د (0.2 كلم)",
        "مشوار لمدة 58 د (لمسافة 40.6 كلم)",
    )

    /** Sample 2: 80.39 ج.م., pickup under one minute (0 km shown), trip 23 min (14.3 km), cash. */
    private val sampleTwo = listOf(
        "80.39 ج.م.",
        "5.62ج.م./ كم تقريباً",
        "الدفع النقدي",
        "4.85",
        "صافي رسوم الخدمة",
        "على بُعد أقل من دقيقة واحدة (0 كلم)",
        "مشوار لمدة 23 د (لمسافة 14.3 كلم)",
    )

    @Test
    fun sampleOneFareIsReadAndTheDisplayedPerKmIsNotASecondFare() {
        val fields = UberCardOfferExtractor.extract(sampleOne)
        assertEquals(250.36, fields.fareEgp!!, 0.0001)
        assertEquals(1, fields.fareCandidates)
        assertEquals(6.14, fields.displayedReturnPerKm!!, 0.0001)
    }

    @Test
    fun sampleOneHasPickupAndTripFieldsSeparated() {
        val fields = UberCardOfferExtractor.extract(sampleOne)
        assertEquals(0.2, fields.pickupKm!!, 0.0001)
        assertEquals(3.0, fields.pickupMinutes!!, 0.0001)
        assertEquals(40.6, fields.tripKm!!, 0.0001)
        assertEquals(58.0, fields.tripMinutes!!, 0.0001)
        assertTrue(fields.rawUnlabelledKm.isEmpty())
        assertTrue(fields.rawUnlabelledMinutes.isEmpty())
    }

    @Test
    fun sampleOneIsCompleteAndSendsAllFiveFields() {
        val fields = UberCardOfferExtractor.extract(sampleOne)
        assertTrue(fields.isComplete)
        assertTrue(fields.missingFields().isEmpty())
        assertEquals(
            "Fare: 250.36 EGP\nTrip distance: 40.60 km\nPickup distance: 0.20 km\nTrip duration: 58.00 min\nPickup time: 3.00 min",
            UberCardOfferExtractor.canonicalText(fields),
        )
    }

    @Test
    fun sampleOneCashAndServiceFeeLabelAreRecordedWithoutAnAmount() {
        val fields = UberCardOfferExtractor.extract(sampleOne)
        assertTrue(fields.paymentCash)
        assertTrue(fields.serviceFeeLabelSeen)
    }

    @Test
    fun sampleOneArabicIndicDigitsGiveTheSameFare() {
        val lines = sampleOne.toMutableList().apply { this[0] = "٢٥٠٫٣٦ ج.م." }
        assertEquals(250.36, UberCardOfferExtractor.extract(lines).fareEgp!!, 0.0001)
    }

    @Test
    fun sampleTwoFareAndTripAreReadButPickupTimeIsNotInvented() {
        val fields = UberCardOfferExtractor.extract(sampleTwo)
        assertEquals(80.39, fields.fareEgp!!, 0.0001)
        assertEquals(5.62, fields.displayedReturnPerKm!!, 0.0001)
        assertEquals(14.3, fields.tripKm!!, 0.0001)
        assertEquals(23.0, fields.tripMinutes!!, 0.0001)
        assertNull(fields.pickupMinutes)
        assertTrue(fields.pickupTimeBelowOneMinute)
    }

    @Test
    fun sampleTwoZeroPickupKmIsKeptAsDisplayedAndFlaggedAsRounded() {
        val fields = UberCardOfferExtractor.extract(sampleTwo)
        assertEquals(0.0, fields.pickupKm!!, 0.0001)
        assertTrue(fields.pickupKmDisplayedZero)
    }

    @Test
    fun sampleTwoIsIncompleteWithOnlyThePickupTimeMissing() {
        val fields = UberCardOfferExtractor.extract(sampleTwo)
        assertFalse(fields.isComplete)
        assertEquals(listOf("pickupTime_below_one_minute"), fields.missingFields())
        assertEquals(
            "Fare: 80.39 EGP\nTrip distance: 14.30 km\nPickup distance: 0.00 km\nTrip duration: 23.00 min",
            UberCardOfferExtractor.canonicalText(fields),
        )
    }

    @Test
    fun twoDifferentPickupDistancesOnTwoPickupLinesAreAmbiguous() {
        val lines = sampleOne + "على بُعد 4 د (0.5 كلم)"
        val fields = UberCardOfferExtractor.extract(lines)
        assertNull(fields.pickupKm)
        assertTrue(fields.pickupKmAmbiguous)
        assertFalse(fields.isComplete)
    }

    @Test
    fun aTripWordWithoutTheTripLabelStillAssignsNothing() {
        val fields = UberCardOfferExtractor.extract(listOf("80.39 ج.م.", "مشوار 23 د (14.3 كلم)"))
        assertNull(fields.tripKm)
        assertNull(fields.tripMinutes)
    }
}
