package br.com.vipsolutions.vipia.agent

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Clock

/**
 * Agentes fixos da plataforma (`alter_builtin_agents.sql`): toda empresa com IA começa com eles ativados. Não podem ser
 * excluídos, desativados nem ficar privados; cada empresa pode desligá-los no próprio automático.
 */
object BuiltInAgents {
    /** Resumo da chamada (por chamada). */
    const val SUMMARY = 1L

    /** Assunto mais falado do dia (proativo, com origem no resumo). */
    const val DAILY_TOPICS = 2L

    fun contains(id: Long?): Boolean = id == SUMMARY || id == DAILY_TOPICS
}

/** Ativa os agentes fixos na empresa, uma única vez: se ela desligar depois, continuam desligados. */
@Service
class DefaultAgentsService(private val jdbcTemplate: JdbcTemplate, private val clock: Clock) {

    /** Idempotente e segura em paralelo: só quem inserir a marca da empresa cria os vínculos. */
    @Transactional
    fun ensure(companyId: String) {
        val done = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM company_agent_defaults WHERE company_id = ?", Int::class.java, companyId,
        )
        if (done != 0) return
        val now = Timestamp.from(clock.instant())
        val first = jdbcTemplate.update(
            "INSERT IGNORE INTO company_agent_defaults (company_id, created_at) VALUES (?, ?)", companyId, now,
        )
        if (first == 0) return
        // IGNORE: preserva a direção de um vínculo que a empresa já tenha
        jdbcTemplate.update(
            """INSERT IGNORE INTO company_agent_auto (company_id, agent_id, call_direction, created_at)
               SELECT ?, id, 'BOTH', ? FROM agent WHERE id IN (?, ?)""",
            companyId, now, BuiltInAgents.SUMMARY, BuiltInAgents.DAILY_TOPICS,
        )
    }
}
