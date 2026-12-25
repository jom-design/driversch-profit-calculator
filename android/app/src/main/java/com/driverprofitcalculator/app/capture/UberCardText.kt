package com.driverprofitcalculator.app.capture

import android.view.accessibility.AccessibilityNodeInfo

/** Walks a visible window tree and returns its text, without clicking or changing anything. */
internal object UberCardTextReader {
    private const val MAX_NODES = 400
    private const val MAX_DEPTH = 30

    @Suppress("DEPRECATION")
    fun readLines(root: AccessibilityNodeInfo): List<String> {
        val lines = ArrayList<String>()
        var visited = 0
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_DEPTH || visited >= MAX_NODES) return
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
        return lines
    }
}

/**
 * Decides whether visible text looks like a trip offer and joins it for the existing parser.
 * It adds no fields of its own: fare, distances and duration are still extracted, and checked,
 * by the shared TripOfferParser.
 */
internal object UberCardTextParser {
    private const val MAX_LINES = 60
    private const val MAX_TEXT = 4000
    private val offerTokens = setOf("egp", "جنيه", "ج.م", "km", "كم", "min", "minutes", "دقيقة", "دقائق")

    fun cardTextOrNull(lines: List<String>): String? {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_LINES)
        if (clean.isEmpty()) return null
        val hasOfferSignal = clean.any { line ->
            line.split(Regex("[\\s,،]+")).any { token -> token.trim('.', ':', '(', ')').lowercase() in offerTokens }
        }
        if (!hasOfferSignal) return null
        return clean.joinToString("\n").take(MAX_TEXT)
    }
}
