package com.munchr.plan

import com.munchr.repo.ChunkRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val jsonParser = Json { ignoreUnknownKeys = true }
private val jsonOutput = Json { prettyPrint = false }

/** Matches planner output titles back to retrieved chunks so page numbers are grounded in DB metadata. */
internal object PlanJsonEnrichment {

    fun enrichWeeklyPlanJson(planJson: String, hits: List<ChunkRepository.SimilarChunk>): String {
        val root = try {
            jsonParser.parseToJsonElement(planJson).jsonObject
        } catch (_: Exception) {
            return planJson
        }
        val daysEl = root["days"] ?: return planJson
        val daysArr = try {
            daysEl.jsonArray
        } catch (_: Exception) {
            return planJson
        }
        val enrichedDays = JsonArray(
            daysArr.map { dayEl ->
                enrichDay(dayEl, hits)
            },
        )
        val outRoot = buildJsonObject {
            root.forEach { (k, v) ->
                if (k == "days") put(k, enrichedDays) else put(k, v)
            }
        }
        return jsonOutput.encodeToString(JsonObject.serializer(), outRoot)
    }

    private fun enrichDay(dayEl: JsonElement, hits: List<ChunkRepository.SimilarChunk>): JsonElement {
        val dayObj = try {
            dayEl.jsonObject
        } catch (_: Exception) {
            return dayEl
        }
        val title = dayObj["recipeTitle"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty()) return dayEl
        val match = hits.firstOrNull { titleMatchesChunk(title, it.chunkText) }
            ?: return dayEl
        return buildJsonObject {
            dayObj.forEach { (k, v) ->
                when (k) {
                    "pageStart" -> {
                        when {
                            match.pageStart != null -> put(k, JsonPrimitive(match.pageStart))
                            else -> put(k, preserveJsonNumberOrNull(v))
                        }
                    }
                    "cookbookTitle" -> {
                        when {
                            match.cookbookTitle != null -> put(k, JsonPrimitive(match.cookbookTitle))
                            else -> put(k, v)
                        }
                    }
                    else -> put(k, v)
                }
            }
        }
    }

    private fun preserveJsonNumberOrNull(el: JsonElement): JsonElement {
        val prim = el.jsonPrimitiveOrNull() ?: return JsonNull
        prim.intOrNull?.let { return JsonPrimitive(it) }
        prim.contentOrNull?.toIntOrNull()?.let { return JsonPrimitive(it) }
        return JsonNull
    }

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? =
        try {
            jsonPrimitive
        } catch (_: Exception) {
            null
        }
}

internal fun titleMatchesChunk(recipeTitle: String, chunkText: String): Boolean {
    fun normalize(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
    val n = normalize(recipeTitle)
    if (n.isEmpty()) return false
    val chunkFlat = normalize(chunkText.replace("\n", " "))
    if (chunkFlat.contains(n)) return true
    val withoutRecipe = n.removePrefix("recipe:").trim()
    return withoutRecipe.isNotEmpty() && chunkFlat.contains(withoutRecipe)
}
