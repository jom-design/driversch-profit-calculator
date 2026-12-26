package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UberCardOfferExtractorTest {

    private fun fields(
        fare: Double? = 250.0,
        pickupKm: Double? = null,
        tripKm: Double? = null,
        pickupMinutes: Double? = null,
        tripMinutes: Double? = null,
    ) = UberCardFields(
        fareEgp = fare, fareCandidates = if (fare == null) 0 else 1,
        tripKm = tripKm, tripKmAmbiguous = false,
        pickupKm = pickupKm, pickupKmAmbiguous = false,
        tripMinutes = tripMinutes, tripMinutesAmbiguous = false,
        pickupMinutes = pickupMinutes, pickupMinutesAmbiguous = false,
        rawFares = listOfNotNull(fare), rawTripKm = listOfNotNull(tripKm), rawPickupKm = listOfNotNull(pickupKm),
        rawTripMinutes = listOfNotNull(tripMinutes), rawPickupMinutes = listOfNotNull(pickupMinutes),
        rawUnlabelledKm = emptyList(), rawUnlabelledMinutes = emptyList(), rawHours = emptyList(),
    )

    // ---- Fare layouts (units verified in Pilot's Uber reader: EGP, جنيه, ج.م, E£) ----

    @Test
    fun fareWithEveryVerifiedUnitIsRead() {
        assertEquals(250.0, UberCardOfferExtractor.extract(listOf("EGP 250")).fareEgp!!, 0.0001)
        assertEquals(250.0, UberCardOfferExtractor.extract(listOf("250 EGP")).fareEgp!!, 0.0001)
        assertEquals(250.0, UberCardOfferExtractor.extract(listOf("250 جنيه")).fareEgp!!, 0.0001)
        assertEquals(250.0, UberCardOfferExtractor.extract(listOf("ج.م 250")).fareEgp!!, 0.0001)
        assertEquals(250.5, UberCardOfferExtractor.extract(listOf("E£ 250.5")).fareEgp!!, 0.0001)
    }

    @Test
    fun fareWithThousandsSeparatorAndArabicDigitsIsRead() {
        assertEquals(1250.0, UberCardOfferExtractor.extract(listOf("1,250 EGP")).fareEgp!!, 0.0001)
        assertEquals(1250.5, UberCardOfferExtractor.extract(listOf("١٬٢٥٠٫٥ جنيه")).fareEgp!!, 0.0001)
    }

    @Test
    fun twoDifferentFaresAreAmbiguousAndNotGuessed() {
        val fields = UberCardOfferExtractor.extract(listOf("Earnings 1,250 EGP", "95 EGP"))
        assertNull(fields.fareEgp)
        assertEquals(2, fields.fareCandidates)
        assertEquals("fare_ambiguous", fields.missingFields().first())
        assertNull(UberCardOfferExtractor.canonicalText(fields))
    }

    @Test
    fun repeatedSameFareIsAcceptedOnce() {
        assertEquals(95.0, UberCardOfferExtractor.extract(listOf("95 EGP", "EGP 95", "3 km")).fareEgp!!, 0.0001)
    }

    // ---- Real card seen on a device: 250.36 جنيه, 40.6 كم, 58 دقيقة, with no role labels shown ----

    @Test
    fun realCardWithoutRoleLabelsStaysIncompleteAndKeepsRawValues() {
        val fields = UberCardOfferExtractor.extract(listOf("250.36 جنيه", "40.6 كم", "58 دقيقة"))
        assertEquals(250.36, fields.fareEgp!!, 0.0001)
        assertNull(fields.tripKm)
        assertNull(fields.pickupKm)
        assertNull(fields.tripMinutes)
        assertNull(fields.pickupMinutes)
        assertEquals(listOf(40.6), fields.rawUnlabelledKm)
        assertEquals(listOf(58.0), fields.rawUnlabelledMinutes)
        assertFalse(fields.isComplete)
        assertEquals(
            listOf("pickupDistance", "tripDistance", "pickupTime", "duration"),
            fields.missingFields(),
        )
        assertEquals("Fare: 250.36 EGP", UberCardOfferExtractor.canonicalText(fields))
    }

    // ---- Units: km and minutes verified, hours must not become minutes ----

    @Test
    fun verifiedDistanceUnitsAreRecognised() {
        assertEquals(listOf(2.0, 3.5, 4.0), UberCardOfferExtractor.extract(
            listOf("EGP 250", "2 km", "3.5 كلم", "4 كم"),
        ).rawUnlabelledKm)
    }

    @Test
    fun verifiedMinuteUnitsAreRecognised() {
        assertEquals(listOf(5.0, 6.0, 7.0, 8.0, 9.0), UberCardOfferExtractor.extract(
            listOf("EGP 250", "5 min", "6 mins", "7 minutes", "8 دقيقة", "9 دقائق"),
        ).rawUnlabelledMinutes)
    }

    @Test
    fun hourLineIsNeverReadAsMinutes() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "1 ساعة 5 دقائق"))
        assertTrue(fields.rawUnlabelledMinutes.isEmpty())
        assertEquals(listOf(1.0), fields.rawHours)
        assertTrue(fields.missingFields().contains("hours_not_converted"))
    }

    @Test
    fun englishHourLineIsNeverReadAsMinutes() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "1 hr 5 min"))
        assertTrue(fields.rawUnlabelledMinutes.isEmpty())
        assertEquals(listOf(1.0), fields.rawHours)
    }

    @Test
    fun minutesInsideOtherWordsAreNotCounted() {
        assertTrue(UberCardOfferExtractor.extract(listOf("EGP 80", "minimum fare policy", "5 minimum"))
            .rawUnlabelledMinutes.isEmpty())
    }

    // ---- Unverified role words assign nothing ----

    @Test
    fun unverifiedTripWordsDoNotAssignTripDistance() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "Trip 40 km", "رحلة 40 كم", "مشوار 58 دقيقة"))
        assertNull(fields.tripKm)
        assertNull(fields.tripMinutes)
        assertEquals(listOf(40.0, 40.0), fields.rawUnlabelledKm)
    }

    @Test
    fun unverifiedAwayWordDoesNotAssignPickup() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "3 min away", "1.2 km away"))
        assertNull(fields.pickupKm)
        assertNull(fields.pickupMinutes)
        assertEquals(listOf(1.2), fields.rawUnlabelledKm)
        assertEquals(listOf(3.0), fields.rawUnlabelledMinutes)
    }

    @Test
    fun ambiguousUnlabelledDistancesAreKeptRawAndNotAssigned() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "3.2 كم", "40.6 كم", "58 دقيقة"))
        assertEquals(listOf(3.2, 40.6), fields.rawUnlabelledKm)
        assertNull(fields.tripKm)
        assertNull(fields.pickupKm)
    }

    @Test
    fun unlabelledZeroIsNeverSubstitutedForAMissingField() {
        val fields = UberCardOfferExtractor.extract(listOf("EGP 250", "0 km", "0 دقيقة"))
        assertEquals(listOf(0.0), fields.rawUnlabelledKm)
        assertNull(fields.tripKm)
        assertNull(fields.tripMinutes)
        assertFalse(fields.isComplete)
    }

    // ---- Completeness matches the analyzer's offer-level requirements ----

    @Test
    fun completeRequiresPickupDistanceAndPickupTimeAsWellAsTrip() {
        assertTrue(fields(pickupKm = 1.2, tripKm = 40.6, pickupMinutes = 3.0, tripMinutes = 58.0).isComplete)
        assertFalse(fields(pickupKm = 1.2, tripKm = 40.6, tripMinutes = 58.0).isComplete)
        assertFalse(fields(tripKm = 40.6, pickupMinutes = 3.0, tripMinutes = 58.0).isComplete)
    }

    @Test
    fun missingFieldCodesUseTheAnalyzerNames() {
        val missing = fields(tripKm = 40.6, tripMinutes = 58.0).missingFields()
        assertEquals(listOf("pickupDistance", "pickupTime"), missing)
    }

    @Test
    fun ambiguousFieldIsReportedWithSuffix() {
        val ambiguous = fields(tripMinutes = 58.0).copy(tripKmAmbiguous = true)
        assertTrue(ambiguous.missingFields().contains("tripDistance_ambiguous"))
    }

    // ---- Canonical text for the shared parser ----

    @Test
    fun canonicalTextWritesOnlyFieldsThatHaveAValue() {
        val text = UberCardOfferExtractor.canonicalText(fields(pickupKm = 1.2, tripKm = 40.6, pickupMinutes = 3.0, tripMinutes = 58.0))
        assertEquals(
            "Fare: 250.00 EGP\nTrip distance: 40.60 km\nPickup distance: 1.20 km\nTrip duration: 58.00 min\nPickup time: 3.00 min",
            text,
        )
    }

    @Test
    fun loneAmountWithoutAnyDistanceMinuteOrHourIsNotCanonicalised() {
        val fields = UberCardOfferExtractor.extract(listOf("Bonus 20 EGP"))
        assertEquals(20.0, fields.fareEgp!!, 0.0001)
        assertNull(UberCardOfferExtractor.canonicalText(fields))
    }
}
