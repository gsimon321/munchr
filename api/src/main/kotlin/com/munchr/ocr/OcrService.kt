package com.munchr.ocr

import com.google.cloud.documentai.v1.DocumentProcessorServiceClient
import com.google.cloud.documentai.v1.ProcessRequest
import com.google.cloud.documentai.v1.RawDocument
import com.google.protobuf.ByteString
import com.munchr.config.AppConfig
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper

class OcrService(private val config: AppConfig) {
    fun extractTextFromPdf(pdfBytes: ByteArray): String {
        val processor = config.documentAiProcessorName
        if (processor != null) {
            return runDocumentAi(processor, pdfBytes)
        }
        val digital = extractDigitalPdfText(pdfBytes)
        if (digital.isNotBlank()) {
            return digital
        }
        throw IllegalStateException(
            "No selectable text found in PDF. For scanned cookbooks set DOCUMENT_AI_PROCESSOR_NAME " +
                "(full processor resource name) to enable Document AI OCR.",
        )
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
            if (text.isBlank()) {
                throw IllegalStateException("Document AI returned empty text for this PDF.")
            }
            return text
        }
    }

    private fun extractDigitalPdfText(pdfBytes: ByteArray): String {
        Loader.loadPDF(pdfBytes).use { doc ->
            val stripper = PDFTextStripper()
            return (0 until doc.numberOfPages).joinToString("\n\n") { pageIndex ->
                stripper.startPage = pageIndex + 1
                stripper.endPage = pageIndex + 1
                stripper.getText(doc).trim()
            }.trim()
        }
    }
}
