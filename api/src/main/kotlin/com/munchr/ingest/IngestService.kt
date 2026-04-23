package com.munchr.ingest

import com.munchr.ai.EmbeddingProvider
import com.munchr.config.AppConfig
import com.munchr.ocr.OcrService
import com.munchr.repo.CookbookRepository
import com.munchr.repo.ChunkRepository
import com.munchr.storage.GcsDownloader
import java.util.UUID

class IngestService(
    private val cookbooks: CookbookRepository,
    private val chunks: ChunkRepository,
    private val downloader: GcsDownloader,
    private val ocr: OcrService,
    private val embedding: EmbeddingProvider,
) {
    suspend fun ingestCookbook(cookbookId: UUID) {
        val row = cookbooks.get(cookbookId) ?: throw IllegalArgumentException("Cookbook not found: $cookbookId")
        cookbooks.setStatus(cookbookId, "processing")
        try {
            val bytes = downloader.downloadBytes(row.gcsUri)
            val text = ocr.extractTextFromPdf(bytes)
            chunks.deletePagesAndChunks(cookbookId)
            chunks.insertPage(cookbookId, 1, text)
            val pieces = Chunker.chunk(text)
            pieces.chunked(32).forEach { batch ->
                val vectors = embedding.embed(batch.map { it.text })
                batch.zip(vectors).forEach { (piece, vec) ->
                    chunks.insertChunk(
                        cookbookId = cookbookId,
                        text = piece.text,
                        embedding = vec,
                        pageStart = piece.pageStart,
                        pageEnd = piece.pageEnd,
                    )
                }
            }
            cookbooks.setStatus(cookbookId, "ready")
        } catch (e: Exception) {
            cookbooks.setStatus(cookbookId, "failed")
            throw e
        }
    }
}
