package com.example.flashcardapp.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.flashcardapp.data.entities.CardEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for card operations.
 *
 * Cards are the core cached data from AnkiDroid. All mutation is done through
 * [upsertCards] during sync — the rest is read-only queries.
 */
@Dao
interface CardDao {

    @Query("SELECT * FROM cards WHERE deckId = :deckId ORDER BY id ASC")
    fun getCardsForDeck(deckId: Long): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE deckId = :deckId ORDER BY repeat_count DESC, id ASC")
    suspend fun getCardsForDeckOnce(deckId: Long): List<CardEntity>

    @Query("SELECT * FROM cards WHERE deckHierarchy = :rootPath OR deckHierarchy LIKE :rootPathPrefix ORDER BY repeat_count DESC, id ASC")
    suspend fun getCardsForRootHierarchyOnce(rootPath: String, rootPathPrefix: String): List<CardEntity>

    @Query("SELECT * FROM cards ORDER BY RANDOM() LIMIT :limit")
    suspend fun getRandomCardsOnce(limit: Int): List<CardEntity>

    @Query("SELECT * FROM cards ORDER BY id ASC")
    fun observeAllCards(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards ORDER BY id ASC")
    suspend fun getAllCardsOnce(): List<CardEntity>

    @Query("SELECT * FROM cards WHERE id = :cardId")
    suspend fun getCardById(cardId: Long): CardEntity?

    @Query("SELECT * FROM cards WHERE deckId = :deckId LIMIT :limit")
    suspend fun getSampleCards(deckId: Long, limit: Int = 5): List<CardEntity>

    @Query("SELECT * FROM cards LIMIT :limit")
    suspend fun getSampleCardsGlobal(limit: Int = 5): List<CardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCards(cards: List<CardEntity>)

    @Update
    suspend fun updateCards(cards: List<CardEntity>)

    @Update
    suspend fun updateCard(card: CardEntity)

    @Query("UPDATE cards SET deckId = :newDeckId, deckHierarchy = :newHierarchy WHERE deckId = :oldDeckId")
    suspend fun updateCardsDeckAndHierarchy(oldDeckId: Long, newDeckId: Long, newHierarchy: String)

    @Query("UPDATE cards SET deckHierarchy = :newHierarchy WHERE deckId = :deckId")
    suspend fun updateCardsHierarchyForDeck(deckId: Long, newHierarchy: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCardsIgnore(cards: List<CardEntity>): List<Long>

    @Query("DELETE FROM cards WHERE id = :cardId")
    suspend fun deleteCard(cardId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCard(card: CardEntity): Long

    @Query("DELETE FROM cards WHERE deckId = :deckId")
    suspend fun deleteCardsForDeck(deckId: Long)

    @Query("DELETE FROM cards")
    suspend fun deleteAllCards()

    @Query("SELECT * FROM cards ORDER BY id ASC LIMIT :limit OFFSET :offset")
    suspend fun getCardsBatch(limit: Int, offset: Int): List<CardEntity>

    @Query("UPDATE cards SET repeat_count = :repeatCount WHERE id = :cardId")
    suspend fun updateRepeatCount(cardId: Long, repeatCount: Int)

    @Query("SELECT COUNT(*) FROM cards")
    suspend fun getCardCount(): Int

    @Query("SELECT COUNT(*) FROM cards WHERE deckId = :deckId")
    suspend fun getCardCountForDeck(deckId: Long): Int

    @Query("SELECT COUNT(*) FROM cards WHERE (frontImage = :imagePath OR backImage = :imagePath OR explanationImage = :imagePath OR optionImagesJson LIKE '%' || :imagePath || '%') AND id != :excludeCardId")
    suspend fun countImageReferences(imagePath: String, excludeCardId: Long): Int

    @Query("SELECT * FROM cards WHERE front LIKE '%' || :query || '%' OR back LIKE '%' || :query || '%' ORDER BY repeat_count DESC, id ASC LIMIT 50")
    suspend fun searchCards(query: String): List<CardEntity>

    @Query("""
        SELECT c.* FROM cards c
        WHERE EXISTS (
            SELECT 1 FROM card_attempts a
            WHERE a.cardId = c.id
              AND a.id = (
                  SELECT a2.id FROM card_attempts a2
                  WHERE a2.cardId = c.id
                  ORDER BY a2.timestamp DESC, a2.id DESC
                  LIMIT 1
              )
              AND a.isCorrect = 0
        )
        ORDER BY c.repeat_count DESC, c.id ASC
    """)
    suspend fun getMistakeCardsOnce(): List<CardEntity>
}
