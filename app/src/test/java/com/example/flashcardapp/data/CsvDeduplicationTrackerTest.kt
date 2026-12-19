package com.example.flashcardapp.data

import com.example.flashcardapp.data.entities.CardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CsvDeduplicationTrackerTest {

    private fun makeCard(
        id: Long,
        front: String,
        back: String = "Answer",
        repeatCount: Int = 1
    ) = CardEntity(
        id = id,
        noteId = id,
        deckId = 100L,
        subDeckId = null,
        front = front,
        back = back,
        tags = "[]",
        deckHierarchy = "TestDeck",
        lastSyncTimestamp = 1000L,
        repeatCount = repeatCount
    )

    @Test
    fun `intra-CSV duplicates are eliminated and repeatCount incremented on kept card`() {
        val tracker = CsvDeduplicationTracker(
            existingCards = emptyList(),
            duplicateStrategy = "UPDATE",
            timestamp = 2000L
        )

        val c1 = makeCard(1L, "What is the capital of India?")
        val c2 = makeCard(2L, "  what  is the capital of   India? ")
        val c3 = makeCard(3L, "WHAT IS THE CAPITAL OF INDIA?")
        val c4 = makeCard(4L, "Who wrote Ramayana?")

        assertNotNull(tracker.processCandidate(c1))
        assertNull(tracker.processCandidate(c2))
        assertNull(tracker.processCandidate(c3))
        assertNotNull(tracker.processCandidate(c4))

        val (inserts, updates) = tracker.flushBatch()
        assertEquals(2, inserts.size)
        assertEquals(0, updates.size)
        assertEquals(2, tracker.duplicatesEliminated)

        val kept = inserts.first { it.id == 1L }
        assertEquals(3, kept.repeatCount)
    }

    @Test
    fun `cross-batch duplicate after flush queues update for already-flushed card`() {
        val tracker = CsvDeduplicationTracker(
            existingCards = emptyList(),
            duplicateStrategy = "SKIP",
            timestamp = 2000L
        )

        val c1 = makeCard(10L, "Article 21 deals with?")
        assertNotNull(tracker.processCandidate(c1))

        val (batch1Inserts, batch1Updates) = tracker.flushBatch()
        assertEquals(1, batch1Inserts.size)
        assertEquals(0, batch1Updates.size)

        val c1Repeat = makeCard(11L, "article 21 deals with?")
        assertNull(tracker.processCandidate(c1Repeat))

        val (batch2Inserts, batch2Updates) = tracker.flushBatch()
        assertEquals(0, batch2Inserts.size)
        assertEquals(1, batch2Updates.size)
        assertEquals(10L, batch2Updates[0].id)
        assertEquals(2, batch2Updates[0].repeatCount)
        assertEquals(1, tracker.duplicatesEliminated)
    }

    @Test
    fun `existing deck card with SKIP eliminates duplicate and increments repeatCount`() {
        val existing = makeCard(50L, "Speed of light?", back = "3x10^8 m/s", repeatCount = 2)
        val tracker = CsvDeduplicationTracker(
            existingCards = listOf(existing),
            duplicateStrategy = "SKIP",
            timestamp = 3000L
        )

        val incoming = makeCard(51L, "  speed of light? ", back = "New Back")
        assertNull(tracker.processCandidate(incoming))

        val (inserts, updates) = tracker.flushBatch()
        assertEquals(0, inserts.size)
        assertEquals(1, updates.size)
        assertEquals(50L, updates[0].id)
        assertEquals("3x10^8 m/s", updates[0].back)
        assertEquals(3, updates[0].repeatCount)
        assertEquals(1, tracker.duplicatesEliminated)
    }

    @Test
    fun `existing deck card with UPDATE updates content and increments repeatCount`() {
        val existing = makeCard(60L, "Largest planet?", back = "Old", repeatCount = 1)
        val tracker = CsvDeduplicationTracker(
            existingCards = listOf(existing),
            duplicateStrategy = "UPDATE",
            timestamp = 4000L
        )

        val incoming = makeCard(61L, "largest planet?", back = "Jupiter", repeatCount = 1)
        val result = tracker.processCandidate(incoming)
        assertNotNull(result)
        assertEquals(60L, result?.id)
        assertEquals("Jupiter", result?.back)
        assertEquals(2, result?.repeatCount)

        // Second repeat in the same CSV should bump it to 3
        val incoming2 = makeCard(62L, "LARGEST PLANET?", back = "Jupiter 2")
        assertNull(tracker.processCandidate(incoming2))

        val (inserts, updates) = tracker.flushBatch()
        assertEquals(0, inserts.size)
        assertEquals(1, updates.size)
        assertEquals(3, updates[0].repeatCount)
        assertEquals(2, tracker.duplicatesEliminated)
    }
}
