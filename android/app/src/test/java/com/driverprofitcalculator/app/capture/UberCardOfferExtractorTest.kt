package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UberCardOfferExtractorTest {

    /** Real card seen on a device: 250.36 EGP, 40.6 km, 58 min. The card showed no labels for distance or time. */
    @Test
    fun realUnlabelledCardAssignsNoDistanceOrDuration() {
        val fields = UberCardOfferExtractor.extract(listOf("250.36 جنيه", "40.6 كم", "58 دقيقة"))
        assertEquals(250.36, fields.fareEgp!!, 0.0001)
        assertNull(fields.tripKm)
        assertNull(fields.pickupKm)
        assertNull(fields.tripMinutes)
        assertEquals(listOf(40.6), fields.rawUnlabelledKm)
        assertEquals(listOf(58.0), fields.rawUnlabelledMinutes)
        assertFalse(fields.isComplete)
        assertEquals(listOf("trip_distance_missing", "trip_duration_missing"), fields.missingFields())
        // Only the labelled fare is sent; the unlabelled numbers never reach the parser as trip values.
        assertEquals("Fare: 250.36 EGP", UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun twoUnlabelledDistancesAreKeptRawAndNotAssigned() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "3.2 كم", "40.6 كم", "58 دقيقة"))
        assertNull(fields.tripKm)
        assertNull(fields.pickupKm)
        assertEquals(listOf(3.2, 40.6), fields.rawUnlabelledKm)
        assertEquals("Fare: 250.00 EGP", UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun labelledTripAndPickupValuesAreSeparated() {
        val fields = UberCardOfferExtractor.extract(listOf(
            "EGP 250.36", "Trip distance 40.6 km", "Trip duration 58 min", "Pickup 3.2 km away", "Pickup 6 min",
        ))
        assertEquals(40.6, fields.tripKm!!, 0.0001)
        assertEquals(3.2, fields.pickupKm!!, 0.0001)
        assertEquals(58.0, fields.tripMinutes!!, 0.0001)
        assertEquals(6.0, fields.pickupMinutes!!, 0.0001)
        assertEquals(listOf(6.0), fields.rawPickupMinutes)
        assertTrue(fields.isComplete)
        assertEquals(emptyList<String>(), fields.missingFields())
        assertEquals(
            "Fare: 250.36 EGP\nTrip distance: 40.60 km\nPickup distance: 3.20 km\nTrip duration: 58.00 min",
            UberCardOfferExtractor.canonicalText(fields),
        )
    }

    @Test
    fun labelledPickupDoesNotBlockLabelledTripDistance() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "Pickup 3.2 km", "Trip 40.6 km", "Trip 58 min"))
        assertEquals(3.2, fields.pickupKm!!, 0.0001)
        assertEquals(40.6, fields.tripKm!!, 0.0001)
        assertTrue(fields.isComplete)
    }

    @Test
    fun repeatedSameLabelledValueIsAccepted() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "Trip 40.6 km", "Trip 40.6 km", "Trip 58 min"))
        assertEquals(40.6, fields.tripKm!!, 0.0001)
        assertFalse(fields.tripKmAmbiguous)
    }

    @Test
    fun twoDifferentLabelledTripDistancesAreAmbiguousAndIncomplete() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "Trip 40.6 km", "Trip 41 km", "Trip 58 min"))
        assertNull(fields.tripKm)
        assertTrue(fields.tripKmAmbiguous)
        assertFalse(fields.isComplete)
        assertEquals(listOf("trip_distance_ambiguous"), fields.missingFields())
    }

    @Test
    fun twoDifferentPickupDistancesAreAmbiguousButDoNotBlockAnOtherwiseCompleteOffer() {
        val fields = UberCardOfferExtractor.extract(listOf(
            "EGP 250", "Pickup 3.2 km", "Pickup 4.1 km", "Trip 40.6 km", "Trip 58 min",
        ))
        assertNull(fields.pickupKm)
        assertTrue(fields.pickupKmAmbiguous)
        assertTrue(fields.isComplete)
        assertEquals(listOf("pickup_distance_ambiguous"), fields.missingFields())
        assertFalse(UberCardOfferExtractor.canonicalText(fields)!!.contains("Pickup distance"))
    }

    @Test
    fun missingTripDurationIsIncomplete() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "Trip 40 km", "58 min"))
        assertEquals(40.0, fields.tripKm!!, 0.0001)
        assertNull(fields.tripMinutes)
        assertEquals(listOf(58.0), fields.rawUnlabelledMinutes)
        assertEquals(listOf("trip_duration_missing"), fields.missingFields())
        assertEquals("Fare: 250.00 EGP\nTrip distance: 40.00 km", UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun missingTripDistanceWithOnlyPickupLabelIsIncomplete() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "Pickup 3.2 km", "Trip 58 min"))
        assertNull(fields.tripKm)
        assertEquals(3.2, fields.pickupKm!!, 0.0001)
        assertEquals(listOf("trip_distance_missing"), fields.missingFields())
    }

    @Test
    fun unlabelledZeroIsNeverSubstitutedForAMissingField() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "0 km", "0 دقيقة"))
        assertNull(fields.tripKm)
        assertNull(fields.tripMinutes)
        assertEquals(listOf(0.0), fields.rawUnlabelledKm)
        assertFalse(fields.isComplete)
    }

    @Test
    fun twoDifferentFaresOnScreenAreRefused() {
        val fields = UberCardOfferExtractor.extract(listOf("Earnings 1,250 EGP", "Trip 95 EGP", "Trip 40 km", "Trip 9 min"))
        assertNull(fields.fareEgp)
        assertEquals(2, fields.fareCandidates)
        assertEquals(listOf("fare_ambiguous"), fields.missingFields())
        assertNull(UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun repeatedSameFareIsAcceptedOnce() {
        val fields = UberCardOfferExtractor.extract(listOf("95 EGP", "EGP 95", "Trip 3 km", "Trip 12 min"))
        assertEquals(95.0, fields.fareEgp!!, 0.0001)
    }

    @Test
    fun amountWithoutAnyDistanceOrDurationIsNotCanonicalised() {
        val fields = UberCardOfferExtractor.extract(listOf("Bonus 20 EGP"))
        assertEquals(20.0, fields.fareEgp!!, 0.0001)
        assertNull(UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun separatorsAndArabicDigitsResolveCorrectly() {
        assertEquals(1250.5, UberCardOfferExtractor.extract(listOf("١٬٢٥٠٫٥ جنيه", "4 كم")).fareEgp!!, 0.0001)
        assertEquals(listOf(2.5), UberCardOfferExtractor.extract(listOf("2,5 كم", "EGP 10")).rawUnlabelledKm)
        assertEquals(1250.0, UberCardOfferExtractor.extract(listOf("1,250 EGP", "Trip 2 km")).fareEgp!!, 0.0001)
    }

    @Test
    fun minutesInsideOtherWordsAreNotCounted() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 80", "minimum fare policy", "5 minimum"))
        assertTrue(fields.rawUnlabelledMinutes.isEmpty())
    }
}
