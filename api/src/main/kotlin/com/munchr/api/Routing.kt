package com.munchr.api

import com.munchr.db.uuidFromString
import com.munchr.ingest.IngestService
import com.munchr.plan.PlanService
import com.munchr.repo.ChunkRepository
import com.munchr.repo.CookbookRepository
import com.munchr.repo.MealPlanRepository
import com.munchr.repo.SessionRepository
import com.munchr.ai.EmbeddingProvider
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun Application.configureRouting(
    sessions: SessionRepository,
    cookbooks: CookbookRepository,
    chunks: ChunkRepository,
    mealPlans: MealPlanRepository,
    ingestService: IngestService,
    planService: PlanService,
    embeddingProvider: EmbeddingProvider,
) {
    install(StatusPages) {
        exception<IllegalArgumentException> { call, cause ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse(cause.message ?: "bad request"))
        }
        exception<IllegalStateException> { call, cause ->
            call.respond(HttpStatusCode.UnprocessableEntity, ErrorResponse(cause.message ?: "state"))
        }
    }

    routing {
        get("/health") {
            call.respond(HealthResponse())
        }

        post("/sessions") {
            val id = sessions.create()
            call.respond(CreateSessionResponse(id.toString()))
        }

        post("/sessions/{id}/answers") {
            val sessionId = uuidFromString(call.parameters["id"] ?: throw IllegalArgumentException("missing id"))
            if (!sessions.exists(sessionId)) {
                call.respond(HttpStatusCode.NotFound, ErrorResponse("session not found"))
                return@post
            }
            val body = call.receive<AnswersRequest>()
            val jo = JsonObject(body.answers.mapValues { JsonPrimitive(it.value) })
            val prefsForEmbed = body.answers.entries.joinToString("\n") { "${it.key}: ${it.value}" }
            val vec = embeddingProvider.embed(listOf(prefsForEmbed)).first()
            sessions.upsertAnswers(sessionId, jo, vec)
            call.respond(HttpStatusCode.NoContent)
        }

        post("/sessions/{id}/plans") {
            val sessionId = uuidFromString(call.parameters["id"] ?: throw IllegalArgumentException("missing id"))
            if (!sessions.exists(sessionId)) {
                call.respond(HttpStatusCode.NotFound, ErrorResponse("session not found"))
                return@post
            }
            val planJson = planService.generate(sessionId)
            call.respondText(planJson, ContentType.Application.Json, HttpStatusCode.OK)
        }

        get("/sessions/{id}/plans/latest") {
            val sessionId = uuidFromString(call.parameters["id"] ?: throw IllegalArgumentException("missing id"))
            if (!sessions.exists(sessionId)) {
                call.respond(HttpStatusCode.NotFound, ErrorResponse("session not found"))
                return@get
            }
            val latest = mealPlans.latestForSession(sessionId)
            if (latest == null) {
                call.respond(HttpStatusCode.NotFound, ErrorResponse("no plan yet"))
                return@get
            }
            call.respondText(latest, ContentType.Application.Json, HttpStatusCode.OK)
        }

        post("/cookbooks") {
            val body = call.receive<CreateCookbookRequest>()
            val id = cookbooks.insert(body.title, body.gcsUri)
            call.respond(CreateCookbookResponse(id.toString()))
        }

        post("/cookbooks/{id}/ingest") {
            val cookbookId = uuidFromString(call.parameters["id"] ?: throw IllegalArgumentException("missing id"))
            if (cookbooks.get(cookbookId) == null) {
                call.respond(HttpStatusCode.NotFound, ErrorResponse("cookbook not found"))
                return@post
            }
            ingestService.ingestCookbook(cookbookId)
            call.respond(IngestDoneResponse("ready"))
        }

        if (
            System.getenv("USE_FAKE_AI").equals("true", ignoreCase = true) &&
            System.getenv("ENABLE_DEV_BOOTSTRAP").equals("true", ignoreCase = true)
        ) {
            post("/dev/bootstrap-demo") {
                val cid = cookbooks.insert(
                    "Demo cookbook",
                    "gs://munchr-dev/unused.pdf",
                )
                chunks.deletePagesAndChunks(cid)
                val samples = listOf(
                    "Recipe: Weeknight red sauce pasta. Saute garlic in olive oil, add crushed tomatoes, " +
                        "simmer 20 minutes, toss with rigatoni and parmesan.",
                    "Recipe: Sheet-pan lemon chicken with broccoli. Toss thighs with lemon and olive oil, " +
                        "roast at 425F until skin is crisp and broccoli chars at the edges.",
                    "Recipe: Miso soup with tofu. Warm dashi gently, whisk in miso off the heat, add cubed tofu " +
                        "and scallions.",
                )
                val vectors = embeddingProvider.embed(samples)
                samples.zip(vectors).forEachIndexed { idx, (t, v) ->
                    chunks.insertChunk(cid, t, v, idx + 1, idx + 1)
                }
                chunks.insertPage(cid, 1, samples.joinToString("\n\n"))
                cookbooks.setStatus(cid, "ready")
                call.respond(DemoBootstrapResponse(cid.toString()))
            }
        }
    }
}
