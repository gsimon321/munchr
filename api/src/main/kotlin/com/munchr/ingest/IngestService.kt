package com.munchr.ingest

import com.munchr.ai.EmbeddingProvider
import com.munchr.ocr.IngestMode
import com.munchr.ocr.OcrService
import com.munchr.repo.ChunkRepository
import com.munchr.repo.CookbookRepository
import com.munchr.storage.GcsDownloader
import java.util.UUID

class IngestService(
    private val cookbooks: CookbookRepository,
    private val chunks: ChunkRepository,
    private val downloader: GcsDownloader,
    private val ocr: OcrService,
    private val embedding: EmbeddingProvider,
) {
    /** GCS-sourced ingest — downloads from the URI stored on the cookbook row. */
    suspend fun ingestCookbook(cookbookId: UUID) {
        val row = cookbooks.get(cookbookId) ?: throw IllegalArgumentException("Cookbook not found: $cookbookId")
        val gcsUri = row.gcsUri ?: throw IllegalArgumentException(
            "Cookbook $cookbookId has no GCS URI. Use the upload endpoint for local files.",
        )
        val bytes = downloader.downloadBytes(gcsUri)
        ingestBytes(cookbookId, bytes, IngestMode.AUTO)
    }

    /** Byte-sourced ingest — used for local file uploads; caller supplies the raw PDF bytes. */
    suspend fun ingestBytes(cookbookId: UUID, pdfBytes: ByteArray, mode: IngestMode) {
        cookbooks.get(cookbookId) ?: throw IllegalArgumentException("Cookbook not found: $cookbookId")
        cookbooks.setStatus(cookbookId, "processing")
        try {
            val text = ocr.extractText(pdfBytes, mode)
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
