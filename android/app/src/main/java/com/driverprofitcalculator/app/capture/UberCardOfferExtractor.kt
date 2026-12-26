package com.driverprofitcalculator.app.capture

/**
 * Values read from an Uber card. A value is assigned to a field only when a verified label for that
 * field is on the card. Other numbers are kept in raw lists for diagnostics and are never assigned.
 *
 * A field with two different values is marked ambiguous and left null.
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
    /** Every value found, in order, before any label decision. */
    val rawFares: List<Double>,
    val rawTripKm: List<Double>,
    val rawPickupKm: List<Double>,
    val rawTripMinutes: List<Double>,
    val rawPickupMinutes: List<Double>,
    /** Distance and minute values on lines that have no verified role label. */
    val rawUnlabelledKm: List<Double>,
    val rawUnlabelledMinutes: List<Double>,
    /** Hour values. Hours are never converted to minutes here, so they never become a duration. */
    val rawHours: List<Double>,
) {
    /**
     * Complete means every offer-level value the profit analyzer requires is present and unambiguous:
     * fare, pickup distance, trip distance, pickup time and trip duration. See docs/uber-card-field-requirements.md.
     */
    val isComplete: Boolean
        get() = fareEgp != null && pickupKm != null && tripKm != null && pickupMinutes != null && tripMinutes != null

    /**
     * Field codes that match TripOfferAnalyzer's missing-field codes, with "_ambiguous" suffix when
     * the card showed two different values. Empty only when [isComplete] is true.
     */
    fun missingFields(): List<String> {
        val out = mutableListOf<String>()
        if (fareEgp == null) out += if (fareCandidates > 1) "fare_ambiguous" else "fare"
        if (pickupKm == null) out += if (pickupKmAmbiguous) "pickupDistance_ambiguous" else "pickupDistance"
        if (tripKm == null) out += if (tripKmAmbiguous) "tripDistance_ambiguous" else "tripDistance"
        if (pickupMinutes == null) out += if (pickupMinutesAmbiguous) "pickupTime_ambiguous" else "pickupTime"
        if (tripMinutes == null) out += if (tripMinutesAmbiguous) "duration_ambiguous" else "duration"
        if (rawHours.isNotEmpty()) out += "hours_not_converted"
        return out
    }
}

/**
 * Units and labels verified against Pilot 1.0.61 (classes in platforms/uber and the shared
 * distance and fare patterns). A unit proves what a number measures, not which field it fills.
 * Role labels are empty because no Uber label has been verified for pickup or trip values yet.
 * Candidates that are not verified are listed in docs/uber-card-label-evidence.md and are not used.
 */
