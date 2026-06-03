package com.munchr.repo

import com.munchr.db.Database
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.postgresql.util.PGobject
import java.util.UUID

private val json = Json { ignoreUnknownKeys = true }

class CookbookRepository(private val db: Database) {
    fun insert(title: String, gcsUri: String? = null): UUID =
        db.withConnection { c ->
            c.prepareStatement(
                """
                INSERT INTO cookbooks (title, gcs_uri, ingest_status)
                VALUES (?, ?, 'pending')
                RETURNING id
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, title)
                if (gcsUri != null) ps.setString(2, gcsUri) else ps.setNull(2, java.sql.Types.VARCHAR)
                val rs = ps.executeQuery()
                require(rs.next())
                rs.getObject("id", UUID::class.java)
            }
        }

    fun get(id: UUID): CookbookRow? =
        db.withConnection { c ->
            c.prepareStatement("SELECT id, title, gcs_uri, ingest_status FROM cookbooks WHERE id = ?").use { ps ->
                ps.setObject(1, id)
                val rs = ps.executeQuery()
                if (!rs.next()) return@withConnection null
                CookbookRow(
                    id = rs.getObject("id", UUID::class.java),
                    title = rs.getString("title"),
                    gcsUri = rs.getString("gcs_uri"),     // nullable after V2 migration
                    ingestStatus = rs.getString("ingest_status"),
                )
            }
        }

    fun setStatus(id: UUID, status: String) {
        db.withConnection { c ->
            c.prepareStatement("UPDATE cookbooks SET ingest_status = ? WHERE id = ?").use { ps ->
                ps.setString(1, status)
                ps.setObject(2, id)
                ps.executeUpdate()
            }
        }
    }

    fun listAllIds(): List<UUID> =
        db.withConnection { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT id FROM cookbooks").use { rs ->
                    buildList {
                        while (rs.next()) add(rs.getObject("id", UUID::class.java))
                    }
                }
            }
        }
}

data class CookbookRow(
    val id: UUID,
    val title: String,
    val gcsUri: String?,
    val ingestStatus: String,
)

class SessionRepository(private val db: Database) {
    fun create(): UUID =
        db.withConnection { c ->
            c.prepareStatement("INSERT INTO sessions DEFAULT VALUES RETURNING id").use { ps ->
                val rs = ps.executeQuery()
                require(rs.next())
                rs.getObject("id", UUID::class.java)
            }
        }

    fun exists(id: UUID): Boolean =
        db.withConnection { c ->
            c.prepareStatement("SELECT 1 FROM sessions WHERE id = ?").use { ps ->
                ps.setObject(1, id)
                ps.executeQuery().use { it.next() }
            }
        }

    fun upsertAnswers(sessionId: UUID, answers: JsonObject, embedding: FloatArray) {
        val answersJson = json.encodeToString(JsonObject.serializer(), answers)
        db.withConnection { c ->
            c.prepareStatement(
                """
                INSERT INTO session_answers (session_id, answers, preferences_embedding, updated_at)
                VALUES (?, ?::jsonb, ?, now())
                ON CONFLICT (session_id) DO UPDATE SET
                  answers = EXCLUDED.answers,
                  preferences_embedding = EXCLUDED.preferences_embedding,
                  updated_at = now()
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, sessionId)
                ps.setString(2, answersJson)
                ps.setObject(3, toVectorObject(embedding))
                ps.executeUpdate()
            }
        }
    }

    data class SessionAnswersRow(val answers: JsonObject, val embedding: FloatArray?)

    fun getAnswers(sessionId: UUID): SessionAnswersRow? =
        db.withConnection { c ->
            c.prepareStatement(
                """
                SELECT answers::text, preferences_embedding::text
                FROM session_answers WHERE session_id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, sessionId)
                val rs = ps.executeQuery()
                if (!rs.next()) return@withConnection null
                val ansText = rs.getString(1)
                val answers = json.decodeFromString(JsonObject.serializer(), ansText)
                val embStr = rs.getString(2)
                val embedding = if (embStr.isNullOrBlank()) null else parseVectorFromPgText(embStr)
                SessionAnswersRow(answers, embedding)
            }
        }
}

class ChunkRepository(private val db: Database) {
    fun deletePagesAndChunks(cookbookId: UUID) {
        db.withConnection { c ->
            c.prepareStatement("DELETE FROM cookbook_chunks WHERE cookbook_id = ?").use {
                it.setObject(1, cookbookId)
                it.executeUpdate()
            }
            c.prepareStatement("DELETE FROM cookbook_pages WHERE cookbook_id = ?").use {
                it.setObject(1, cookbookId)
                it.executeUpdate()
            }
        }
    }

    fun insertPage(cookbookId: UUID, pageNumber: Int, text: String) {
        db.withConnection { c ->
            c.prepareStatement(
                """
                INSERT INTO cookbook_pages (cookbook_id, page_number, ocr_text)
                VALUES (?, ?, ?)
                ON CONFLICT (cookbook_id, page_number) DO UPDATE SET ocr_text = EXCLUDED.ocr_text
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, cookbookId)
                ps.setInt(2, pageNumber)
                ps.setString(3, text)
                ps.executeUpdate()
            }
        }
    }

    fun insertChunk(
        cookbookId: UUID,
        text: String,
        embedding: FloatArray,
        pageStart: Int?,
        pageEnd: Int?,
    ) {
        db.withConnection { c ->
            c.prepareStatement(
                """
                INSERT INTO cookbook_chunks (cookbook_id, chunk_text, embedding, page_start, page_end)
                VALUES (?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, cookbookId)
                ps.setString(2, text)
                ps.setObject(3, toVectorObject(embedding))
                if (pageStart == null) ps.setNull(4, java.sql.Types.INTEGER) else ps.setInt(4, pageStart)
                if (pageEnd == null) ps.setNull(5, java.sql.Types.INTEGER) else ps.setInt(5, pageEnd)
                ps.executeUpdate()
            }
        }
    }

    data class SimilarChunk(
        val chunkText: String,
        val cookbookTitle: String?,
        val pageStart: Int?,
    )

    fun searchSimilar(query: FloatArray, limit: Int): List<SimilarChunk> {
        val vec = toVectorObject(query)
        return db.withConnection { c ->
            c.prepareStatement(
                """
                SELECT cc.chunk_text, cb.title AS cookbook_title, cc.page_start
                FROM cookbook_chunks cc
                JOIN cookbooks cb ON cb.id = cc.cookbook_id
                ORDER BY cc.embedding <=> ?
                LIMIT ?
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, vec)
                ps.setInt(2, limit)
                ps.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) {
                            add(
                                SimilarChunk(
                                    chunkText = rs.getString("chunk_text"),
                                    cookbookTitle = rs.getString("cookbook_title"),
                                    pageStart = (rs.getObject("page_start") as? Number)?.toInt(),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

class MealPlanRepository(private val db: Database) {
    fun insert(sessionId: UUID, planJson: String, modelVersion: String): UUID =
        db.withConnection { c ->
            c.prepareStatement(
                """
                INSERT INTO meal_plans (session_id, plan_json, model_version)
                VALUES (?, ?::jsonb, ?)
                RETURNING id
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, sessionId)
                ps.setString(2, planJson)
                ps.setString(3, modelVersion)
                val rs = ps.executeQuery()
                require(rs.next())
                rs.getObject("id", UUID::class.java)
            }
        }

    fun latestForSession(sessionId: UUID): String? =
        db.withConnection { c ->
            c.prepareStatement(
                """
                SELECT plan_json::text FROM meal_plans
                WHERE session_id = ?
                ORDER BY created_at DESC
                LIMIT 1
                """.trimIndent(),
            ).use { ps ->
                ps.setObject(1, sessionId)
                val rs = ps.executeQuery()
                if (!rs.next()) return@withConnection null
                rs.getString(1)
            }
        }
}

private fun toVectorObject(values: FloatArray): PGobject {
    val sb = StringBuilder()
    sb.append('[')
    values.forEachIndexed { i, f ->
        if (i > 0) sb.append(',')
        sb.append(f)
    }
    sb.append(']')
    return PGobject().apply {
        type = "vector"
        value = sb.toString()
    }
}

private fun parseVectorFromPgText(s: String): FloatArray {
    val inner = s.removePrefix("[").removeSuffix("]").trim()
    if (inner.isEmpty()) return FloatArray(0)
    return inner.split(',').map { it.trim().toFloat() }.toFloatArray()
}
