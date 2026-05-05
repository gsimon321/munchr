package com.munchr.plan

import com.munchr.ai.EmbeddingProvider
import com.munchr.ai.GeminiPlanner
import com.munchr.config.AppConfig
import com.munchr.repo.ChunkRepository
import com.munchr.repo.MealPlanRepository
import com.munchr.repo.SessionRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory
import java.util.UUID
import kotlin.math.min

class PlanService(
    private val config: AppConfig,
    private val sessions: SessionRepository,
    private val chunks: ChunkRepository,
    private val mealPlans: MealPlanRepository,
    private val embeddings: EmbeddingProvider,
    private val gemini: GeminiPlanner,
) {
    private val log = LoggerFactory.getLogger(PlanService::class.java)
    private val json = Json { ignoreUnknownKeys = true }

    // For Ollama we retrieve more chunks so the model has enough real recipes to fill
    // 7 days without hallucinating; each chunk is capped so the total prompt stays
    // comfortably under the 8192-token context window configured in OllamaPlanner.
    private val chunkLimit = if (config.aiBackend == "ollama") 12 else 48
    private val chunkCharCap = if (config.aiBackend == "ollama") 400 else Int.MAX_VALUE

    /** Fetch extra candidates so we can drop chunks that violate explicit avoid rules and still fill the prompt. */
    private val retrievalPoolCap = 128

    suspend fun generate(sessionId: UUID): String {
        log.info("[plan] starting generation for session={}", sessionId)

        log.info("[plan] embedding preferences…")
        val t0 = System.currentTimeMillis()
        val row = sessions.getAnswers(sessionId)
            ?: throw IllegalArgumentException("Submit answers before generating a meal plan.")
        val prefsText = json.encodeToString(JsonObject.serializer(), row.answers)
        // Reuse the embedding stored when the user submitted their answers; only compute
        // a fresh one if none was persisted (e.g. legacy rows without an embedding).
        val prefVec: FloatArray = if (row.embedding != null) {
            log.info("[plan] reusing cached preference embedding (skipping Ollama embed call)")
            row.embedding
        } else {
            val vec = embeddings.embed(listOf(prefsText)).first()
            sessions.upsertAnswers(sessionId, row.answers, vec)
            vec
        }
        log.info("[plan] preference embedding done in {}ms", System.currentTimeMillis() - t0)

        val avoidTerms = AvoidanceFilter.applicableAvoidTerms(row.answers)
        if (avoidTerms.isNotEmpty()) {
            log.info("[plan] explicit avoid terms (expanded): {}", avoidTerms.joinToString(", "))
        }

        val poolLimit = min(chunkLimit * 8, retrievalPoolCap)
        log.info("[plan] searching similar chunks (pool_limit={}, after_avoid_use={}, chunk_cap_chars={})…", poolLimit, chunkLimit, chunkCharCap)
        val t1 = System.currentTimeMillis()
        val candidates = chunks.searchSimilar(prefVec, poolLimit)
        if (candidates.isEmpty()) {
            throw IllegalStateException("No cookbook chunks indexed yet. Ingest at least one cookbook.")
        }
        val afterAvoid = AvoidanceFilter.filterChunks(candidates, row.answers)
        val hits = afterAvoid.take(chunkLimit)
        if (hits.isEmpty()) {
            throw IllegalStateException(
                "Every retrieved recipe matched something on your avoid list. " +
                    "Try shortening or adjusting Avoid, or add more cookbook content.",
            )
        }
        if (afterAvoid.size < chunkLimit) {
            log.warn(
                "[plan] only {} chunks after avoidance filter (wanted {}); vector search returned {} in {}ms",
                afterAvoid.size,
                chunkLimit,
                candidates.size,
                System.currentTimeMillis() - t1,
            )
        } else {
            log.info("[plan] vector search returned {} candidates, {} after avoidance, using {} in {}ms", candidates.size, afterAvoid.size, hits.size, System.currentTimeMillis() - t1)
        }

        val ctx = hits.joinToString("\n---\n") { h ->
            val text = if (h.chunkText.length > chunkCharCap) h.chunkText.take(chunkCharCap) + "…" else h.chunkText
            "[${h.cookbookTitle ?: "unknown"} p.${h.pageStart ?: "?"}] $text"
        }
        val system = """
            You are a home cooking planner. Build ONE coherent weekly dinner plan (7 days: Monday through Sunday).

            STRICT RULES — you MUST follow every one of them:
            1. ONLY suggest recipes that are explicitly named or described in the retrieved excerpts. Do NOT invent, guess, or use any recipe not present in those excerpts.
            2. DIETARY RESTRICTIONS ARE ABSOLUTE. If the user lists an ingredient to avoid (e.g. shellfish, nuts, gluten), exclude every recipe that contains that ingredient — even in small quantities. This rule overrides everything else.
            3. For recipeTitle use the EXACT name as it appears in the excerpt. Do not rename or paraphrase.
            4. For pageStart copy the page number shown in the excerpt header (e.g. "p.42" → 42). If the excerpt shows "p.?" output null. (The server will fix page numbers from metadata when possible.)
            5. For cookbookTitle copy the name shown in the excerpt header exactly.
            6. If there are not enough compliant recipes in the excerpts to fill all 7 days, do not repeat recipes instead you can try to find some that are neutral but still don't overwrite DIETARY RESTRICTIONS

            Output MUST be valid JSON only — no markdown fences, no extra text — with this exact shape:
            {"days":[
              {"day":"Monday","recipeTitle":"string","cookbookTitle":"string or null","pageStart":42,"notes":"string"},
              {"day":"Tuesday","recipeTitle":"string","cookbookTitle":"string or null","pageStart":null,"notes":"string"},
              ... exactly 7 entries, Monday through Sunday ...
            ]}
        """.trimIndent()
        val user = "User preferences:\n$prefsText\n\nRetrieved excerpts:\n$ctx"
        val promptChars = system.length + user.length
        log.info("[plan] calling LLM (model={}, prompt_chars={})…", config.ollamaChatModel.ifEmpty { config.vertexGeminiModel }, promptChars)

        val t2 = System.currentTimeMillis()
        val raw = gemini.generateWeeklyPlanJson(system, user)
        log.info("[plan] LLM responded in {}ms, response_chars={}", System.currentTimeMillis() - t2, raw.length)

        val enriched = PlanJsonEnrichment.enrichWeeklyPlanJson(raw, hits)
        json.parseToJsonElement(enriched)
        val modelVersion = when (config.aiBackend) {
            "fake" -> "fake"
            "ollama" -> config.ollamaChatModel
            else -> config.vertexGeminiModel
        }
        mealPlans.insert(sessionId, enriched, modelVersion)
        log.info("[plan] generation complete, total={}ms", System.currentTimeMillis() - t0)
        return enriched
    }
}
