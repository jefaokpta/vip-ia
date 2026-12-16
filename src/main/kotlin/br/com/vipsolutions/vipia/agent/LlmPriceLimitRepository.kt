package br.com.vipsolutions.vipia.agent

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant

/** Preço máximo aceito por provedor no OpenRouter, em US$ por milhão de tokens. `null` = sem limite naquele lado. */
data class LlmPriceLimit(val maxPromptPrice: BigDecimal?, val maxCompletionPrice: BigDecimal?)

/** Limite global (linha única `id = 1`), lido a cada execução para valer sem reiniciar o serviço. */
@Repository
class LlmPriceLimitRepository(private val jdbcTemplate: JdbcTemplate) {

    fun current(): LlmPriceLimit =
        jdbcTemplate.query(
            "SELECT max_prompt_price, max_completion_price FROM llm_price_limit WHERE id = $ID",
        ) { rs, _ -> LlmPriceLimit(rs.getBigDecimal(1), rs.getBigDecimal(2)) }
            .firstOrNull() ?: LlmPriceLimit(null, null)

    /** Upsert da linha 1. `VALUES()` é obsoleto no MySQL 8 mas ainda suportado; o alias de linha não roda no H2 dos testes. */
    fun save(limit: LlmPriceLimit, now: Instant) {
        jdbcTemplate.update(
            """INSERT INTO llm_price_limit (id, max_prompt_price, max_completion_price, updated_at) VALUES ($ID, ?, ?, ?)
               ON DUPLICATE KEY UPDATE max_prompt_price = VALUES(max_prompt_price),
                   max_completion_price = VALUES(max_completion_price), updated_at = VALUES(updated_at)""",
            limit.maxPromptPrice,
            limit.maxCompletionPrice,
            Timestamp.from(now),
        )
    }

    private companion object {
        const val ID = 1
    }
}
