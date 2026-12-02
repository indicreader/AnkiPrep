package com.example.flashcardapp.mcq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McqShuffleTest {

    @Test
    fun withShuffledOptions_preservesValidityCorrectAnswerAndTranslationAlignment() {
        val mcq = Mcq(
            question = "Capital of France?",
            options = listOf("Paris", "London", "Berlin", "Madrid"),
            correctIndex = 0,
            sourceCardId = 1L,
            distractorSourceIds = listOf(2L, 3L, 4L),
            deckHierarchy = "Geography",
            explanation = "Paris is the capital.",
            translationOptions = listOf("पेरिस", "लंदन", "बर्लिन", "मैड्रिड")
        )

        val seenIndices = mutableSetOf<Int>()
        val expectedTranslationByOption = mapOf(
            "Paris" to "पेरिस",
            "London" to "लंदन",
            "Berlin" to "बर्लिन",
            "Madrid" to "मैड्रिड"
        )

        repeat(100) {
            val shuffled = mcq.withShuffledOptions()
            assertTrue(shuffled.isValid())
            assertEquals("Paris", shuffled.correctAnswer)
            assertEquals("पेरिस", shuffled.translationOptions!![shuffled.correctIndex])
            shuffled.options.forEachIndexed { idx, opt ->
                assertEquals(expectedTranslationByOption[opt], shuffled.translationOptions!![idx])
            }
            seenIndices.add(shuffled.correctIndex)
        }

        assertTrue("Expected randomized distribution across indices, got $seenIndices", seenIndices.size > 1)
    }
}
