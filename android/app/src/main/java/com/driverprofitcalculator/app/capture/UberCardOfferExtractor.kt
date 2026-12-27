package com.driverprofitcalculator.app.capture

/**
 * Values read from an Uber card. A value is assigned to a field only when a label for that field is
 * on the card. Other numbers are kept in raw lists for diagnostics and are never assigned.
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
    /** Distance and minute values on lines that have no label. */
    val rawUnlabelledKm: List<Double>,
    val rawUnlabelledMinutes: List<Double>,
    /** Hour values. Hours are never converted to minutes here, so they never become a duration. */
    val rawHours: List<Double>,
    /** The card says the pickup takes less than one minute, which has no number. Never converted to 0. */
    val pickupTimeBelowOneMinute: Boolean = false,
    /** Per-km return as displayed by Uber (not our profit per km). */
    val displayedReturnPerKm: Double? = null,
    /** "الدفع النقدي" is shown on the card. */
    val paymentCash: Boolean = false,
    /** "صافي رسوم الخدمة" is shown. The card gives no fee amount for it. */
    val serviceFeeLabelSeen: Boolean = false,
    /** Why the fare was held back for manual review: fare_implausible, fare_unverified or fare_inconsistent. */
    val fareRejectedReason: String? = null,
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
        if (fareEgp == null) out += when {
            fareRejectedReason != null -> fareRejectedReason
            fareCandidates > 1 -> "fare_ambiguous"
            else -> "fare"
        }
        if (pickupKm == null) out += if (pickupKmAmbiguous) "pickupDistance_ambiguous" else "pickupDistance"
        if (tripKm == null) out += if (tripKmAmbiguous) "tripDistance_ambiguous" else "tripDistance"
        if (pickupMinutes == null) {
            out += when {
                pickupMinutesAmbiguous -> "pickupTime_ambiguous"
                pickupTimeBelowOneMinute -> "pickupTime_below_one_minute"
                else -> "pickupTime"
            }
        }
        if (tripMinutes == null) out += if (tripMinutesAmbiguous) "duration_ambiguous" else "duration"
        if (rawHours.isNotEmpty()) out += "hours_not_converted"
        return out
    }

    /** True when the card shows the pickup distance as 0 km. Uber rounds it, so 0 is not proof of no distance. */
    val pickupKmDisplayedZero: Boolean get() = pickupKm == 0.0
}

/**
 * Labels verified on two real Uber card screenshots (see docs/uber-card-label-evidence.md).
 * A label assigns a role only to the numbers on the same line.
 */
internal object UberCardLabels {
    /** «على بُعد» (at a distance of): pickup. Holds the pickup minutes and the pickup km on that line. */
    val pickupRoleLabels: List<Regex> = listOf(Regex("على\\s+بُ?عد"))

    /** «مشوار لمدة» (trip for a duration of): trip. Holds the trip minutes and «لمسافة» trip km on that line. */
    val tripRoleLabels: List<Regex> = listOf(Regex("مشوار\\s+لمدة"))

    /** «أقل من دقيقة» on a pickup line: the time is below one minute and has no number. */
    val belowOneMinute = Regex("أقل\\s+من\\s+دقيقة")

    /** «الدفع النقدي» (cash payment). */
    val cashPayment = Regex("الدفع\\s+النقدي")

    /** «صافي رسوم الخدمة» (net service fee). The card shows the label only. */
    val serviceFeeLabel = Regex("صافي\\s+رسوم\\s+الخدمة")
}

