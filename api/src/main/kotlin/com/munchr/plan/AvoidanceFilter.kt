package com.munchr.plan

import com.munchr.repo.ChunkRepository
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Semantic retrieval can still rank “similar” recipes that violate explicit avoid rules.
 * This layer removes chunks whose text matches avoid terms (plus known synonyms).
 */
internal object AvoidanceFilter {

    private val SHELLFISH_WORDS = setOf(
        "shrimp", "prawns", "prawn", "crab", "lobster", "clam", "clams", "oyster", "oysters",
        "mussel", "mussels", "scallop", "scallops", "squid", "calamari", "octopus", "crawfish",
        "crayfish", "langoustine", "shellfish", "abalone", "whelk", "conch", "sea urchin",
    )

    fun applicableAvoidTerms(answers: JsonObject): Set<String> {
        val raw = when (val el = answers["dislikes"]) {
            is JsonPrimitive -> el.contentOrNull?.trim().orEmpty()
            else -> ""
        }
        if (raw.isBlank()) return emptySet()
        val segments = raw.split(',', ';', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val terms = mutableSetOf<String>()
        for (seg in segments) {
            val cleaned = seg.removePrefix("no ").removePrefix("avoid ").trim()
            terms.add(cleaned)
            terms.addAll(cleaned.split(Regex("\\s+")).filter { it.length >= 3 })
            when {
                cleaned.contains("shellfish") || cleaned == "shellfish" -> terms.addAll(SHELLFISH_WORDS)
            }
        }
        return terms.filter { it.length >= 2 }.toSet()
    }

    fun chunkViolatesAvoidRules(chunkText: String, avoidTerms: Set<String>): Boolean {
        if (avoidTerms.isEmpty()) return false
        for (term in avoidTerms) {
            if (term.contains(' ')) {
                if (chunkText.contains(term, ignoreCase = true)) return true
            } else {
                val re = Regex("\\b${Regex.escape(term)}\\b", RegexOption.IGNORE_CASE)
                if (re.containsMatchIn(chunkText)) return true
            }
        }
        return false
    }

    fun filterChunks(chunks: List<ChunkRepository.SimilarChunk>, answers: JsonObject): List<ChunkRepository.SimilarChunk> {
        val avoid = applicableAvoidTerms(answers)
        if (avoid.isEmpty()) return chunks
        return chunks.filter { !chunkViolatesAvoidRules(it.chunkText, avoid) }
    }
}
