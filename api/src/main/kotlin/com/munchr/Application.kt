package com.munchr

import com.munchr.ai.EmbeddingProvider
import com.munchr.ai.FakeEmbeddingProvider
import com.munchr.ai.FakeGeminiPlanner
import com.munchr.ai.GeminiPlanner
import com.munchr.ai.OllamaEmbeddingProvider
import com.munchr.ai.OllamaPlanner
import com.munchr.ai.VertexEmbeddingProvider
import com.munchr.ai.VertexGeminiPlanner
import com.munchr.api.configureRouting
import com.munchr.config.AppConfig
import com.munchr.db.Database
import com.munchr.ingest.IngestService
import com.munchr.ocr.OcrService
import com.munchr.plan.PlanService
import com.munchr.repo.ChunkRepository
import com.munchr.repo.CookbookRepository
import com.munchr.repo.MealPlanRepository
import com.munchr.repo.SessionRepository
import com.munchr.storage.GcsDownloader
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import kotlinx.serialization.json.Json

fun main() {
    val config = AppConfig.fromEnv()
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val database = Database.create(config)

    val cookbooks = CookbookRepository(database)
    val sessions = SessionRepository(database)
    val chunks = ChunkRepository(database)
    val mealPlans = MealPlanRepository(database)

    val embedding: EmbeddingProvider = when (config.aiBackend) {
        "ollama" -> OllamaEmbeddingProvider(config)
        "vertex" -> VertexEmbeddingProvider(config)
        else -> FakeEmbeddingProvider()
    }
    val gemini: GeminiPlanner = when (config.aiBackend) {
        "ollama" -> OllamaPlanner(config)
        "vertex" -> VertexGeminiPlanner(config)
        else -> FakeGeminiPlanner()
    }

    val downloader = GcsDownloader()
    val ocr = OcrService(config)
    val ingestService = IngestService(cookbooks, chunks, downloader, ocr, embedding)
    val planService = PlanService(config, sessions, chunks, mealPlans, embedding, gemini)

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                },
            )
        }
        install(CORS) {
            anyHost()
            allowHeader(HttpHeaders.ContentType)
            allowMethod(HttpMethod.Options)
            allowMethod(HttpMethod.Get)
            allowMethod(HttpMethod.Post)
        }
        configureRouting(sessions, cookbooks, chunks, mealPlans, ingestService, planService, embedding)
    }.start(wait = true)
}
