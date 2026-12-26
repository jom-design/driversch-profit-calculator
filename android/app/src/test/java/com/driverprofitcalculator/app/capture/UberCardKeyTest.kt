package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each distinct card needs its own store id, or a newer card replaces an unimported one. */
class UberCardKeyTest {

    @Test
    fun differentCardsGetDifferentKeys() {
        val one = UberCardAccessibilityService.cardKeyFor("Fare: 250.36 EGP\nTrip distance: 40.60 km")
        val two = UberCardAccessibilityService.cardKeyFor("Fare: 80.39 EGP\nTrip distance: 14.30 km")
        assertNotEquals(one, two)
    }

    @Test
    fun identicalCardKeepsTheSameKeySoRedeliveryIsADuplicate() {
        val text = "Fare: 250.36 EGP\nTrip duration: 58.00 min"
        assertEquals(UberCardAccessibilityService.cardKeyFor(text), UberCardAccessibilityService.cardKeyFor(text))
    }

    @Test
    fun keyStaysInTheAccessibilityNamespace() {
        val key = UberCardAccessibilityService.cardKeyFor("Fare: 250.36 EGP")
        assertTrue(key.startsWith("accessibility:uber:card:"))
        assertEquals("accessibility:uber:card:".length + 32, key.length)
    }
}
