package com.munchr.ai

import com.google.auth.oauth2.GoogleCredentials
import com.munchr.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@Serializable
private data class PredictRequest(
    val instances: List<Instance>,
    val parameters: Parameters = Parameters(),
) {
    @Serializable
    data class Instance(val content: String)

    @Serializable
    data class Parameters(val autoTruncate: Boolean = true)
}

@Serializable
private data class PredictResponse(val predictions: List<Prediction>? = null) {
    @Serializable
    data class Prediction(val embeddings: Embeddings? = null) {
        @Serializable
        data class Embeddings(val values: List<Float>? = null)
    }
}

class VertexEmbeddingProvider(
    private val config: AppConfig,
    private val http: HttpClient = HttpClient.newHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : EmbeddingProvider {
    private val credentials = GoogleCredentials.getApplicationDefault()
        .createScoped("https://www.googleapis.com/auth/cloud-platform")

    override suspend fun embed(texts: List<String>): List<FloatArray> = withContext(Dispatchers.IO) {
        val project = config.gcpProjectId ?: error("GCP_PROJECT_ID is required when USE_FAKE_AI is false")
        val location = config.gcpLocation
        val model = config.vertexEmbeddingModel
        val url =
            "https://$location-aiplatform.googleapis.com/v1/projects/$project/locations/$location/" +
                "$model:predict"
        synchronized(credentials) {
            credentials.refreshIfExpired()
        }
        val token = credentials.accessToken.tokenValue
        val body = json.encodeToString(
            PredictRequest.serializer(),
            PredictRequest(texts.map { PredictRequest.Instance(it) }),
        )
        val req = HttpRequest.newBuilder(URI.create(url))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() !in 200..299) {
            error("Vertex embedding failed: HTTP ${resp.statusCode()} — ${resp.body()}")
        }
        val parsed = json.decodeFromString(PredictResponse.serializer(), resp.body())
        val preds = parsed.predictions ?: error("No predictions in embedding response")
        preds.map { p ->
            val values = p.embeddings?.values ?: error("Missing embedding values")
            values.toFloatArray()
        }
    }
}
