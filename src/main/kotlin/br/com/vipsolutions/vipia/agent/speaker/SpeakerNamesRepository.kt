package br.com.vipsolutions.vipia.agent.speaker

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import java.sql.Timestamp
import java.time.Instant

/** Colunas `speaker_*` da transcrição (fora da entidade, para que o save() da transcrição não as sobrescreva). */
@Repository
class SpeakerNamesRepository(private val jdbcTemplate: JdbcTemplate) {

    private val json = JsonMapper.builder().build()

    /**
     * Reivindica a identificação: só quem mudou para PROCESSING recebe 1. Além de nulo, aceita PROCESSING parado desde
     * antes de `staleBefore` (tentativa interrompida por queda do serviço), que é refeito uma vez.
     */
    fun claim(id: Long, now: Instant, staleBefore: Instant = Instant.EPOCH): Int = jdbcTemplate.update(
        """UPDATE transcription SET speaker_status = 'PROCESSING', speaker_status_at = ?
           WHERE id = ? AND (speaker_status IS NULL OR (speaker_status = 'PROCESSING' AND speaker_status_at < ?))""",
        Timestamp.from(now), id, Timestamp.from(staleBefore),
    )

    fun markDone(id: Long, names: Map<Int, String>, now: Instant) {
        jdbcTemplate.update(
            "UPDATE transcription SET speaker_status = 'DONE', speaker_names = ?, speaker_status_at = ? WHERE id = ?",
            json.writeValueAsString(names.mapKeys { it.key.toString() }), Timestamp.from(now), id,
        )
    }

    fun markFailed(id: Long, now: Instant) {
        jdbcTemplate.update(
            "UPDATE transcription SET speaker_status = 'FAILED', speaker_status_at = ? WHERE id = ?",
            Timestamp.from(now), id,
        )
    }

    fun statusOf(id: Long): SpeakerStatus? = state(id)?.status

    /** Status, momento da última mudança e mapa gravado. */
    fun state(id: Long): SpeakerState? = jdbcTemplate.query(
        "SELECT speaker_status, speaker_status_at, speaker_names FROM transcription WHERE id = ?",
        { rs, _ ->
            SpeakerState(
                rs.getString(1)?.let(SpeakerStatus::valueOf),
                rs.getTimestamp(2)?.toInstant(),
                parseNames(rs.getString(3)),
            )
        },
        id,
    ).firstOrNull()

    /** Mapas de várias transcrições de uma vez (para a API do detalhe). */
    fun namesOf(ids: Collection<Long>): Map<Long, Map<Int, String>> {
        if (ids.isEmpty()) return emptyMap()
        val placeholders = ids.joinToString(",") { "?" }
        return jdbcTemplate.query(
            "SELECT id, speaker_names FROM transcription WHERE id IN ($placeholders) AND speaker_status = 'DONE'",
            { rs, _ -> rs.getLong(1) to parseNames(rs.getString(2)) },
            *ids.toTypedArray(),
        ).toMap()
    }

    private fun parseNames(raw: String?): Map<Int, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return json.readTree(raw).properties()
            .mapNotNull { (k, v) -> if (v.isString) k.toIntOrNull()?.let { it to v.asString() } else null }.toMap()
    }
}

data class SpeakerState(val status: SpeakerStatus?, val changedAt: Instant?, val names: Map<Int, String>)
