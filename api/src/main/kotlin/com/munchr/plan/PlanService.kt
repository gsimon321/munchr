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
import java.util.UUID

class PlanService(
    private val config: AppConfig,
    private val sessions: SessionRepository,
    private val chunks: ChunkRepository,
    private val mealPlans: MealPlanRepository,
    private val embeddings: EmbeddingProvider,
    private val gemini: GeminiPlanner,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun generate(sessionId: UUID): String {
        val row = sessions.getAnswers(sessionId)
            ?: throw IllegalArgumentException("Submit answers before generating a meal plan.")
        val prefsText = json.encodeToString(JsonObject.serializer(), row.answers)
        val prefVec = embeddings.embed(listOf(prefsText)).first()
        sessions.upsertAnswers(sessionId, row.answers, prefVec)
        val hits = chunks.searchSimilar(prefVec, 48)
        if (hits.isEmpty()) {
            throw IllegalStateException("No cookbook chunks indexed yet. Ingest at least one cookbook.")
        }
        val ctx = hits.joinToString("\n---\n") { h ->
            "[${h.cookbookTitle ?: "unknown"} p.${h.pageStart ?: "?"}] ${h.chunkText}"
        }
        val system = """
            You are a home cooking planner. Build ONE coherent weekly dinner plan (7 days: Monday through Sunday).
            Prefer recipes that appear in the retrieved excerpts. Respect dietary notes in the user preferences.
            Output MUST be valid JSON only (no markdown fences) with this exact shape:
            {"days":[
              {"day":"Monday","recipeTitle":"string","cookbookTitle":"string or null","pageStart":0,"notes":"string"},
              {"day":"Tuesday", ...},
              ... exactly 7 entries for Monday..Sunday ...
            ]}
        """.trimIndent()
        val user = "User preferences:\n$prefsText\n\nRetrieved excerpts:\n$ctx"
        val raw = gemini.generateWeeklyPlanJson(system, user)
        json.parseToJsonElement(raw)
        val modelVersion = if (config.useFakeAi) "fake" else config.vertexGeminiModel
        mealPlans.insert(sessionId, raw, modelVersion)
        return raw
    }
}
