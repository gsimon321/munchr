package com.munchr.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt
import kotlin.random.Random

class FakeEmbeddingProvider(private val dimensions: Int = 768) : EmbeddingProvider {
    override suspend fun embed(texts: List<String>): List<FloatArray> = withContext(Dispatchers.Default) {
        texts.map { text ->
            val rnd = Random(text.hashCode().toLong())
            val raw = FloatArray(dimensions) { rnd.nextFloat() * 2f - 1f }
            val norm = sqrt(raw.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
            FloatArray(dimensions) { i -> raw[i] / norm }
        }
    }
}
