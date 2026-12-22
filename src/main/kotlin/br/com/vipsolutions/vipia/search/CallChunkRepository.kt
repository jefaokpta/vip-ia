package br.com.vipsolutions.vipia.search

import org.springframework.jdbc.core.JdbcTemplate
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
}
