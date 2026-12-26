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
    /** Comma-separated required or optional fields that are missing or ambiguous on the last card, or "none". */
    @Volatile var lastMissingFields: String = "none"
        internal set
    /** True when the last card lacked a required field, so it goes to manual review as incomplete. */
    @Volatile var lastIncomplete: Boolean = false
        internal set
    /** Every number found on the last card, grouped by its label decision, for later parser improvements. */
    @Volatile var lastRawValues: String = "none"
        internal set
    /** Recommendation the native analyzer stored for the last accessibility offer, or "none". */
    @Volatile var lastAnalysis: String = "none"
        internal set
    @Volatile var connectedAtMillis: Long = 0L
        internal set
    @Volatile var connectCount: Int = 0
        internal set
    @Volatile var unbindCount: Int = 0
        internal set
    @Volatile var interruptCount: Int = 0
        internal set
    /** Last lifecycle callback of the accessibility service: created, connected, unbound, interrupted, destroyed. */
    @Volatile var lastLifecycle: String = "none"
        internal set
    /** True when the live service info asks for interactive windows, as the config file declares. */
    @Volatile var liveFlagsOk: Boolean = false
        internal set
    /** Simple class name of the last exception raised while reading Android's accessibility state. */
    @Volatile var lastStatusError: String = "none"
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
    /**
     * Where the setup stands, from what Android stores, what the system lists, and whether this process is bound.
     * "stored_not_listed" means the switch is saved as ON but Android does not run the service.
     */
    fun setupStage(storedExact: Boolean, storedOtherClass: Boolean, listed: Boolean, connected: Boolean): String = when {
        listed && connected -> "connected"
        listed -> "listed_not_connected"
        storedExact -> "stored_not_listed"
        storedOtherClass -> "stale_component"
        else -> "not_enabled"
    }

    fun diagnose(
        enabledInSettings: Boolean,
        connected: Boolean,
        consented: Boolean,
        eventsSeen: Long,
        lastReason: String,
        lastOutcome: String,
        storedExact: Boolean = false,
        storedOtherClass: Boolean = false,
    ): String = when {
        !enabledInSettings && storedExact -> "stored_not_listed"
        !enabledInSettings && storedOtherClass -> "stale_component"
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
