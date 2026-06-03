package com.munchr.ai

import com.munchr.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

// Ollama /api/embed request — `input` accepts a single string or an array of strings.
@Serializable
private data class OllamaEmbedRequest(
    val model: String,
    val input: List<String>,
)

@Serializable
private data class OllamaEmbedResponse(
    val embeddings: List<List<Float>>,
)

class OllamaEmbeddingProvider(
    private val config: AppConfig,
    private val http: HttpClient = HttpClient.newHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : EmbeddingProvider {

    private val log = LoggerFactory.getLogger(OllamaEmbeddingProvider::class.java)

    override suspend fun embed(texts: List<String>): List<FloatArray> = withContext(Dispatchers.IO) {
        val url = "${config.ollamaBaseUrl}/api/embed"
        log.info("[ollama-embed] embedding {} text(s) via model={}", texts.size, config.ollamaEmbedModel)
        val t0 = System.currentTimeMillis()
        val body = json.encodeToString(
            OllamaEmbedRequest.serializer(),
            OllamaEmbedRequest(model = config.ollamaEmbedModel, input = texts),
        )
        val req = HttpRequest.newBuilder(URI.create(url))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        log.info("[ollama-embed] done status={} elapsed={}ms", resp.statusCode(), System.currentTimeMillis() - t0)
        if (resp.statusCode() !in 200..299) {
            error("Ollama /api/embed failed: HTTP ${resp.statusCode()} — ${resp.body()}")
        }
        val parsed = json.decodeFromString(OllamaEmbedResponse.serializer(), resp.body())
        require(parsed.embeddings.size == texts.size) {
            "Ollama returned ${parsed.embeddings.size} embeddings for ${texts.size} inputs"
        }
        parsed.embeddings.map { it.toFloatArray() }
    }
}
