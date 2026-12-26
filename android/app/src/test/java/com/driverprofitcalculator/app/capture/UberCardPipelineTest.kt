package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the text an Uber card produces through the same parser the notification path uses. */
class UberCardPipelineTest {

    private val uber = ProviderRegistry.forId("uber")!!

    /** Real card: the parser gets the verified fare only, so distance and duration stay missing (incomplete). */
    @Test
    fun realCardReachesTheParserAsIncompleteNotInvented() {
        val text = UberCardOfferExtractor.canonicalText(
            UberCardOfferExtractor.extract(listOf("250.36 جنيه", "40.6 كم", "58 دقيقة")),
        )!!
        assertTrue(TripOfferParser.isOfferCandidate(uber, "", text))
        val offer = TripOfferParser.parse(uber, "", text)
        assertEquals(250.36, offer.fare.value!!, 0.0001)
        assertNull(offer.distanceKm.value)
        assertNull(offer.durationMinutes.value)
        assertNull(offer.pickupDistanceKm.value)
        assertNull(offer.pickupMinutes.value)
    }

    /** Parser contract: canonical labels written by the Uber path are read back as the same values. */
    @Test
    fun parserReadsAllFiveCanonicalLabels() {
        val text = "Fare: 250.00 EGP\nPickup distance: 1.20 km\nPickup time: 3.00 min\nTrip distance: 40.60 km\nTrip duration: 58.00 min"
        val offer = TripOfferParser.parse(uber, "", text)
        assertEquals(250.0, offer.fare.value!!, 0.0001)
        assertEquals(1.2, offer.pickupDistanceKm.value!!, 0.0001)
        assertEquals(3.0, offer.pickupMinutes.value!!, 0.0001)
        assertEquals(40.6, offer.distanceKm.value!!, 0.0001)
        assertEquals(58.0, offer.durationMinutes.value!!, 0.0001)
    }

    @Test
    fun fareOnlyCardIsNotTreatedAsAnOfferCandidate() {
        val text = UberCardOfferExtractor.canonicalText(UberCardOfferExtractor.extract(listOf("EGP 250")))
        assertNull(text)
    }

    @Test
    fun cardWithoutFareDoesNotReachTheParser() {
        val text = "Trip distance: 40.60 km\nTrip duration: 58.00 min"
        assertFalse(TripOfferParser.isOfferCandidate(uber, "", text))
    }

    /** Sample 1 (real card) through the Uber path and the shared parser: all five values reach the parser. */
    @Test
    fun sampleOneReachesTheParserWithAllFiveValues() {
        val text = UberCardOfferExtractor.canonicalText(UberCardOfferExtractor.extract(listOf(
            "250.36 ج.م.", "6.14ج.م./ كم تقريباً", "الدفع النقدي", "4.63", "صافي رسوم الخدمة",
            "على بُعد 3 د (0.2 كلم)", "مشوار لمدة 58 د (لمسافة 40.6 كلم)",
        )))!!
        val offer = TripOfferParser.parse(uber, "", text)
        assertEquals(250.36, offer.fare.value!!, 0.0001)
        assertEquals(0.2, offer.pickupDistanceKm.value!!, 0.0001)
        assertEquals(3.0, offer.pickupMinutes.value!!, 0.0001)
        assertEquals(40.6, offer.distanceKm.value!!, 0.0001)
        assertEquals(58.0, offer.durationMinutes.value!!, 0.0001)
    }

    /** Sample 2 (real card): the pickup time is below one minute, so the parser gets no pickup time. */
    @Test
    fun sampleTwoReachesTheParserWithoutAnInventedPickupTime() {
        val text = UberCardOfferExtractor.canonicalText(UberCardOfferExtractor.extract(listOf(
            "80.39 ج.م.", "5.62ج.م./ كم تقريباً", "الدفع النقدي", "4.85", "صافي رسوم الخدمة",
            "على بُعد أقل من دقيقة واحدة (0 كلم)", "مشوار لمدة 23 د (لمسافة 14.3 كلم)",
        )))!!
        val offer = TripOfferParser.parse(uber, "", text)
        assertEquals(80.39, offer.fare.value!!, 0.0001)
        assertNull(offer.pickupMinutes.value)
        assertEquals(14.3, offer.distanceKm.value!!, 0.0001)
    }
}
