package com.example.flashcardapp.data

import com.example.flashcardapp.data.entities.CardEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class CrossDeckDuplicateManagerTest {

    private fun makeCard(
        id: Long,
        deckId: Long,
        front: String,
        tags: String = "[]",
        repeatCount: Int = 1
    ) = CardEntity(
        id = id,
        noteId = id,
        deckId = deckId,
        subDeckId = null,
        front = front,
        back = "Answer",
        tags = tags,
        deckHierarchy = "Deck$deckId",
        lastSyncTimestamp = 1000L,
        repeatCount = repeatCount
    )

    @Test
    fun `groupDuplicates finds repeats across decks and suggests highest repeatCount card`() {
        val cards = listOf(
            makeCard(1L, 10L, "What is the SI unit of Force?", repeatCount = 1),
            makeCard(2L, 20L, "  what is the   SI unit of force? ", repeatCount = 4),
            makeCard(3L, 30L, "Unique question", repeatCount = 1)
        )
        val deckNames = mapOf(10L to "Physics", 20L to "SSC PYQ", 30L to "Misc")

        val groups = CrossDeckDuplicateManager.groupDuplicates(
            cards = cards,
            deckNamesById = deckNames,
            reviewedCardIds = setOf(1L),
            starredCardIds = emptySet()
        )

        assertEquals(1, groups.size)
        val group = groups[0]
        assertEquals(2, group.cards.size)
        assertEquals(2L, group.suggestedKeepCardId)
        assertEquals("SSC PYQ", group.cards[0].deckName)
    }

    @Test
    fun `mergeTagsJson combines unique tags and ignores empty arrays`() {
        val merged = CrossDeckDuplicateManager.mergeTagsJson(
            listOf(
                "[\"topic:Physics\", \"SSC\"]",
                "[]",
                "[\"SSC\", \"CGL 2025\"]"
            )
        )
        assertEquals("[\"topic:Physics\",\"SSC\",\"CGL 2025\"]", merged)
    }
}
