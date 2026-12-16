package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class PlatformPromptRepositoryTest : IntegrationTest() {

    @Autowired lateinit var repository: PlatformPromptRepository

    @Test
    fun `sem linha no banco devolve vazio`() {
        assertEquals("", repository.current())
    }

    @Test
    fun `save grava e sobrescreve a linha unica`() {
        repository.save("primeiro", NOW)
        repository.save("Você receberá a transcrição.", NOW)

        assertEquals("Você receberá a transcrição.", repository.current())
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM platform_prompt", Int::class.java))
    }
}
