package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UberCardTextParserTest {

    @Test
    fun ordinaryScreenTextWithoutOfferSignalIsIgnored() {
        assertNull(UberCardTextParser.cardTextOrNull(listOf("Trips", "Settings", "Help")))
    }

    @Test
    fun emptyAndBlankLinesProduceNothing() {
        assertNull(UberCardTextParser.cardTextOrNull(emptyList()))
        assertNull(UberCardTextParser.cardTextOrNull(listOf("   ", "")))
    }

    @Test
    fun offerWithCurrencyIsJoinedAndDeduplicated() {
        val text = UberCardTextParser.cardTextOrNull(listOf("Accept", "95 EGP", "95 EGP", "3.2 km", "12 min"))
        assertEquals("Accept\n95 EGP\n3.2 km\n12 min", text)
    }

    @Test
    fun arabicUnitsAreRecognised() {
        assertEquals("150 جنيه\n4 كم", UberCardTextParser.cardTextOrNull(listOf("150 جنيه", "4 كم")))
        assertEquals("عرض\n20 دقيقة", UberCardTextParser.cardTextOrNull(listOf("عرض", "20 دقيقة")))
    }

    @Test
    fun wordsThatMerelyContainAUnitAreNotTreatedAsOffers() {
        assertNull(UberCardTextParser.cardTextOrNull(listOf("Kmart promotion", "minimum fare policy")))
    }

    @Test
    fun parserNeverInventsMissingValues() {
        // Only a distance is visible: the card text carries exactly that, with no fare or duration added.
        assertEquals("2.5 km", UberCardTextParser.cardTextOrNull(listOf("2.5 km")))
    }

    @Test
    fun currencyBeforeOrAfterAmountAndEgyptianPoundSymbolAreRecognised() {
        assertEquals("EGP 95", UberCardTextParser.cardTextOrNull(listOf("EGP 95")))
        assertEquals("95.00EGP", UberCardTextParser.cardTextOrNull(listOf("95.00EGP")))
        assertEquals("E£ 80", UberCardTextParser.cardTextOrNull(listOf("E£ 80")))
    }

    @Test
    fun arabicIndicDigitsWithUnitsAreRecognised() {
        assertEquals("٢٫٥ كم", UberCardTextParser.cardTextOrNull(listOf("٢٫٥ كم")))
        assertEquals("١٢ دقيقة", UberCardTextParser.cardTextOrNull(listOf("١٢ دقيقة")))
    }

    @Test
    fun bareNumbersWithoutUnitsAreNotOfferText() {
        assertNull(UberCardTextParser.cardTextOrNull(listOf("4.9", "1234", "Rating")))
    }
}
