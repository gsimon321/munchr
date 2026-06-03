package com.munchr.ai

interface EmbeddingProvider {
    suspend fun embed(texts: List<String>): List<FloatArray>
}
