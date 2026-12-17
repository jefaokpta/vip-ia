package br.com.vipsolutions.vipia.agent

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/**
 * System prompts globais da plataforma: linha `PER_CALL` (1), enviada antes da transcrição nos agentes por chamada, e
 * linha `PROACTIVE` (2), enviada antes das respostas do agente de origem nos agentes proativos, e linha `SPEAKERS` (3),
 * prompt de identificação dos nomes dos locutores.
 * Lido a cada execução para que a troca valha sem reiniciar o serviço.
 */
@Repository
class PlatformPromptRepository(private val jdbcTemplate: JdbcTemplate) {

    /** Conteúdo atual; vazio quando a linha não existe ou foi limpa (sem prefixo). */
    fun current(id: Int = PER_CALL): String =
        jdbcTemplate.queryForList("SELECT content FROM platform_prompt WHERE id = ?", String::class.java, id)
            .firstOrNull()
            .orEmpty()

    /** Upsert da linha 1. `VALUES()` é obsoleto no MySQL 8 mas ainda suportado; o alias de linha não roda no H2 dos testes. */
    fun save(content: String, now: Instant, id: Int = PER_CALL) {
        jdbcTemplate.update(
            """INSERT INTO platform_prompt (id, content, updated_at) VALUES (?, ?, ?)
               ON DUPLICATE KEY UPDATE content = VALUES(content), updated_at = VALUES(updated_at)""",
            id,
            content,
            Timestamp.from(now),
        )
    }

    companion object {
        const val PER_CALL = 1
        const val PROACTIVE = 2
        const val SPEAKERS = 3
    }
}
