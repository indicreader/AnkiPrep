package com.example.flashcardapp.data.core

/**
 * Extracts PYQ repeat-frequency counts from question explanations, metadata, or tags.
 * Supports patterns such as "(repeated 8 times)", "Repeated: 3 times", "[PYQ: 5x]", etc.
 */
object RepeatCountParser {

    private val REPEATED_REGEX = Regex(
        """\(?\s*repeated\s*:?\s*(\d+)\s*times?\s*\)?""",
        RegexOption.IGNORE_CASE
    )

    private val PYQ_X_REGEX = Regex(
        """\[?\s*pyq\s*:?\s*(\d+)x?\s*\]?""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Parses repeat count from raw text, clamped to 1..100 (defaulting to 1 if absent).
     */
    fun extractRepeatCount(text: String?): Int {
        if (text.isNullOrBlank()) return 1

        var maxFound = 1
        REPEATED_REGEX.findAll(text).forEach { match ->
            val parsed = match.groupValues.getOrNull(1)?.toIntOrNull()
            if (parsed != null && parsed > maxFound) {
                maxFound = parsed
            }
        }
        PYQ_X_REGEX.findAll(text).forEach { match ->
            val parsed = match.groupValues.getOrNull(1)?.toIntOrNull()
            if (parsed != null && parsed > maxFound) {
                maxFound = parsed
            }
        }
        return maxFound.coerceIn(1, 100)
    }

    /**
     * Extracts the highest repeat count found across card back/explanation, tags, and front.
     */
    fun extractFromCardFields(front: String?, back: String?, tags: String? = null): Int {
        val fromBack = extractRepeatCount(back)
        val fromTags = extractRepeatCount(tags)
        val fromFront = extractRepeatCount(front)
        return maxOf(fromBack, fromTags, fromFront).coerceIn(1, 100)
    }
}
