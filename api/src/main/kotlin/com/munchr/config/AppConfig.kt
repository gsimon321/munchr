package com.munchr.config

data class AppConfig(
    val jdbcUrl: String,
    val gcsBucket: String?,
    val gcpProjectId: String?,
    val gcpLocation: String,
    val documentAiProcessorName: String?,
    val useFakeAi: Boolean,
    val vertexEmbeddingModel: String,
    val vertexGeminiModel: String,
) {
    companion object {
        fun fromEnv(): AppConfig {
            val jdbcUrl = System.getenv("JDBC_URL")
                ?: "jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr"
            val useFakeAi = System.getenv("USE_FAKE_AI")?.equals("true", ignoreCase = true) == true
            return AppConfig(
                jdbcUrl = jdbcUrl,
                gcsBucket = System.getenv("GCS_BUCKET"),
                gcpProjectId = System.getenv("GCP_PROJECT_ID"),
                gcpLocation = System.getenv("GCP_LOCATION") ?: "us-central1",
                documentAiProcessorName = System.getenv("DOCUMENT_AI_PROCESSOR_NAME"),
                useFakeAi = useFakeAi,
                vertexEmbeddingModel = System.getenv("VERTEX_EMBEDDING_MODEL")
                    ?: "publishers/google/models/text-embedding-004",
                vertexGeminiModel = System.getenv("VERTEX_GEMINI_MODEL")
                    ?: "publishers/google/models/gemini-1.5-flash-002",
            )
        }
    }
}
