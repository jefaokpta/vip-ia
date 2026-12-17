package br.com.vipsolutions.vipia.agent.proactive

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/** Resposta do agente de origem numa chamada. */
data class SourceAnswer(val callStartTime: Instant, val text: String)

data class SourceAnswers(val items: List<SourceAnswer>, val total: Int)

/** Lê as respostas DONE (texto) do agente de origem nas chamadas da empresa dentro de uma janela de início de chamada. */
@Repository
class ProactiveSourceRepository(private val jdbcTemplate: JdbcTemplate) {

    /** Mais recentes primeiro, até `limit`; `total` conta todas as da janela. Janela: [from, to). */
    fun answers(companyId: String, sourceAgentId: Long, from: Instant, to: Instant, limit: Int): SourceAnswers {
        val args = arrayOf<Any>(companyId, sourceAgentId, Timestamp.from(from), Timestamp.from(to))
        val total = jdbcTemplate.queryForObject("SELECT COUNT(*) $WINDOW", Int::class.java, *args) ?: 0
        if (total == 0) return SourceAnswers(emptyList(), 0)
        val items = jdbcTemplate.query(
            "SELECT t.call_start_time, r.result_text $WINDOW ORDER BY t.call_start_time DESC, r.id DESC LIMIT ?",
            { rs, _ -> SourceAnswer(rs.getTimestamp(1).toInstant(), rs.getString(2)) },
            *args, limit,
        )
        return SourceAnswers(items, total)
    }

    private companion object {
        const val WINDOW = """FROM agent_run r JOIN transcription t ON t.id = r.transcription_id
            WHERE r.company_id = ? AND r.agent_id = ? AND r.status = 'DONE' AND r.result_text IS NOT NULL
              AND t.call_start_time >= ? AND t.call_start_time < ?"""
    }
}
