package br.com.vipsolutions.vipia.search

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/** Um trecho de conversa com o embedding em int8 (ver [VectorCodec]). */
data class CallChunk(
    val companyId: String,
    val cdrUniqueId: String,
    val transcriptionId: Long,
    val callStartTime: Instant,
    val chunkIdx: Int,
    val startSecond: Double,
    val text: String,
    val model: String,
    val dims: Int,
    val vector: ByteArray,
    val scale: Float,
)

/** Texto de um trecho vencedor, lido só depois da varredura. */
data class ChunkText(val id: Long, val text: String, val startSecond: Double)

@Repository
class CallChunkRepository(private val jdbcTemplate: JdbcTemplate) {

    /** Substitui os trechos da transcrição com esse modelo (um novo processamento não duplica). */
    fun replace(transcriptionId: Long, model: String, chunks: List<CallChunk>, now: Instant) {
        jdbcTemplate.update("DELETE FROM call_chunk WHERE transcription_id = ? AND model = ?", transcriptionId, model)
        jdbcTemplate.batchUpdate(
            """INSERT INTO call_chunk (company_id, cdr_unique_id, transcription_id, call_start_time, chunk_idx,
                   start_second, text, model, dims, vector, scale, created_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            chunks.map {
                arrayOf(
                    it.companyId, it.cdrUniqueId, it.transcriptionId, Timestamp.from(it.callStartTime), it.chunkIdx,
                    it.startSecond, it.text, it.model, it.dims, it.vector, it.scale, Timestamp.from(now),
                )
            },
        )
    }

    fun findByTranscription(transcriptionId: Long): List<CallChunk> =
        jdbcTemplate.query(
            """SELECT company_id, cdr_unique_id, transcription_id, call_start_time, chunk_idx, start_second, text, model,
                      dims, vector, scale
               FROM call_chunk WHERE transcription_id = ? ORDER BY model, chunk_idx""",
            { rs, _ ->
                CallChunk(
                    rs.getString(1), rs.getString(2), rs.getLong(3), rs.getTimestamp(4).toInstant(), rs.getInt(5),
                    rs.getDouble(6), rs.getString(7), rs.getString(8), rs.getInt(9), rs.getBytes(10), rs.getFloat(11),
                )
            },
            transcriptionId,
        )

    /** Vetores de uma empresa num intervalo, só com o necessário para a varredura (sem o texto). */
    fun forEachVector(
        companyId: String,
        model: String,
        dims: Int,
        from: Instant,
        to: Instant,
        consumer: (id: Long, cdrUniqueId: String, callStartTime: Instant, vector: ByteArray, scale: Float) -> Unit,
    ) {
        jdbcTemplate.query(
            """SELECT id, cdr_unique_id, call_start_time, vector, scale FROM call_chunk
               WHERE company_id = ? AND model = ? AND call_start_time >= ? AND call_start_time < ? AND dims = ?""",
            RowCallbackHandler { rs -> consumer(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(), rs.getBytes(4), rs.getFloat(5)) },
            companyId, model, Timestamp.from(from), Timestamp.from(to), dims,
        )
    }

    /** Texto e início dos trechos vencedores, sempre filtrando pela empresa. */
    fun findTexts(companyId: String, ids: Collection<Long>): Map<Long, ChunkText> {
        if (ids.isEmpty()) return emptyMap()
        val marks = ids.joinToString(",") { "?" }
        return jdbcTemplate.query(
            "SELECT id, text, start_second FROM call_chunk WHERE company_id = ? AND id IN ($marks)",
            { rs, _ -> ChunkText(rs.getLong(1), rs.getString(2), rs.getDouble(3)) },
            companyId, *ids.toTypedArray(),
        ).associateBy { it.id }
    }

    /**
     * Cobertura do período: transcrições concluídas e, delas, as que já passaram pela fila de embeddings do modelo
     * atual (com ou sem trechos).
     */
    fun coverage(companyId: String, model: String, from: Instant, to: Instant): Pair<Int, Int> {
        val total = jdbcTemplate.queryForObject(
            """SELECT COUNT(*) FROM transcription
               WHERE company_id = ? AND status = 'DONE' AND call_start_time >= ? AND call_start_time < ?""",
            Int::class.java, companyId, Timestamp.from(from), Timestamp.from(to),
        ) ?: 0
        val indexed = jdbcTemplate.queryForObject(
            """SELECT COUNT(*) FROM embedding_job j JOIN transcription t ON t.id = j.transcription_id
               WHERE t.company_id = ? AND t.status = 'DONE' AND t.call_start_time >= ? AND t.call_start_time < ?
                 AND j.model = ? AND j.status = 'DONE'""",
            Int::class.java, companyId, Timestamp.from(from), Timestamp.from(to), model,
        ) ?: 0
        return indexed to total
    }
}
