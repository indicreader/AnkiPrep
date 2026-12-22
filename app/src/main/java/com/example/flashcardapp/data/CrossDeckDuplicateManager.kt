package com.example.flashcardapp.data

import androidx.room.withTransaction
import com.example.flashcardapp.data.entities.CardEntity
import com.example.flashcardapp.data.entities.CardUserMetadataEntity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DuplicateCardInfo(
    val card: CardEntity,
    val deckName: String,
    val hasReviewState: Boolean,
    val isStarred: Boolean
)

data class DuplicateGroup(
    val normalizedKey: String,
    val questionPreview: String,
    val cards: List<DuplicateCardInfo>,
    val suggestedKeepCardId: Long
)

/**
 * Scans, groups, merges, and deletes duplicate questions across all decks in Room.
 */
object CrossDeckDuplicateManager {
    private const val BATCH_SIZE = 200
    private val gson = Gson()
    private val listStringType = object : TypeToken<List<String>>() {}.type

    suspend fun scanDuplicates(appDb: AppDatabase): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        val allCards = loadAllCardsPaginated(appDb)
        if (allCards.isEmpty()) return@withContext emptyList()

        val deckNamesById = appDb.deckDao().getAllDecksOnce().associate { it.id to it.fullPath }
        val reviewedCardIds = appDb.cardStateDao().getAllCardStates()
            .filter { it.state > 0 || it.reviewCount > 0 }
            .map { it.cardId }
            .toSet()
        val starredCardIds = appDb.cardUserMetadataDao().getAllMetadataOnce()
            .filter { it.isStarred }
            .map { it.cardId }
            .toSet()

