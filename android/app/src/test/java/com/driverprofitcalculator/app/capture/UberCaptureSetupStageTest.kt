package com.driverprofitcalculator.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class UberCaptureSetupStageTest {

    @Test
    fun connectedOnlyWhenListedAndBound() {
        assertEquals("connected", UberCaptureDiagnostics.setupStage(true, false, listed = true, connected = true))
        assertEquals("listed_not_connected", UberCaptureDiagnostics.setupStage(true, false, listed = true, connected = false))
    }

    @Test
    fun switchStoredOnButNotListedIsReportedAsItsOwnStage() {
        assertEquals("stored_not_listed", UberCaptureDiagnostics.setupStage(true, false, listed = false, connected = false))
    }

    @Test
    fun oldComponentOfThisAppIsReportedAsStale() {
        assertEquals("stale_component", UberCaptureDiagnostics.setupStage(false, true, listed = false, connected = false))
    }

    @Test
    fun nothingStoredIsNotEnabled() {
        assertEquals("not_enabled", UberCaptureDiagnostics.setupStage(false, false, listed = false, connected = false))
    }

    @Test
    fun diagnosePointsAtStoredButNotRunningService() {
        val code = UberCaptureDiagnostics.diagnose(
            enabledInSettings = false, connected = false, consented = true, eventsSeen = 0L,
            lastReason = "not_started", lastOutcome = "none", storedExact = true,
        )
        assertEquals("stored_not_listed", code)
    }

    @Test
    fun diagnoseKeepsPlainNotEnabledWhenNothingStored() {
        val code = UberCaptureDiagnostics.diagnose(false, false, true, 0L, "not_started", "none")
        assertEquals("not_enabled", code)
    }
}
