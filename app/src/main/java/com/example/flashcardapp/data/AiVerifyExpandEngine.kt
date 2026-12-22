package com.example.flashcardapp.data

import com.example.flashcardapp.data.core.StructuredParser
import com.example.flashcardapp.data.entities.CardEntity
import com.example.flashcardapp.data.entities.CardOverrideEntity
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class AiVerificationItem(
    val cardId: Long,
    val verificationStatus: String,
    val isMarkedAnswerCorrect: Boolean,
    val suggestedCorrectAnswer: String,
    val sourceCitation: String,
    val confidenceReason: String,
    val expandedExplanation: String
)

data class FlaggedCorrection(
    val card: CardEntity,
    val currentAnswer: String,
    val suggestedAnswer: String,
    val sourceCitation: String,
    val reason: String,
    val expandedExplanation: String
)

data class VerifyExpandSummary(
    val totalProcessed: Int,
    val explanationsExpanded: Int,
    val flaggedCorrections: List<FlaggedCorrection>,
    val unverifiedCount: Int
)

/**
 * Batched AI engine that verifies MCQ answer keys and expands explanations
 * strictly grounded in NCERT textbooks (Classes 6-12) and official Government of India sources.
 */
object AiVerifyExpandEngine {
    private const val BATCH_SIZE = 10
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val STRICT_SYSTEM_PROMPT = """
        You are an academic fact-checker for Indian competitive exams (SSC, UPSC, Banking, Railways, NEET).
        STRICT GROUNDING RULE:
        - Verify answers and write explanations STRICTLY using NCERT textbooks (Classes 6 to 12) and official Government of India sources (ncert.nic.in, india.gov.in, Constitution of India, PIB, RBI, Census of India, ISRO, Ministry portals).
        - NEVER rely on unverified coaching blogs, rumors, or speculation.
        - Always provide a `sourceCitation` naming the NCERT class/subject or official Govt authority.
        - If a question cannot be verified from NCERT or official Govt sources, set `verificationStatus` to "UNVERIFIED" and set `isMarkedAnswerCorrect` to true.
        - Return ONLY a valid JSON array matching this exact schema (no markdown, no extra prose):
          [{"cardId":123,"verificationStatus":"VERIFIED|INCORRECT_ANSWER|UNVERIFIED","isMarkedAnswerCorrect":true,"suggestedCorrectAnswer":"","sourceCitation":"NCERT Class ...","confidenceReason":"","expandedExplanation":"..."}]
    """.trimIndent()

