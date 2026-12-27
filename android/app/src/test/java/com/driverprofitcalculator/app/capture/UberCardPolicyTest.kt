package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UberCardPolicyTest {

    private val card = listOf("Accept", "95 EGP", "3.2 km", "12 min")

    /** Same card; the distance and minutes have no verified role label, so they stay missing for manual review. */
    private val unlabelledCard = card

    @Test
    fun serviceNotConsentedNeverReadsOrSubmits() {
        val decision = UberCardPolicy.decide(consented = false, hasWindow = true, lines = card,
            lastText = null, lastAtMillis = 0L, nowMillis = 10_000L)
        assertEquals(UberCardReason.NOT_CONSENTED, decision.reason)
        assertNull(decision.text)
    }

    @Test
    fun consentedWithCardSubmitsTheCardText() {
        val decision = UberCardPolicy.decide(true, true, card, null, 0L, 10_000L)
        assertEquals(UberCardReason.SUBMITTED, decision.reason)
        // No role label is verified for Uber trip values, so only the verified fare is written.
        assertEquals("Fare: 95.00 EGP", decision.text)
    }

    @Test
    fun unlabelledCardSubmitsOnlyTheFareAsIncomplete() {
        val decision = UberCardPolicy.decide(true, true, unlabelledCard, null, 0L, 10_000L)
        assertEquals(UberCardReason.SUBMITTED, decision.reason)
        assertEquals("Fare: 95.00 EGP", decision.text)
    }

    @Test
    fun noActiveWindowIsReportedWithoutSubmitting() {
        val decision = UberCardPolicy.decide(true, false, emptyList(), null, 0L, 10_000L)
        assertEquals(UberCardReason.NO_WINDOW, decision.reason)
    }

    @Test
    fun windowWithNoReadableTextIsReportedAsEmptyTree() {
        val decision = UberCardPolicy.decide(true, true, emptyList(), null, 0L, 10_000L)
        assertEquals(UberCardReason.EMPTY_TREE, decision.reason)
        assertNull(decision.text)
    }

    @Test
    fun cardDisappearingReportsNoOfferTextInsteadOfStaleOffer() {
        val decision = UberCardPolicy.decide(true, true, listOf("Trips", "Help"), "Accept\n95 EGP", 0L, 10_000L)
        assertEquals(UberCardReason.NO_OFFER_TEXT, decision.reason)
        assertNull(decision.text)
    }

    @Test
    fun sameCardWithinDebounceWindowIsNotSubmittedAgain() {
        val first = UberCardPolicy.decide(true, true, card, null, 0L, 10_000L)
        val repeat = UberCardPolicy.decide(true, true, card, first.text, 10_000L, 11_000L)
        assertEquals(UberCardReason.DUPLICATE_RECENT, repeat.reason)
    }

    @Test
    fun sameCardAfterWindowIsSubmittedAgain() {
        val repeat = UberCardPolicy.decide(true, true, card, "Accept\n95 EGP\n3.2 km\n12 min", 10_000L,
            10_000L + UberCardPolicy.DEBOUNCE_MS + 1)
        assertEquals(UberCardReason.SUBMITTED, repeat.reason)
    }

    @Test
    fun changedCardInsideWindowIsSubmitted() {
        val changed = UberCardPolicy.decide(true, true, listOf("Accept", "120 EGP", "3.2 km"),
            "Accept\n95 EGP\n3.2 km\n12 min", 10_000L, 10_500L)
        assertEquals(UberCardReason.SUBMITTED, changed.reason)
    }

    @Test
    fun distanceWithoutFareIsNotAnOffer() {
        val decision = UberCardPolicy.decide(true, true, listOf("2.5 km"), null, 0L, 10_000L)
        assertEquals(UberCardReason.NO_OFFER_TEXT, decision.reason)
        assertNull(decision.text)
    }

    @Test
    fun ambiguousFaresAreKeptForReviewWithoutAnyFareGuessed() {
        val decision = UberCardPolicy.decide(true, true, listOf("EGP 120", "EGP 250", "3 km"), null, 0L, 10_000L)
        assertEquals(UberCardReason.SUBMITTED, decision.reason)
        assertTrue(decision.text!!.startsWith("Trip offer (fare not verified)"))
        assertFalse(decision.text!!.contains("Fare:"))
    }

    @Test
    fun captureSourcesNeverPerformControlActions() {
        val forbidden = listOf("performAction", "performGlobalAction", "dispatchGesture", "GestureDescription", "ACTION_CLICK")
        val sources = listOf(
            "UberCardAccessibilityService.kt", "UberCardText.kt", "UberCardPolicy.kt", "UberCardAccessStatus.kt",
            "UberCaptureDiagnostics.kt", "UberCardOfferExtractor.kt",
        ).map { File("src/main/java/com/driverprofitcalculator/app/capture/$it") }
        for (file in sources) {
            val text = file.readText()
            for (token in forbidden) {
                assertEquals("$token found in ${file.name}", false, text.contains(token))
            }
        }
    }
}
