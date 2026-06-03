package com.munchr.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class HealthResponse(val ok: Boolean = true)

@Serializable
data class CreateSessionResponse(val id: String)

@Serializable
data class AnswersRequest(val answers: Map<String, String>)

@Serializable
data class CreateCookbookRequest(val title: String, val gcsUri: String? = null)

@Serializable
data class CreateCookbookResponse(val id: String)

@Serializable
data class ErrorResponse(val error: String)

@Serializable
data class IngestDoneResponse(val status: String, val mode: String? = null)

@Serializable
data class DemoBootstrapResponse(val cookbookId: String)
