package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class UberCaptureDiagnosisTest {

    private fun diagnose(
        enabled: Boolean = true,
        connected: Boolean = true,
        consented: Boolean = true,
        events: Long = 3,
        reason: String = "submitted",
        outcome: String = "none",
    ) = UberCaptureDiagnostics.diagnose(enabled, connected, consented, events, reason, outcome)

    @Test
    fun eachStageIsNamedInOrder() {
        assertEquals("not_enabled", diagnose(enabled = false))
        assertEquals("not_connected", diagnose(connected = false))
        assertEquals("not_consented", diagnose(consented = false))
        assertEquals("no_events", diagnose(events = 0))
        assertEquals("no_window", diagnose(reason = "no_window"))
        assertEquals("empty_tree", diagnose(reason = "empty_tree"))
        assertEquals("parser_no_offer", diagnose(reason = "no_offer_text"))
        assertEquals("processor_not_relevant", diagnose(outcome = "not_relevant"))
        assertEquals("extracted", diagnose(outcome = "stored"))
        assertEquals("extracted", diagnose(outcome = "duplicate"))
        assertEquals("processor_parser_failure", diagnose(outcome = "parser_failure"))
        assertEquals("waiting_for_processor", diagnose(outcome = "none"))
        assertEquals("waiting_for_card", diagnose(reason = "not_started", events = 1))
    }

    @Test
    fun emptyTreeIsDistinctFromNoEvents() {
        assertEquals("no_events", diagnose(events = 0, reason = "empty_tree"))
        assertEquals("empty_tree", diagnose(events = 1, reason = "empty_tree"))
    }

    @Test
    fun outcomeCodesCoverEveryProcessorResult() {
        assertEquals("not_relevant", UberCaptureDiagnostics.outcomeCode(CaptureOutcome.NotRelevant))
        assertEquals("stored", UberCaptureDiagnostics.outcomeCode(CaptureOutcome.Stored("id", false)))
        assertEquals("duplicate", UberCaptureDiagnostics.outcomeCode(CaptureOutcome.Duplicate("id")))
        assertEquals("provider_disabled", UberCaptureDiagnostics.outcomeCode(CaptureOutcome.ProviderDisabled))
    }

    @Test
    fun xmlConfigRequestsWindowsWithoutGestureCapability() {
        val config = File("src/main/res/xml/uber_card_accessibility_config.xml").readText()
        assertEquals(true, config.contains("flagRetrieveInteractiveWindows"))
        assertEquals(true, config.contains("canRetrieveWindowContent=\"true\""))
        assertEquals(false, config.contains("canPerformGestures=\"true\""))
        assertEquals(true, config.contains("packageNames=\"com.ubercab.driver\""))
    }
}
