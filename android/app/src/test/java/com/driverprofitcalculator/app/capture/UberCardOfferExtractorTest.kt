package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UberCardOfferExtractorTest {

    /** Values from the first real card seen on a device: 250.36 EGP, 40.6 km, 58 min. */
    @Test
    fun realCardValuesWithoutLabelsGiveFareButNoInventedRoles() {
        val fields = UberCardOfferExtractor.extract(listOf("250.36 جنيه", "40.6 كم", "58 دقيقة"))
        assertEquals(250.36, fields.fareEgp!!, 0.0001)
        assertNull(fields.tripKm)
        assertNull(fields.pickupKm)
        assertNull(fields.tripMinutes)
        assertEquals(1, fields.unlabelledKm)
        assertEquals(1, fields.unlabelledMinutes)
        assertEquals("Fare: 250.36 EGP", UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun labelledTripAndPickupValuesAreAssignedFromTheCard() {
        val fields = UberCardOfferExtractor.extract(listOf(
            "EGP 250.36", "Trip distance 40.6 km", "Trip duration 58 min", "Pickup 3.2 km away",
        ))
        assertEquals(40.6, fields.tripKm!!, 0.0001)
        assertEquals(3.2, fields.pickupKm!!, 0.0001)
        assertEquals(58.0, fields.tripMinutes!!, 0.0001)
        val text = UberCardOfferExtractor.canonicalText(fields)!!
        assertEquals("Fare: 250.36 EGP\nTrip distance: 40.60 km\nPickup distance: 3.20 km\nTrip duration: 58.00 min", text)
    }

    @Test
    fun twoDifferentFaresOnScreenAreRefused() {
        val fields = UberCardOfferExtractor.extract(listOf("Earnings 1,250 EGP", "Trip 95 EGP", "40 km"))
        assertNull(fields.fareEgp)
        assertEquals(2, fields.fareCandidates)
        assertNull(UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun repeatedSameFareIsAcceptedOnce() {
        val fields = UberCardOfferExtractor.extract(listOf("95 EGP", "EGP 95", "3 km"))
        assertEquals(95.0, fields.fareEgp!!, 0.0001)
    }

    @Test
    fun amountWithoutTripSignalIsNotCanonicalised() {
        val fields = UberCardOfferExtractor.extract(listOf("Bonus 20 EGP"))
        assertEquals(20.0, fields.fareEgp!!, 0.0001)
        assertNull(UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun separatorsAndArabicDigitsResolveCorrectly() {
        assertEquals(1250.5, UberCardOfferExtractor.extract(listOf("١٬٢٥٠٫٥ جنيه", "4 كم")).fareEgp!!, 0.0001)
        assertEquals(1, UberCardOfferExtractor.extract(listOf("2,5 كم", "EGP 10")).unlabelledKm)
        assertEquals(1250.0, UberCardOfferExtractor.extract(listOf("1,250 EGP", "2 km")).fareEgp!!, 0.0001)
    }

    @Test
    fun minutesInsideOtherWordsAreNotCounted() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 80", "minimum fare policy", "5 minimum"))
        assertEquals(0, fields.unlabelledMinutes)
    }
}
