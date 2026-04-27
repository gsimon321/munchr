package com.munchr.config

/**
 * AI_BACKEND selects the AI stack:
 *   "fake"   — deterministic stubs, no external calls (default when USE_FAKE_AI=true)
 *   "ollama" — local Ollama instance (nomic-embed-text + any chat model)
 *   "vertex" — Google Cloud Vertex AI (requires GCP credentials)
 */
data class AppConfig(
    val jdbcUrl: String,
    val gcsBucket: String?,
    val gcpProjectId: String?,
    val gcpLocation: String,
    val documentAiProcessorName: String?,
    val aiBackend: String,
    val vertexEmbeddingModel: String,
    val vertexGeminiModel: String,
    val ollamaBaseUrl: String,
    val ollamaEmbedModel: String,
    val ollamaChatModel: String,
) {
    // Convenience shortcut used in several places that only care fake vs real.
    val useFakeAi: Boolean get() = aiBackend == "fake"

    companion object {
        fun fromEnv(): AppConfig {
            val jdbcUrl = System.getenv("JDBC_URL")
                ?: "jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr"
            // AI_BACKEND takes precedence; fall back to USE_FAKE_AI for backward compat.
            val aiBackend = System.getenv("AI_BACKEND")
                ?: if (System.getenv("USE_FAKE_AI")?.equals("true", ignoreCase = true) == true) "fake" else "vertex"
            return AppConfig(
                jdbcUrl = jdbcUrl,
                gcsBucket = System.getenv("GCS_BUCKET"),
                gcpProjectId = System.getenv("GCP_PROJECT_ID"),
                gcpLocation = System.getenv("GCP_LOCATION") ?: "us-central1",
                documentAiProcessorName = System.getenv("DOCUMENT_AI_PROCESSOR_NAME"),
                aiBackend = aiBackend,
                vertexEmbeddingModel = System.getenv("VERTEX_EMBEDDING_MODEL")
                    ?: "publishers/google/models/text-embedding-004",
                vertexGeminiModel = System.getenv("VERTEX_GEMINI_MODEL")
                    ?: "publishers/google/models/gemini-1.5-flash-002",
                ollamaBaseUrl = System.getenv("OLLAMA_BASE_URL") ?: "http://127.0.0.1:11434",
                ollamaEmbedModel = System.getenv("OLLAMA_EMBED_MODEL") ?: "nomic-embed-text",
                ollamaChatModel = System.getenv("OLLAMA_CHAT_MODEL") ?: "qwen3.5",
            )
        }
    }
}