internal object UberCardLabels {
    val fareUnit = Regex("(?:egp|e£|جنيه|ج\\.م)", RegexOption.IGNORE_CASE)
    val kmUnit = Regex("(?:km(?![a-z])|كلم|كم)", RegexOption.IGNORE_CASE)
    val minuteUnit = Regex("(?:mins?(?![a-z])|minutes?|دقيقة|دقيقه|دقائق|دق)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    val hourUnit = Regex("(?:hrs?(?![a-z])|hours?(?![a-z])|ساعات|ساعه|ساعة)(?![\\p{L}])", RegexOption.IGNORE_CASE)

    /** Verified role labels. Empty until a label is confirmed on a real card or in a verified layout. */
    val pickupRoleLabels: List<Regex> = emptyList()
    val tripRoleLabels: List<Regex> = emptyList()
}

internal object UberCardOfferExtractor {
    private const val NUM = "[0-9]+(?:[.,][0-9]+)*"
    private val amountAfterUnit = Regex("(?:egp|e£|جنيه|ج\\.م)\\s*($NUM)", RegexOption.IGNORE_CASE)
    private val amountBeforeUnit = Regex("($NUM)\\s*(?:egp|e£|جنيه|ج\\.م)", RegexOption.IGNORE_CASE)
    private val kmValue = Regex("($NUM)\\s*(?:km(?![a-z])|كلم|كم)", RegexOption.IGNORE_CASE)
    private val minuteValue = Regex("($NUM)\\s*(?:mins?(?![a-z])|minutes?|دقيقة|دقيقه|دقائق|دق)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val hourValue = Regex("($NUM)\\s*(?:hrs?(?![a-z])|hours?(?![a-z])|ساعات|ساعه|ساعة)(?![\\p{L}])", RegexOption.IGNORE_CASE)

    private enum class Role { PICKUP, TRIP, NONE }

    private fun roleOf(line: String): Role = when {
        UberCardLabels.pickupRoleLabels.any { it.containsMatchIn(line) } -> Role.PICKUP
        UberCardLabels.tripRoleLabels.any { it.containsMatchIn(line) } -> Role.TRIP
        else -> Role.NONE
    }

    fun extract(lines: List<String>): UberCardFields {
        val fares = LinkedHashSet<Double>()
        val rawFares = ArrayList<Double>()
        val tripKm = ArrayList<Double>()
        val pickupKm = ArrayList<Double>()
        val tripMinutes = ArrayList<Double>()
        val pickupMinutes = ArrayList<Double>()
        val unlabelledKm = ArrayList<Double>()
        val unlabelledMinutes = ArrayList<Double>()
        val rawHours = ArrayList<Double>()
        for (raw in lines) {
            val line = normalizeDigits(raw)
            amountAfterUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; fares += it } }
            amountBeforeUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; fares += it } }
            val role = roleOf(line)
            kmValue.findAll(line).forEach { m ->
                val value = parseNumber(m.groupValues[1]) ?: return@forEach
                when (role) {
                    Role.PICKUP -> pickupKm += value
                    Role.TRIP -> tripKm += value
                    Role.NONE -> unlabelledKm += value
                }
            }
            hourValue.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawHours += it } }
            // A line with an hour unit is not read for minutes: "1 ساعة 5 دقائق" would otherwise read as 5 minutes.
            val hasHourUnit = hourValue.containsMatchIn(line)
            if (!hasHourUnit) {
                minuteValue.findAll(line).forEach { m ->
                    val value = parseNumber(m.groupValues[1]) ?: return@forEach
                    when (role) {
                        Role.PICKUP -> pickupMinutes += value
                        Role.TRIP -> tripMinutes += value
                        Role.NONE -> unlabelledMinutes += value
                    }
                }
            }
        }
        val trip = resolve(tripKm)
        val pickup = resolve(pickupKm)
        val tripTime = resolve(tripMinutes)
        val pickupTime = resolve(pickupMinutes)
        return UberCardFields(
            fareEgp = if (fares.size == 1) fares.first() else null,
            fareCandidates = fares.size,
            tripKm = trip.value,
            tripKmAmbiguous = trip.ambiguous,
            pickupKm = pickup.value,
            pickupKmAmbiguous = pickup.ambiguous,
            tripMinutes = tripTime.value,
            tripMinutesAmbiguous = tripTime.ambiguous,
            pickupMinutes = pickupTime.value,
            pickupMinutesAmbiguous = pickupTime.ambiguous,
            rawFares = rawFares,
            rawTripKm = tripKm,
            rawPickupKm = pickupKm,
            rawTripMinutes = tripMinutes,
            rawPickupMinutes = pickupMinutes,
            rawUnlabelledKm = unlabelledKm,
            rawUnlabelledMinutes = unlabelledMinutes,
            rawHours = rawHours,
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
     * distance, minute or hour value appears on the card. Only labelled fields are written, so a
     * missing field is left out and the parser reports it as missing.
     */
    fun canonicalText(fields: UberCardFields): String? {
        val fare = fields.fareEgp ?: return null
        val hasTripSignal = listOf(
            fields.rawTripKm, fields.rawPickupKm, fields.rawTripMinutes, fields.rawPickupMinutes,
            fields.rawUnlabelledKm, fields.rawUnlabelledMinutes, fields.rawHours,
        ).any { it.isNotEmpty() }
        if (!hasTripSignal) return null
        val parts = mutableListOf("Fare: ${format(fare)} EGP")
        fields.tripKm?.let { parts += "Trip distance: ${format(it)} km" }
        fields.pickupKm?.let { parts += "Pickup distance: ${format(it)} km" }
        fields.tripMinutes?.let { parts += "Trip duration: ${format(it)} min" }
        fields.pickupMinutes?.let { parts += "Pickup time: ${format(it)} min" }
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
