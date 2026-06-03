package com.munchr.ai

import com.munchr.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@Serializable
private data class OllamaChatResponse(
    val message: Message? = null,
) {
    @Serializable
    data class Message(val content: String? = null)
}

class OllamaPlanner(
    private val config: AppConfig,
    private val http: HttpClient = HttpClient.newHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : GeminiPlanner {

    private val log = LoggerFactory.getLogger(OllamaPlanner::class.java)

    override suspend fun generateWeeklyPlanJson(systemPrompt: String, userPrompt: String): String =
        withContext(Dispatchers.IO) {
            val url = "${config.ollamaBaseUrl}/api/chat"
            val bodyObj = buildJsonObject {
                put("model", JsonPrimitive(config.ollamaChatModel))
                put("stream", JsonPrimitive(false))
                // Ask Ollama to constrain output to JSON.
                put("format", JsonPrimitive("json"))
                // Disable Qwen3 extended thinking — thinking tokens were consuming the entire
                // context window (8192 tokens) before any JSON could be written, causing
                // 100–228s latency and HTTP 500 failures.
                put("think", JsonPrimitive(false))
                // Bump context window above the 4096 default so the prompt + JSON output fit.
                put("options", buildJsonObject {
                    put("num_ctx", JsonPrimitive(8192))
                    put("temperature", JsonPrimitive(0.4))
                })
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", JsonPrimitive("system"))
                        put("content", JsonPrimitive(systemPrompt))
                    }
                    addJsonObject {
                        put("role", JsonPrimitive("user"))
                        put("content", JsonPrimitive(userPrompt))
                    }
                }
            }
            val bodyStr = Json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), bodyObj)
            log.info("[ollama-chat] POST {} model={} body_bytes={}", url, config.ollamaChatModel, bodyStr.length)
            val t0 = System.currentTimeMillis()
            val req = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(bodyStr))
                .build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
            log.info("[ollama-chat] response status={} elapsed={}ms body_bytes={}", resp.statusCode(), System.currentTimeMillis() - t0, resp.body().length)
            if (resp.statusCode() !in 200..299) {
                error("Ollama /api/chat failed: HTTP ${resp.statusCode()} — ${resp.body()}")
            }
            val parsed = json.decodeFromString(OllamaChatResponse.serializer(), resp.body())
            val raw = parsed.message?.content
                ?: error("No content in Ollama chat response: ${resp.body()}")
            // Some models (e.g. Qwen with thinking enabled) may prefix output with <think>…</think>.
            // Strip that block so PlanService always receives bare JSON.
            stripThinkingTags(raw)
        }

    private fun stripThinkingTags(text: String): String {
        val start = text.indexOf("<think>")
        val end = text.indexOf("</think>")
        return if (start != -1 && end != -1 && end > start) {
            text.removeRange(start, end + "</think>".length).trim()
        } else {
            text.trim()
        }
    }
}
