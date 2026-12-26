package com.driverprofitcalculator.app.capture

/**
 * Values read from an Uber card. A value is assigned to a field only when the card shows a label
 * for it. Unlabelled numbers are kept in the raw lists for diagnostics and are never assigned.
 *
 * A field that has two different labelled values is marked ambiguous and left null.
 */
internal data class UberCardFields(
    val fareEgp: Double?,
    val fareCandidates: Int,
    val tripKm: Double?,
    val tripKmAmbiguous: Boolean,
    val pickupKm: Double?,
    val pickupKmAmbiguous: Boolean,
    val tripMinutes: Double?,
    val tripMinutesAmbiguous: Boolean,
    val pickupMinutes: Double?,
    val pickupMinutesAmbiguous: Boolean,
    /** Every value found, in order, before any label decision. Kept for later provider-specific parsing. */
    val rawFares: List<Double>,
    val rawTripKm: List<Double>,
    val rawPickupKm: List<Double>,
    val rawTripMinutes: List<Double>,
    val rawPickupMinutes: List<Double>,
    val rawUnlabelledKm: List<Double>,
    val rawUnlabelledMinutes: List<Double>,
) {
    /** Required for an offer to be complete: one fare, one trip distance and one trip duration. */
    val isComplete: Boolean get() = fareEgp != null && tripKm != null && tripMinutes != null

    /**
     * Why the offer is not complete, and which optional fields were ambiguous. The profit engine
     * receives the fields as null, so these names describe the gap for manual review and diagnostics.
     */
    fun missingFields(): List<String> {
        val out = mutableListOf<String>()
        when {
            fareEgp == null && fareCandidates > 1 -> out += "fare_ambiguous"
            fareEgp == null -> out += "fare_missing"
        }
        when {
            tripKmAmbiguous -> out += "trip_distance_ambiguous"
            tripKm == null -> out += "trip_distance_missing"
        }
        when {
            tripMinutesAmbiguous -> out += "trip_duration_ambiguous"
            tripMinutes == null -> out += "trip_duration_missing"
        }
        if (pickupKmAmbiguous) out += "pickup_distance_ambiguous"
        if (pickupMinutesAmbiguous) out += "pickup_time_ambiguous"
        return out
    }
}

/**
 * Pulls visible amounts out of Uber card text and turns labelled ones into the form that the shared
 * TripOfferParser understands. It never invents a value, never substitutes zero, and never assigns
 * an unlabelled number to trip or pickup.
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
        val rawFares = ArrayList<Double>()
        val tripKm = ArrayList<Double>()
        val pickupKm = ArrayList<Double>()
        val tripMinutes = ArrayList<Double>()
        val pickupMinutes = ArrayList<Double>()
        val unlabelledKm = ArrayList<Double>()
        val unlabelledMinutes = ArrayList<Double>()
        for (raw in lines) {
            val line = normalizeDigits(raw)
            amountAfterUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; fares += it } }
            amountBeforeUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; fares += it } }
            // A line with both pickup and trip words is treated as pickup, so it never lands in the trip field.
            val pickup = pickupWords.containsMatchIn(line)
            val trip = !pickup && tripWords.containsMatchIn(line)
            kmValue.findAll(line).forEach { m ->
                val value = parseNumber(m.groupValues[1]) ?: return@forEach
                when {
                    pickup -> pickupKm += value
                    trip -> tripKm += value
                    else -> unlabelledKm += value
                }
            }
            minuteValue.findAll(line).forEach { m ->
                val value = parseNumber(m.groupValues[1]) ?: return@forEach
                when {
                    pickup -> pickupMinutes += value
                    trip -> tripMinutes += value
                    else -> unlabelledMinutes += value
                }
            }
        }
        val tripKmResolved = resolve(tripKm)
        val pickupKmResolved = resolve(pickupKm)
        val tripMinutesResolved = resolve(tripMinutes)
        val pickupMinutesResolved = resolve(pickupMinutes)
        return UberCardFields(
            fareEgp = if (fares.size == 1) fares.first() else null,
            fareCandidates = fares.size,
            tripKm = tripKmResolved.value,
            tripKmAmbiguous = tripKmResolved.ambiguous,
            pickupKm = pickupKmResolved.value,
            pickupKmAmbiguous = pickupKmResolved.ambiguous,
            tripMinutes = tripMinutesResolved.value,
            tripMinutesAmbiguous = tripMinutesResolved.ambiguous,
            pickupMinutes = pickupMinutesResolved.value,
            pickupMinutesAmbiguous = pickupMinutesResolved.ambiguous,
            rawFares = rawFares,
            rawTripKm = tripKm,
            rawPickupKm = pickupKm,
            rawTripMinutes = tripMinutes,
            rawPickupMinutes = pickupMinutes,
            rawUnlabelledKm = unlabelledKm,
            rawUnlabelledMinutes = unlabelledMinutes,
        )
    }

    private data class Resolved(val value: Double?, val ambiguous: Boolean)

    /** One distinct value is accepted; repeats of the same value are fine, two different values are ambiguous. */
    private fun resolve(values: List<Double>): Resolved {
        val distinct = values.distinct()
        return when (distinct.size) {
            0 -> Resolved(null, false)
            1 -> Resolved(distinct.first(), false)
            else -> Resolved(null, true)
        }
    }

    /**
     * Labelled text for TripOfferParser. Returns null unless exactly one fare is visible and some
     * distance or duration appears on the card (labelled or not). Only labelled values are written.
     * A missing trip field is left out, so the parser reports it as missing rather than guessing.
     */
    fun canonicalText(fields: UberCardFields): String? {
        val fare = fields.fareEgp ?: return null
        val hasTripSignal = listOf(
            fields.rawTripKm, fields.rawPickupKm, fields.rawTripMinutes,
            fields.rawPickupMinutes, fields.rawUnlabelledKm, fields.rawUnlabelledMinutes,
        ).any { it.isNotEmpty() }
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
