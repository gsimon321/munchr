package com.munchr.ai

import com.google.auth.oauth2.GoogleCredentials
import com.munchr.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@Serializable
private data class GenerateContentResponse(
    val candidates: List<Candidate>? = null,
) {
    @Serializable
    data class Candidate(val content: Content? = null)

    @Serializable
    data class Content(val parts: List<Part>? = null)

    @Serializable
    data class Part(val text: String? = null)
}

class VertexGeminiPlanner(
    private val config: AppConfig,
    private val http: HttpClient = HttpClient.newHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : GeminiPlanner {
    private val credentials = GoogleCredentials.getApplicationDefault()
        .createScoped("https://www.googleapis.com/auth/cloud-platform")

    override suspend fun generateWeeklyPlanJson(systemPrompt: String, userPrompt: String): String =
        withContext(Dispatchers.IO) {
            val project = config.gcpProjectId ?: error("GCP_PROJECT_ID is required when USE_FAKE_AI is false")
            val location = config.gcpLocation
            val model = config.vertexGeminiModel
            val url =
                "https://$location-aiplatform.googleapis.com/v1/projects/$project/locations/$location/" +
                    "$model:generateContent"
            synchronized(credentials) {
                credentials.refreshIfExpired()
            }
            val token = credentials.accessToken.tokenValue
            val combined = buildString {
                append(systemPrompt)
                append("\n\n")
                append(userPrompt)
            }
            val bodyObj = buildJsonObject {
                putJsonArray("contents") {
                    addJsonObject {
                        put("role", JsonPrimitive("user"))
                        putJsonArray("parts") {
                            addJsonObject {
                                put("text", JsonPrimitive(combined))
                            }
                        }
                    }
                }
                putJsonObject("generationConfig") {
                    put("responseMimeType", JsonPrimitive("application/json"))
                }
            }
            val bodyStr = Json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), bodyObj)
            val req = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(bodyStr))
                .build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
            if (resp.statusCode() !in 200..299) {
                error("Gemini generateContent failed: HTTP ${resp.statusCode()} — ${resp.body()}")
            }
            val parsed = json.decodeFromString(GenerateContentResponse.serializer(), resp.body())
            val text = parsed.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: error("No text in Gemini response: ${resp.body()}")
            text
        }
}
