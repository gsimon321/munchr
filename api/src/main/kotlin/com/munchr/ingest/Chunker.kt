package com.munchr.ingest

object Chunker {
    private const val ChunkSize = 1500
    private const val Overlap = 200

    fun chunk(fullText: String): List<TextChunk> {
        if (fullText.isBlank()) return emptyList()
        return chunkText(fullText).map { TextChunk(it, null, null) }
    }

    private fun chunkText(fullText: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < fullText.length) {
            val end = minOf(i + ChunkSize, fullText.length)
            out.add(fullText.substring(i, end))
            if (end >= fullText.length) break
            i = (end - Overlap).coerceAtLeast(i + 1)
        }
        return out
    }
}

data class TextChunk(
    val text: String,
    val pageStart: Int?,
    val pageEnd: Int?,
)
