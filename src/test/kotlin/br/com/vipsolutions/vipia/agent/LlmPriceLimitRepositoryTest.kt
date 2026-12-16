package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal

class LlmPriceLimitRepositoryTest : IntegrationTest() {

    @Autowired lateinit var repository: LlmPriceLimitRepository

    @Test
    fun `sem linha no banco nao ha limite`() {
        assertEquals(LlmPriceLimit(null, null), repository.current())
    }

    @Test
    fun `save grava e sobrescreve a linha unica`() {
        repository.save(LlmPriceLimit(BigDecimal("1"), null), NOW)
        repository.save(LlmPriceLimit(BigDecimal("0.15"), BigDecimal("0.40")), NOW)

        val current = repository.current()
        assertEquals(0, BigDecimal("0.15").compareTo(current.maxPromptPrice))
        assertEquals(0, BigDecimal("0.40").compareTo(current.maxCompletionPrice))
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM llm_price_limit", Int::class.java))
    }
}
