package com.driverprofitcalculator.app.capture

/** Why a card read did or did not produce offer text. Exposed to the driver as a diagnostic code. */
internal enum class UberCardReason(val code: String) {
    NOT_CONSENTED("not_consented"),
    NO_WINDOW("no_window"),
    EMPTY_TREE("empty_tree"),
    NO_OFFER_TEXT("no_offer_text"),
    NO_FARE("no_fare"),
    DUPLICATE_RECENT("duplicate_recent"),
    SUBMITTED("submitted"),
}

internal data class UberCardDecision(val reason: UberCardReason, val text: String? = null)

/** Pure decision logic for one accessibility event. It never reads the screen itself. */
internal object UberCardPolicy {
    const val DEBOUNCE_MS = 3_000L

    fun decide(
        consented: Boolean,
        hasWindow: Boolean,
        lines: List<String>,
        lastText: String?,
        lastAtMillis: Long,
        nowMillis: Long,
    ): UberCardDecision {
        if (!consented) return UberCardDecision(UberCardReason.NOT_CONSENTED)
        if (!hasWindow) return UberCardDecision(UberCardReason.NO_WINDOW)
        if (lines.isEmpty()) return UberCardDecision(UberCardReason.EMPTY_TREE)
        val fields = UberCardOfferExtractor.extract(lines)
        if (fields.fareCandidates == 0) return UberCardDecision(UberCardReason.NO_OFFER_TEXT)
        val text = UberCardOfferExtractor.canonicalText(fields) ?: return UberCardDecision(UberCardReason.NO_FARE)
        if (text == lastText && nowMillis - lastAtMillis < DEBOUNCE_MS) {
            return UberCardDecision(UberCardReason.DUPLICATE_RECENT)
        }
        return UberCardDecision(UberCardReason.SUBMITTED, text)
    }
}
