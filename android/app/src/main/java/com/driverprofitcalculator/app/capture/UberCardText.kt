package com.driverprofitcalculator.app.capture

import android.view.accessibility.AccessibilityNodeInfo

/** Text read from one window tree, plus counts for diagnostics. Holds no decisions. */
internal data class CardReadResult(val lines: List<String>, val nodeCount: Int, val truncated: Boolean)

/** Walks a visible window tree and returns its text, without clicking or changing anything. */
internal object UberCardTextReader {
    const val MAX_NODES = 2000
    const val MAX_DEPTH = 48

    @Suppress("DEPRECATION")
    fun readLines(root: AccessibilityNodeInfo): CardReadResult {
        val lines = ArrayList<String>()
        var visited = 0
        var truncated = false
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null) return
            if (depth > MAX_DEPTH || visited >= MAX_NODES) {
                truncated = true
                return
            }
            visited++
            val text = node.text?.toString()?.trim().orEmpty()
            val description = node.contentDescription?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) lines += text
            if (description.isNotEmpty() && description != text) lines += description
            for (index in 0 until node.childCount) {
                val child = node.getChild(index)
                walk(child, depth + 1)
                child?.recycle()
            }
        }
        walk(root, 0)
        return CardReadResult(lines, visited, truncated)
    }
}

/**
 * Decides whether visible text looks like a trip offer and joins it for the existing parser.
 * It adds no fields of its own: fare, distances and duration are still extracted by TripOfferParser.
 */
internal object UberCardTextParser {
    private const val MAX_LINES = 80
    private const val MAX_TEXT = 4000
    private val offerTokens = setOf("egp", "e£", "جنيه", "ج.م", "km", "كم", "min", "mins", "minutes", "دقيقة", "دقائق")

    /** A number directly followed by a unit, or a currency directly followed by a number. */
    private val amountWithUnit = Regex(
        "[0-9\u0660-\u0669][0-9\u0660-\u0669.,]*\\s*(?:egp|e£|جنيه|ج\\.م|km|كم|mins?|دقيقة|دقائق)|" +
            "(?:egp|e£)\\s*[0-9\u0660-\u0669][0-9\u0660-\u0669.,]*",
        RegexOption.IGNORE_CASE,
    )

    fun cardTextOrNull(lines: List<String>): String? {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_LINES)
        if (clean.isEmpty()) return null
        val hasOfferSignal = clean.any { line ->
            amountWithUnit.containsMatchIn(line) ||
                line.split(Regex("[\\s,،]+")).any { token -> token.trim('.', ':', '(', ')').lowercase() in offerTokens }
        }
        if (!hasOfferSignal) return null
        return clean.joinToString("\n").take(MAX_TEXT)
    }
}