    suspend fun verifyAndExpand(
        repo: AnkiDataRepository,
        cards: List<CardEntity>,
        provider: String,
        apiKey: String,
        modelName: String,
        onlyShortExplanations: Boolean = false,
        onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): VerifyExpandSummary = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "API key is required. Configure it in Settings -> Extensions." }
        if (cards.isEmpty()) {
            return@withContext VerifyExpandSummary(0, 0, emptyList(), 0)
        }

        val targetCards = if (onlyShortExplanations) {
            cards.filter { card ->
                val parsed = StructuredParser.parse(card.back)
                parsed.explanation.trim().length < 40
            }
        } else {
            cards
        }

        if (targetCards.isEmpty()) {
            return@withContext VerifyExpandSummary(0, 0, emptyList(), 0)
        }

        var processed = 0
        var expandedCount = 0
        var unverifiedCount = 0
        val flagged = mutableListOf<FlaggedCorrection>()
        val cardsById = targetCards.associateBy { it.id }

        for (batch in targetCards.chunked(BATCH_SIZE)) {
            if (!coroutineContext.isActive) break

            val promptPayload = buildBatchUserPrompt(batch)
            val rawResponse = when (provider.uppercase()) {
                "OPENROUTER" -> callOpenRouter(apiKey, modelName, promptPayload)
                else -> callGemini(apiKey, modelName, promptPayload)
            }

            val items = parseBatchResponse(rawResponse)
            for (item in items) {
                val card = cardsById[item.cardId] ?: continue
                val parsed = StructuredParser.parse(card.back)
                val currentAns = parsed.answer.ifBlank { card.back.substringBefore("|").trim() }

                if (item.verificationStatus.equals("UNVERIFIED", ignoreCase = true)) {
                    unverifiedCount++
                }

                val formattedExplanation = formatExplanationWithCitation(
                    explanation = item.expandedExplanation,
                    citation = item.sourceCitation
                )

                // Auto-apply expanded explanation if meaningful and longer than existing
                if (formattedExplanation.isNotBlank() &&
                    formattedExplanation.length > parsed.explanation.trim().length
                ) {
                    val newBack = buildUpdatedBack(
                        existingBack = card.back,
                        newAnswer = null,
                        newExplanation = formattedExplanation
                    )
                    repo.upsertOverride(
                        CardOverrideEntity(
                            cardId = card.id,
                            frontOverride = card.front,
                            backOverride = newBack,
                            tagsOverride = card.tags,
                            timestamp = System.currentTimeMillis(),
                            frontImageOverride = card.frontImage,
                            backImageOverride = card.backImage,
                            explanationImageOverride = card.explanationImage,
                            optionImagesOverrideJson = card.optionImagesJson
                        )
                    )
                    expandedCount++
                }

                if (!item.isMarkedAnswerCorrect &&
                    item.suggestedCorrectAnswer.isNotBlank() &&
                    !item.suggestedCorrectAnswer.equals(currentAns, ignoreCase = true)
                ) {
                    flagged.add(
                        FlaggedCorrection(
                            card = card,
                            currentAnswer = currentAns,
                            suggestedAnswer = item.suggestedCorrectAnswer.trim(),
                            sourceCitation = item.sourceCitation.ifBlank { "NCERT / Official Govt Source" },
                            reason = item.confidenceReason,
                            expandedExplanation = formattedExplanation
                        )
                    )
                }
            }

            processed += batch.size
            onProgress(processed, targetCards.size)
        }

        VerifyExpandSummary(
            totalProcessed = processed,
            explanationsExpanded = expandedCount,
            flaggedCorrections = flagged,
            unverifiedCount = unverifiedCount
        )
    }

    suspend fun applyAnswerCorrections(
        repo: AnkiDataRepository,
        corrections: List<FlaggedCorrection>
    ): Int = withContext(Dispatchers.IO) {
        var applied = 0
        for (c in corrections) {
            val latestCard = repo.getCardById(c.card.id) ?: c.card
            val updatedBack = buildUpdatedBack(
                existingBack = latestCard.back,
                newAnswer = c.suggestedAnswer,
                newExplanation = c.expandedExplanation.takeIf { it.isNotBlank() }
            )
            repo.upsertOverride(
                CardOverrideEntity(
                    cardId = latestCard.id,
                    frontOverride = latestCard.front,
                    backOverride = updatedBack,
                    tagsOverride = latestCard.tags,
                    timestamp = System.currentTimeMillis(),
                    frontImageOverride = latestCard.frontImage,
                    backImageOverride = latestCard.backImage,
                    explanationImageOverride = latestCard.explanationImage,
                    optionImagesOverrideJson = latestCard.optionImagesJson
                )
            )
            applied++
        }
        applied
    }

    internal fun buildBatchUserPrompt(batch: List<CardEntity>): String {
        val payload = batch.map { card ->
            val parsed = StructuredParser.parse(card.back)
            mapOf(
                "cardId" to card.id,
                "question" to card.front,
                "markedCorrectAnswer" to parsed.answer,
                "distractors" to parsed.options,
                "currentExplanation" to parsed.explanation
            )
        }
        return "Verify and expand these MCQs using ONLY NCERT (Classes 6-12) and official Government of India sources:\n" +
            gson.toJson(payload)
    }

    internal fun formatExplanationWithCitation(explanation: String, citation: String): String {
        val cleanExpl = explanation.trim()
        if (cleanExpl.isBlank()) return ""
        val cleanCit = citation.trim()
        return if (cleanCit.isNotBlank() && !cleanExpl.contains(cleanCit, ignoreCase = true)) {
            "$cleanExpl [Source: $cleanCit]"
        } else {
            cleanExpl
        }
    }

    internal fun buildUpdatedBack(
        existingBack: String,
        newAnswer: String?,
        newExplanation: String?
    ): String {
        val parsed = StructuredParser.parse(existingBack)
        val finalAnswer = newAnswer?.trim()?.takeIf { it.isNotEmpty() } ?: parsed.answer.ifBlank {
            existingBack.substringBefore("{explain}").substringBefore("|").trim()
        }
        val oldAnswer = parsed.answer.trim()
        val updatedOptions = parsed.options.map { opt ->
            if (newAnswer != null && opt.equals(newAnswer.trim(), ignoreCase = true) && oldAnswer.isNotEmpty()) {
                oldAnswer
            } else {
                opt
            }
        }
        val optionsSegment = if (updatedOptions.isNotEmpty()) {
            "$finalAnswer | ${updatedOptions.joinToString(" | ")}"
        } else {
            finalAnswer
        }
        val finalExplanation = newExplanation?.trim()?.takeIf { it.isNotEmpty() } ?: parsed.explanation.trim()
        return if (finalExplanation.isNotEmpty()) {
            "$optionsSegment {explain} $finalExplanation"
        } else {
            optionsSegment
        }
    }

    internal fun parseBatchResponse(rawText: String): List<AiVerificationItem> {
        val cleaned = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val startIdx = cleaned.indexOf('[')
        val endIdx = cleaned.lastIndexOf(']')
        if (startIdx < 0 || endIdx <= startIdx) return emptyList()

        val jsonArrayStr = cleaned.substring(startIdx, endIdx + 1)
        val element = JsonParser.parseString(jsonArrayStr)
        if (!element.isJsonArray) return emptyList()

        return element.asJsonArray.mapNotNull { itemEl ->
            if (!itemEl.isJsonObject) return@mapNotNull null
            val obj = itemEl.asJsonObject
            val cardId = obj.get("cardId")?.asLong ?: return@mapNotNull null
            AiVerificationItem(
                cardId = cardId,
                verificationStatus = obj.get("verificationStatus")?.asString ?: "VERIFIED",
                isMarkedAnswerCorrect = obj.get("isMarkedAnswerCorrect")?.asBoolean ?: true,
                suggestedCorrectAnswer = obj.get("suggestedCorrectAnswer")?.asString ?: "",
                sourceCitation = obj.get("sourceCitation")?.asString ?: "",
                confidenceReason = obj.get("confidenceReason")?.asString ?: "",
                expandedExplanation = obj.get("expandedExplanation")?.asString ?: ""
            )
        }
    }

    private fun callGemini(apiKey: String, modelName: String, userPrompt: String): String {
        val model = modelName.ifBlank { "gemini-2.5-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val bodyMap = mapOf(
            "systemInstruction" to mapOf("parts" to listOf(mapOf("text" to STRICT_SYSTEM_PROMPT))),
            "contents" to listOf(mapOf("parts" to listOf(mapOf("text" to userPrompt)))),
            "tools" to listOf(mapOf("google_search" to emptyMap<String, Any>())),
            "generationConfig" to mapOf("temperature" to 0.1)
        )
        val request = Request.Builder()
            .url(url)
            .post(gson.toJson(bodyMap).toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini API error (${resp.code}): ${respBody.take(240)}")
            }
            val root = JsonParser.parseString(respBody).asJsonObject
            val candidates = root.getAsJsonArray("candidates") ?: return ""
            val parts = candidates.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("content")
                ?.getAsJsonArray("parts") ?: return ""
            return parts.joinToString("\n") { it.asJsonObject.get("text")?.asString.orEmpty() }
        }
    }

    private fun callOpenRouter(apiKey: String, modelName: String, userPrompt: String): String {
        val model = modelName.ifBlank { "google/gemini-2.5-flash" }
        val url = "https://openrouter.ai/api/v1/chat/completions"
        val bodyMap = mapOf(
            "model" to model,
            "temperature" to 0.1,
            "messages" to listOf(
                mapOf("role" to "system", "content" to STRICT_SYSTEM_PROMPT),
                mapOf("role" to "user", "content" to userPrompt)
            )
        )
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(gson.toJson(bodyMap).toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("OpenRouter API error (${resp.code}): ${respBody.take(240)}")
            }
            val root = JsonParser.parseString(respBody).asJsonObject
            return root.getAsJsonArray("choices")
                ?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")
                ?.get("content")?.asString.orEmpty()
        }
    }
}
