package br.com.vipsolutions.vipia.agent

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/**
 * System prompt global da plataforma (linha única `id = 1`), enviado antes da transcrição em todo agente.
 * Lido a cada execução para que a troca valha sem reiniciar o serviço.
 */
@Repository
class PlatformPromptRepository(private val jdbcTemplate: JdbcTemplate) {

    /** Conteúdo atual; vazio quando a linha não existe ou foi limpa (sem prefixo). */
    fun current(): String =
        jdbcTemplate.queryForList("SELECT content FROM platform_prompt WHERE id = $ID", String::class.java)
            .firstOrNull()
            .orEmpty()

    /** Upsert da linha 1. `VALUES()` é obsoleto no MySQL 8 mas ainda suportado; o alias de linha não roda no H2 dos testes. */
    fun save(content: String, now: Instant) {
        jdbcTemplate.update(
            """INSERT INTO platform_prompt (id, content, updated_at) VALUES ($ID, ?, ?)
               ON DUPLICATE KEY UPDATE content = VALUES(content), updated_at = VALUES(updated_at)""",
            content,
            Timestamp.from(now),
        )
    }

    private companion object {
        const val ID = 1
    }
}
