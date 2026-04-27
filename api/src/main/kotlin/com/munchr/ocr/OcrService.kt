package com.munchr.ocr

import com.google.cloud.documentai.v1.DocumentProcessorServiceClient
import com.google.cloud.documentai.v1.ProcessRequest
import com.google.cloud.documentai.v1.RawDocument
import com.google.protobuf.ByteString
import com.munchr.config.AppConfig
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper

/**
 * How to extract text from a cookbook PDF.
 *
 *  DIGITAL — PDFBox selectable-text extraction. Fast, free, works for any PDF that has
 *            an embedded text layer (the common case for digital cookbooks).
 *  OCR     — Google Document AI. Required for scanned/image-only pages.
 *  AUTO    — Try DIGITAL first; fall back to OCR if the PDF has no selectable text.
 *            Requires DOCUMENT_AI_PROCESSOR_NAME when the PDF turns out to be scanned.
 */
enum class IngestMode { DIGITAL, OCR, AUTO }

class OcrService(private val config: AppConfig) {

    /**
     * Legacy entry-point kept for the GCS ingest path (uses AUTO behaviour).
     */
    fun extractTextFromPdf(pdfBytes: ByteArray): String = extractText(pdfBytes, IngestMode.AUTO)

    fun extractText(pdfBytes: ByteArray, mode: IngestMode): String = when (mode) {
        IngestMode.DIGITAL -> {
            val text = extractDigitalPdfText(pdfBytes)
            check(text.isNotBlank()) {
                "No selectable text found in PDF. Use mode=ocr for scanned documents."
            }
            text
        }
        IngestMode.OCR -> {
            val processor = config.documentAiProcessorName
                ?: error("DOCUMENT_AI_PROCESSOR_NAME is required for mode=ocr")
            runDocumentAi(processor, pdfBytes)
        }
        IngestMode.AUTO -> {
            val digital = extractDigitalPdfText(pdfBytes)
            if (digital.isNotBlank()) {
                digital
            } else {
                val processor = config.documentAiProcessorName
                    ?: throw IllegalStateException(
                        "No selectable text found in PDF. For scanned cookbooks set " +
                            "DOCUMENT_AI_PROCESSOR_NAME to enable Document AI OCR, " +
                            "or use mode=ocr explicitly.",
                    )
                runDocumentAi(processor, pdfBytes)
            }
        }
    }

    private fun runDocumentAi(processorName: String, pdfBytes: ByteArray): String {
        DocumentProcessorServiceClient.create().use { client ->
            val raw = RawDocument.newBuilder()
                .setContent(ByteString.copyFrom(pdfBytes))
                .setMimeType("application/pdf")
                .build()
            val request = ProcessRequest.newBuilder()
                .setName(processorName)
                .setRawDocument(raw)
                .build()
            val response = client.processDocument(request)
            val text = response.document?.text?.trim().orEmpty()
            check(text.isNotBlank()) { "Document AI returned empty text for this PDF." }
            return text
        }
    }

    private fun extractDigitalPdfText(pdfBytes: ByteArray): String {
        Loader.loadPDF(pdfBytes).use { doc ->
            val stripper = PDFTextStripper()
            // Prefix each page with a marker so Chunker can assign real page numbers.
            return (0 until doc.numberOfPages).joinToString("") { pageIndex ->
                val pageNum = pageIndex + 1
                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val text = stripper.getText(doc).trim()
                "\n<<<PAGE:$pageNum>>>\n$text"
            }.trim()
        }
    }
}