        groupDuplicates(
            cards = allCards,
            deckNamesById = deckNamesById,
            reviewedCardIds = reviewedCardIds,
            starredCardIds = starredCardIds
        )
    }

    internal fun groupDuplicates(
        cards: List<CardEntity>,
        deckNamesById: Map<Long, String>,
        reviewedCardIds: Set<Long> = emptySet(),
        starredCardIds: Set<Long> = emptySet()
    ): List<DuplicateGroup> {
        val grouped = cards.groupBy { CsvDeduplicationTracker.normalizeQuestionKey(it.front) }
        return grouped.entries
            .filter { (key, list) -> key.isNotEmpty() && list.size > 1 }
            .map { (key, list) ->
                val infos = list.map { card ->
                    DuplicateCardInfo(
                        card = card,
                        deckName = deckNamesById[card.deckId] ?: card.deckHierarchy.ifBlank { "Deck #${card.deckId}" },
                        hasReviewState = card.id in reviewedCardIds,
                        isStarred = card.id in starredCardIds
                    )
                }.sortedWith(
                    compareByDescending<DuplicateCardInfo> { it.card.repeatCount }
                        .thenByDescending { it.hasReviewState }
                        .thenByDescending { it.isStarred }
                        .thenBy { it.card.id }
                )

                DuplicateGroup(
                    normalizedKey = key,
                    questionPreview = infos.first().card.front,
                    cards = infos,
                    suggestedKeepCardId = infos.first().card.id
                )
            }
            .sortedByDescending { it.cards.size }
    }

    suspend fun mergeDuplicateGroup(
        appDb: AppDatabase,
        keepCardId: Long,
        deleteCardIds: List<Long>,
        mergeMetadata: Boolean = true
    ): Int = withContext(Dispatchers.IO) {
        val idsToDelete = deleteCardIds.filter { it != keepCardId }.distinct()
        if (idsToDelete.isEmpty()) return@withContext 0

        var deletedCount = 0
        appDb.withTransaction {
            val affectedDeckIds = mutableSetOf<Long>()
            deletedCount = mergeGroupInTransaction(
                appDb = appDb,
                keepCardId = keepCardId,
                idsToDelete = idsToDelete,
                mergeMetadata = mergeMetadata,
                affectedDeckIds = affectedDeckIds
            )
            if (affectedDeckIds.isNotEmpty()) {
                recalculateDeckCounts(appDb, affectedDeckIds)
            }
        }
        deletedCount
    }

    private suspend fun mergeGroupInTransaction(
        appDb: AppDatabase,
        keepCardId: Long,
        idsToDelete: List<Long>,
        mergeMetadata: Boolean,
        affectedDeckIds: MutableSet<Long>
    ): Int {
        val cardDao = appDb.cardDao()
        val keptCard = cardDao.getCardById(keepCardId) ?: return 0
        val deleteCards = idsToDelete.mapNotNull { cardDao.getCardById(it) }
        if (deleteCards.isEmpty()) return 0

        affectedDeckIds.add(keptCard.deckId)
        deleteCards.forEach { affectedDeckIds.add(it.deckId) }

        if (mergeMetadata) {
            val combinedRepeat = (keptCard.repeatCount + deleteCards.sumOf { it.repeatCount.coerceAtLeast(1) })
                .coerceAtLeast(1)
            val mergedTags = mergeTagsJson(
                listOf(keptCard.tags) + deleteCards.map { it.tags }
            )
            cardDao.updateCard(
                keptCard.copy(
                    repeatCount = combinedRepeat,
                    tags = mergedTags,
                    lastSyncTimestamp = System.currentTimeMillis()
                )
            )

            val metaDao = appDb.cardUserMetadataDao()
            val keptMeta = metaDao.getMetadataForCard(keepCardId)
            val allMeta = listOfNotNull(keptMeta) + deleteCards.mapNotNull { metaDao.getMetadataForCard(it.id) }
            if (allMeta.isNotEmpty()) {
                val mergedStarred = allMeta.any { it.isStarred }
                val mergedRating = allMeta.maxOf { it.rating }
                metaDao.upsertMetadata(
                    (keptMeta ?: CardUserMetadataEntity(cardId = keepCardId)).copy(
                        isStarred = mergedStarred,
                        rating = mergedRating
                    )
                )
            }

            val stateDao = appDb.cardStateDao()
            val keptState = stateDao.getCardState(keepCardId)
            if (keptState == null || (keptState.state == 0 && keptState.reviewCount == 0)) {
                val bestState = deleteCards.mapNotNull { stateDao.getCardState(it.id) }
                    .maxByOrNull { it.reviewCount }
                if (bestState != null && (bestState.state > 0 || bestState.reviewCount > 0)) {
                    stateDao.upsertState(bestState.copy(cardId = keepCardId))
                }
            }
        }

        var deletedCount = 0
        deleteCards.forEach { dup ->
            cardDao.deleteCard(dup.id)
            deletedCount++
        }
        return deletedCount
    }

    suspend fun deleteDuplicateCards(
        appDb: AppDatabase,
        cardIds: List<Long>
    ): Int = withContext(Dispatchers.IO) {
        val uniqueIds = cardIds.distinct()
        if (uniqueIds.isEmpty()) return@withContext 0

        var deletedCount = 0
        appDb.withTransaction {
            val cardDao = appDb.cardDao()
            val affectedDeckIds = mutableSetOf<Long>()
            for (id in uniqueIds) {
                val card = cardDao.getCardById(id) ?: continue
                affectedDeckIds.add(card.deckId)
                cardDao.deleteCard(id)
                deletedCount++
            }
            if (affectedDeckIds.isNotEmpty()) {
                recalculateDeckCounts(appDb, affectedDeckIds)
            }
        }
        deletedCount
    }

    suspend fun mergeAllDuplicateGroups(
        appDb: AppDatabase,
        groups: List<DuplicateGroup>,
        onProgress: (suspend (processed: Int, total: Int) -> Unit)? = null
    ): Int = withContext(Dispatchers.IO) {
        if (groups.isEmpty()) return@withContext 0
        var totalRemoved = 0
        var processed = 0
        val affectedDeckIds = mutableSetOf<Long>()
        val chunkSize = 50

        for (chunk in groups.chunked(chunkSize)) {
            appDb.withTransaction {
                for (group in chunk) {
                    val keepId = group.suggestedKeepCardId
                    val deleteIds = group.cards.map { it.card.id }.filter { it != keepId }.distinct()
                    if (deleteIds.isNotEmpty()) {
                        totalRemoved += mergeGroupInTransaction(
                            appDb = appDb,
                            keepCardId = keepId,
                            idsToDelete = deleteIds,
                            mergeMetadata = true,
                            affectedDeckIds = affectedDeckIds
                        )
                    }
                    processed++
                }
            }
            onProgress?.invoke(processed, groups.size)
        }

        if (affectedDeckIds.isNotEmpty()) {
            appDb.withTransaction {
                recalculateDeckCounts(appDb, affectedDeckIds)
            }
        }
        totalRemoved
    }

    internal fun mergeTagsJson(tagJsons: List<String>): String {
        val merged = linkedSetOf<String>()
        for (raw in tagJsons) {
            if (raw.isBlank() || raw == "[]") continue
            try {
                val parsed: List<String> = gson.fromJson(raw, listStringType) ?: emptyList()
                parsed.map { it.trim() }.filter { it.isNotEmpty() }.forEach { merged.add(it) }
            } catch (_: Exception) {
                // Ignore malformed JSON tag arrays from legacy rows
            }
        }
        return gson.toJson(merged.toList())
    }

    internal suspend fun loadAllCardsPaginated(appDb: AppDatabase): List<CardEntity> {
        val result = mutableListOf<CardEntity>()
        var offset = 0
        val cardDao = appDb.cardDao()
        while (true) {
            val batch = cardDao.getCardsBatch(limit = BATCH_SIZE, offset = offset)
            if (batch.isEmpty()) break
            result.addAll(batch)
            if (batch.size < BATCH_SIZE) break
            offset += BATCH_SIZE
        }
        return result
    }

    private suspend fun recalculateDeckCounts(appDb: AppDatabase, deckIds: Set<Long>) {
        val deckDao = appDb.deckDao()
        val cardDao = appDb.cardDao()
        for (deckId in deckIds) {
            val deck = deckDao.getDeckById(deckId) ?: continue
            val actualCount = cardDao.getCardCountForDeck(deckId)
            deckDao.updateDeck(deck.copy(cardCount = actualCount))
        }
    }
}
