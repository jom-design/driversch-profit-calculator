package com.driverprofitcalculator.app.capture

/**
 * Values found on an Uber card, with their role only when the card itself labels them.
 * An unlabelled distance or duration is counted but never assigned to pickup or trip.
 */
internal data class UberCardFields(
    val fareEgp: Double?,
    val fareCandidates: Int,
    val tripKm: Double?,
    val pickupKm: Double?,
    val tripMinutes: Double?,
    val unlabelledKm: Int,
    val unlabelledMinutes: Int,
    /** True when tripKm came from the only unlabelled distance on the card (no label was shown). */
    val tripKmFromUnlabelled: Boolean = false,
    /** True when tripMinutes came from the only unlabelled duration on the card. */
    val tripMinutesFromUnlabelled: Boolean = false,
)

/**
 * Pulls visible amounts out of Uber card text and turns them into the labelled form that the shared
 * TripOfferParser understands. It never invents a value, and it refuses to choose between two
 * different fares or two different trip distances.
 */
internal object UberCardOfferExtractor {
    private const val NUM = "[0-9]+(?:[.,][0-9]+)*"
    private val amountAfterUnit = Regex("(?:egp|e£|جنيه|ج\\.م)\\s*($NUM)", RegexOption.IGNORE_CASE)
    private val amountBeforeUnit = Regex("($NUM)\\s*(?:egp|e£|جنيه|ج\\.م)", RegexOption.IGNORE_CASE)
    private val kmValue = Regex("($NUM)\\s*(?:km(?![a-z])|كم|كيلومتر)", RegexOption.IGNORE_CASE)
    private val minuteValue = Regex("($NUM)\\s*(?:mins?(?![a-z])|minutes?|دقيقة|دقائق)", RegexOption.IGNORE_CASE)
    private val pickupWords = Regex("pickup|away|to\\s+rider|الوصول|الاستلام|للراكب|للعميل", RegexOption.IGNORE_CASE)
    private val tripWords = Regex("trip|الرحلة|رحلة|مشوار", RegexOption.IGNORE_CASE)

    fun extract(lines: List<String>): UberCardFields {
        val fares = LinkedHashSet<Double>()
        val tripKm = ArrayList<Double>()
        var pickupKm: Double? = null
        val tripMinutes = ArrayList<Double>()
        val unlabelledKmValues = ArrayList<Double>()
        val unlabelledMinuteValues = ArrayList<Double>()
        for (raw in lines) {
            val line = normalizeDigits(raw)
            amountAfterUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { fares += it } }
            amountBeforeUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { fares += it } }
            val pickup = pickupWords.containsMatchIn(line)
            val trip = !pickup && tripWords.containsMatchIn(line)
            kmValue.findAll(line).forEach { m ->
                val value = parseNumber(m.groupValues[1]) ?: return@forEach
                when {
                    pickup -> if (pickupKm == null) pickupKm = value
                    trip -> tripKm += value
                    else -> unlabelledKmValues += value
                }
            }
            minuteValue.findAll(line).forEach { m ->
                val value = parseNumber(m.groupValues[1]) ?: return@forEach
                when {
                    pickup -> Unit // pickup time is not used by the profit engine
                    trip -> tripMinutes += value
                    else -> unlabelledMinuteValues += value
                }
            }
        }
        // An unlabelled value is used only when it is the single distinct value on the card and no
        // labelled trip value exists. Two different unlabelled values could be pickup and trip, so neither is used.
        val unlabelledTripKm = if (tripKm.isEmpty()) unlabelledKmValues.distinct().singleOrNull() else null
        val unlabelledTripMinutes = if (tripMinutes.isEmpty()) unlabelledMinuteValues.distinct().singleOrNull() else null
        return UberCardFields(
            fareEgp = if (fares.size == 1) fares.first() else null,
            fareCandidates = fares.size,
            tripKm = tripKm.distinct().singleOrNull() ?: unlabelledTripKm,
            pickupKm = pickupKm,
            tripMinutes = tripMinutes.distinct().singleOrNull() ?: unlabelledTripMinutes,
            unlabelledKm = unlabelledKmValues.size,
            unlabelledMinutes = unlabelledMinuteValues.size,
            tripKmFromUnlabelled = tripKm.isEmpty() && unlabelledTripKm != null,
            tripMinutesFromUnlabelled = tripMinutes.isEmpty() && unlabelledTripMinutes != null,
        )
    }

    /**
     * Labelled text for TripOfferParser. Returns null unless a single fare and at least one distance
     * or duration are visible, so a lone amount is not treated as an offer.
     */
    fun canonicalText(fields: UberCardFields): String? {
        val fare = fields.fareEgp ?: return null
        val hasTripSignal = fields.tripKm != null || fields.pickupKm != null || fields.tripMinutes != null ||
            fields.unlabelledKm > 0 || fields.unlabelledMinutes > 0
        if (!hasTripSignal) return null
        val parts = mutableListOf("Fare: ${format(fare)} EGP")
        fields.tripKm?.let { parts += "Trip distance: ${format(it)} km" }
        fields.pickupKm?.let { parts += "Pickup distance: ${format(it)} km" }
        fields.tripMinutes?.let { parts += "Trip duration: ${format(it)} min" }
        return parts.joinToString("\n")
    }

    private fun format(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)

    private fun normalizeDigits(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            append(
                when (ch) {
                    in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                    in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                    '\u066B' -> '.'
                    '\u066C' -> ','
                    else -> ch
                },
            )
        }
    }

    /** "1,250.50" and "1250,50" both resolve; "1,250" is a thousands separator, "2,5" a decimal comma. */
    private fun parseNumber(raw: String): Double? {
        val value = when {
            raw.contains('.') && raw.contains(',') -> raw.replace(",", "")
            raw.contains(',') -> {
                val digitsAfter = raw.substringAfterLast(',').length
                if (digitsAfter == 3) raw.replace(",", "") else raw.replace(',', '.')
            }
            else -> raw
        }
        return value.toDoubleOrNull()?.takeIf { it >= 0.0 && it.isFinite() }
    }
}
