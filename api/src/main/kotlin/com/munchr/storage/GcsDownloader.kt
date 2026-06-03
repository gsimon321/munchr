package com.munchr.storage

import com.google.cloud.storage.BlobId
import com.google.cloud.storage.StorageOptions

class GcsDownloader {
    private val storage = StorageOptions.getDefaultInstance().service

    fun downloadBytes(gsUri: String): ByteArray {
        val (bucket, objectName) = parseGsUri(gsUri)
        val blobId = BlobId.of(bucket, objectName)
        return storage.readAllBytes(blobId)
    }

    companion object {
        fun parseGsUri(uri: String): Pair<String, String> {
            require(uri.startsWith("gs://")) { "Expected gs:// URI, got: $uri" }
            val rest = uri.removePrefix("gs://")
            val idx = rest.indexOf('/')
            require(idx > 0) { "Invalid GCS URI: $uri" }
            return rest.substring(0, idx) to rest.substring(idx + 1)
        }
    }
}
