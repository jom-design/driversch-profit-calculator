package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the text an Uber card produces through the same parser the notification path uses. */
class UberCardPipelineTest {

    private val uber = ProviderRegistry.forId("uber")!!

    @Test
    fun realCardTextIsAcceptedByTheSharedParser() {
        val text = UberCardOfferExtractor.canonicalText(
            UberCardOfferExtractor.extract(listOf("250.36 جنيه", "40.6 كم", "58 دقيقة")),
        )!!
        assertTrue(TripOfferParser.isOfferCandidate(uber, "", text))
        val offer = TripOfferParser.parse(uber, "", text)
        assertEquals(250.36, offer.fare.value!!, 0.0001)
        assertEquals(40.6, offer.distanceKm.value!!, 0.0001)
        assertEquals(58.0, offer.durationMinutes.value!!, 0.0001)
        assertNull(offer.pickupDistanceKm.value)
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
}
