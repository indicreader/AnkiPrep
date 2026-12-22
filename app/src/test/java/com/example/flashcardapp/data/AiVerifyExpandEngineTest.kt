package com.example.flashcardapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AiVerifyExpandEngineTest {

    @Test
    fun `parseBatchResponse handles markdown code fences and extracts citations`() {
        val raw = """
            ```json
            [
              {
                "cardId": 42,
                "verificationStatus": "INCORRECT_ANSWER",
                "isMarkedAnswerCorrect": false,
                "suggestedCorrectAnswer": "Article 32",
                "sourceCitation": "NCERT Class 11 Indian Constitution at Work",
                "confidenceReason": "Article 32 is Right to Constitutional Remedies.",
                "expandedExplanation": "Dr. Ambedkar called Article 32 the heart and soul of the Constitution."
              }
            ]
            ```
        """.trimIndent()

        val items = AiVerifyExpandEngine.parseBatchResponse(raw)
        assertEquals(1, items.size)
        assertEquals(42L, items[0].cardId)
        assertFalse(items[0].isMarkedAnswerCorrect)
        assertEquals("Article 32", items[0].suggestedCorrectAnswer)
        assertEquals("NCERT Class 11 Indian Constitution at Work", items[0].sourceCitation)
    }

    @Test
    fun `buildUpdatedBack swaps corrected answer and preserves options and explanation`() {
        val existing = "Article 21 | Article 32 | Article 19 | Article 14 {explain} Short note"
        val updated = AiVerifyExpandEngine.buildUpdatedBack(
            existingBack = existing,
            newAnswer = "Article 32",
            newExplanation = "Article 32 guarantees Constitutional Remedies. [Source: Constitution of India, Art. 32]"
        )

        assertEquals(
            "Article 32 | Article 21 | Article 19 | Article 14 {explain} Article 32 guarantees Constitutional Remedies. [Source: Constitution of India, Art. 32]",
            updated
        )
    }
}
