package com.munchr.ingest

object Chunker {
    private const val ChunkSize = 1500
    private const val Overlap = 200

    // Marker injected by OcrService between pages so the chunker can assign page numbers.
    internal val PAGE_MARKER = Regex("""<<<PAGE:(\d+)>>>""")

    fun chunk(fullText: String): List<TextChunk> {
        if (fullText.isBlank()) return emptyList()
        return if (PAGE_MARKER.containsMatchIn(fullText)) {
            chunkWithPageMarkers(fullText)
        } else {
            chunkRaw(fullText).map { TextChunk(it, null, null) }
        }
    }

    private fun chunkWithPageMarkers(fullText: String): List<TextChunk> {
        val chunks = mutableListOf<TextChunk>()
        val matches = PAGE_MARKER.findAll(fullText).toList()
        for ((idx, match) in matches.withIndex()) {
            val pageNum = match.groupValues[1].toInt()
            val textStart = match.range.last + 1
            val textEnd = if (idx + 1 < matches.size) matches[idx + 1].range.first else fullText.length
            val pageText = fullText.substring(textStart, textEnd).trim()
            if (pageText.isBlank()) continue
            chunkRaw(pageText).forEach { seg ->
                chunks.add(TextChunk(seg, pageNum, pageNum))
            }
        }
        return chunks
    }

    private fun chunkRaw(text: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val end = minOf(i + ChunkSize, text.length)
            out.add(text.substring(i, end))
            if (end >= text.length) break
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
