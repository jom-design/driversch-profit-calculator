package com.driverprofitcalculator.app.capture

/**
 * Counters and codes for the Uber accessibility path. Holds counts, codes and timestamps only:
 * never card text, notification text or amounts.
 */
internal object UberCaptureDiagnostics {
    @Volatile var eventsFromUber: Long = 0L
        internal set
    @Volatile var lastEventAtMillis: Long = 0L
        internal set
    @Volatile var lastEventType: String = "none"
        internal set
    @Volatile var lastWindowCount: Int = -1
        internal set
    @Volatile var lastNodeCount: Int = -1
        internal set
    @Volatile var lastLineCount: Int = -1
        internal set
    @Volatile var lastTruncated: Boolean = false
        internal set
    @Volatile var lastFareCandidates: Int = 0
        internal set
    @Volatile var lastFareFound: Boolean = false
        internal set
    @Volatile var lastTripKmFound: Boolean = false
        internal set
    @Volatile var lastPickupKmFound: Boolean = false
        internal set
    @Volatile var lastTripMinutesFound: Boolean = false
        internal set
    @Volatile var lastUnlabelledValues: Int = 0
        internal set
    /** Recommendation the native analyzer stored for the last accessibility offer, or "none". */
    @Volatile var lastAnalysis: String = "none"
        internal set
    /** Code of the last result from the shared processor for an accessibility card. */
    @Volatile var lastOutcome: String = "none"
        internal set

    fun outcomeCode(outcome: CaptureOutcome): String = when (outcome) {
        is CaptureOutcome.Stored -> "stored"
        is CaptureOutcome.Duplicate -> "duplicate"
        is CaptureOutcome.Removed -> "removed"
        CaptureOutcome.UnsupportedPackage -> "unsupported_package"
        CaptureOutcome.ProviderDisabled -> "provider_disabled"
        CaptureOutcome.GroupSummary -> "group_summary"
        CaptureOutcome.EmptyPayload -> "empty_payload"
        CaptureOutcome.NotRelevant -> "not_relevant"
        CaptureOutcome.ParserFailure -> "parser_failure"
        CaptureOutcome.PersistenceFailure -> "persistence_failure"
    }

    /**
     * Names the first stage that stopped the path, in order. Each stage is checked only after the
     * earlier ones passed, so the answer points at one specific place to fix.
     */
    fun diagnose(
        enabledInSettings: Boolean,
        connected: Boolean,
        consented: Boolean,
        eventsSeen: Long,
        lastReason: String,
        lastOutcome: String,
    ): String = when {
        !enabledInSettings -> "not_enabled"
        !connected -> "not_connected"
        !consented -> "not_consented"
        eventsSeen == 0L -> "no_events"
        lastReason == UberCardReason.NO_WINDOW.code -> "no_window"
        lastReason == UberCardReason.EMPTY_TREE.code -> "empty_tree"
        lastReason == UberCardReason.NO_OFFER_TEXT.code -> "parser_no_offer"
        lastReason == UberCardReason.NO_FARE.code -> "fare_not_found"
        lastOutcome == "stored" || lastOutcome == "duplicate" -> "extracted"
        lastOutcome == "not_relevant" -> "processor_not_relevant"
        lastOutcome != "none" -> "processor_$lastOutcome"
        lastReason == UberCardReason.SUBMITTED.code || lastReason == UberCardReason.DUPLICATE_RECENT.code -> "waiting_for_processor"
        else -> "waiting_for_card"
    }
}