internal object UberCardOfferExtractor {
    private const val NUM = "[0-9]+(?:[.,][0-9]+)*"
    // An amount followed by "/" is a per-unit figure (for example "6.14 ج.م./ كم"), not a fare.
    private val amountAfterUnit = Regex("(?:egp|e£|جنيه|ج\\.م)\\s*($NUM)(?![\\s.]*/)", RegexOption.IGNORE_CASE)
    private val amountBeforeUnit = Regex("($NUM)\\s*(?:egp|e£|جنيه|ج\\.م)(?![\\s.]*/)", RegexOption.IGNORE_CASE)
    private val perKmReturn = Regex("($NUM)\\s*(?:جنيه|ج\\.?\\s?م\\.?)\\s*/\\s*كم", RegexOption.IGNORE_CASE)
    private val kmValue = Regex("($NUM)\\s*(?:km(?![a-z])|كلم|كم)", RegexOption.IGNORE_CASE)
    private val minuteValue = Regex(
        "($NUM)\\s*(?:mins?(?![a-z])|minutes?|دقيقة|دقيقه|دقائق|دق|د)(?![\\p{L}])",
        RegexOption.IGNORE_CASE,
    )
    private val hourValue = Regex(
        "($NUM)\\s*(?:hrs?(?![a-z])|hours?(?![a-z])|ساعات|ساعه|ساعة)(?![\\p{L}])",
        RegexOption.IGNORE_CASE,
    )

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
        val returnPerKm = LinkedHashSet<Double>()
        var belowOneMinute = false
        var cash = false
        var serviceFee = false
        var anyRoleLine = false
        for (raw in lines) {
            val line = normalizeDigits(raw)
            amountAfterUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; fares += it } }
            amountBeforeUnit.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; fares += it } }
            perKmReturn.findAll(line).forEach { m -> parseNumber(m.groupValues[1])?.let { returnPerKm += it } }
            if (UberCardLabels.cashPayment.containsMatchIn(line)) cash = true
            if (UberCardLabels.serviceFeeLabel.containsMatchIn(line)) serviceFee = true
            val role = roleOf(line)
            if (role != Role.NONE) anyRoleLine = true
            if (role == Role.PICKUP && UberCardLabels.belowOneMinute.containsMatchIn(line)) belowOneMinute = true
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
        // Accessibility often splits the amount and its unit into separate text nodes ("80,68" then "ج.م.").
        // Only when no amount is found on a single line, read the joined text for the fare. The unit is
        // still required, and a figure followed by "/" stays excluded.
        // Only on a card that has its own role-labelled lines, so an amount elsewhere on screen is not taken.
        // Two or more amounts found this way stay ambiguous (no guess).
        if (fares.isEmpty() && anyRoleLine) {
            val joined = lines.joinToString(" ") { normalizeDigits(it) }
            val joinedFound = LinkedHashSet<Double>()
            amountAfterUnit.findAll(joined).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; joinedFound += it } }
            amountBeforeUnit.findAll(joined).forEach { m -> parseNumber(m.groupValues[1])?.let { rawFares += it; joinedFound += it } }
            fares += joinedFound
        }
        val tripKmResolved = resolve(tripKm)
        val pickupKmResolved = resolve(pickupKm)
        val tripMinutesResolved = resolve(tripMinutes)
        val pickupMinutesResolved = resolve(pickupMinutes)
        val displayedRate = if (returnPerKm.size == 1) returnPerKm.first() else null
        val candidateFare = if (fares.size == 1) fares.first() else null
        val rejection = candidateFare?.let {
            validateFare(it, displayedRate, pickupKmResolved.value, tripKmResolved.value)
        }
        return UberCardFields(
            fareEgp = if (rejection == null) candidateFare else null,
            fareCandidates = fares.size,
            fareRejectedReason = rejection,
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
            rawHours = rawHours,
            pickupTimeBelowOneMinute = belowOneMinute && pickupMinutes.isEmpty(),
            displayedReturnPerKm = displayedRate,
            paymentCash = cash,
            serviceFeeLabelSeen = serviceFee,
        )
    }

    /** Above this a single Uber offer fare is not plausible; such a value is held back, never saved as the fare. */
    internal const val MAX_PLAUSIBLE_FARE_EGP = 2000.0

    /** Uber shows displayed rate = fare / (pickup km + trip km). Verified on four real cards within 0.1%. */
    internal const val RATE_CHECK_TOLERANCE = 0.03

    /**
     * Returns null when the fare is consistent with the rest of the card, or the reason it must be held back.
     * With a displayed rate, the fare must equal rate x (pickup km + trip km) within [RATE_CHECK_TOLERANCE].
     */
    internal fun validateFare(fare: Double, rate: Double?, pickupKm: Double?, tripKm: Double?): String? {
        if (fare <= 0.0 || fare > MAX_PLAUSIBLE_FARE_EGP) return "fare_implausible"
        if (rate == null) return null
        if (pickupKm == null || tripKm == null) return "fare_unverified"
        val expected = rate * (pickupKm + tripKm)
        return if (kotlin.math.abs(fare - expected) > RATE_CHECK_TOLERANCE * fare) "fare_inconsistent" else null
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
        val fare = fields.fareEgp
        val hasTripSignal = listOf(
            fields.rawTripKm, fields.rawPickupKm, fields.rawTripMinutes, fields.rawPickupMinutes,
            fields.rawUnlabelledKm, fields.rawUnlabelledMinutes, fields.rawHours,
        ).any { it.isNotEmpty() }
        if (!hasTripSignal) return null
        // Fare held back (rejected, or ambiguous): keep the labelled values and mark the offer for manual review.
        // The marker has no amount, so the analyzer reports the fare as missing and nothing is guessed.
        if (fare == null && fields.fareRejectedReason == null && fields.fareCandidates <= 1) return null
        val parts = mutableListOf(if (fare != null) "Fare: ${format(fare)} EGP" else "Trip offer (fare not verified)")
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
