package br.com.vipsolutions.vipia.usage

import br.com.vipsolutions.vipia.elevenlabs.ElevenLabsProperties
import io.mockk.mockk
import io.mockk.every
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class UsageServiceTest {

    private val repository = mockk<UsageRecordRepository>(relaxed = true)
    private val service = UsageService(
        repository,
        ElevenLabsProperties("k", "http://el", "scribe_v3", 30, BigDecimal("0.20")),
    )

    /** Valores conferidos no painel da ElevenLabs em 2026-12-14 (US$ 0,0033 e US$ 0,00075). */
    @Test
    fun `custo bate com a cobranca real da ElevenLabs`() {
        assertEquals(BigDecimal("0.0032711111"), service.transcriptionCost(58.88))
        assertEquals(BigDecimal("0.0007344444"), service.transcriptionCost(13.22))
    }

    @Test
    fun `uma hora de audio custa a tarifa cheia`() {
        assertEquals(BigDecimal("0.2000000000"), service.transcriptionCost(3600.0))
    }

    @Test
    fun `audio curto nao arredonda para um milionesimo`() {
        // 0,02 s × US$ 0,20/h ÷ 3600 = 0,0000011111 (com 6 casas virava 0,000001)
        assertEquals(BigDecimal("0.0000011111"), service.transcriptionCost(0.02))
    }

    @Test
    fun `audio vazio custa zero`() {
        assertEquals(BigDecimal("0.0000000000"), service.transcriptionCost(0.0))
    }

    @Test
    fun `recordAgentRun grava tokens, modelo e custo nulo`() {
        val saved = slot<UsageRecordEntity>()
        every { repository.save(capture(saved)) } answers { saved.captured }
        val now = java.time.Instant.parse("2026-10-15T12:00:00Z")

        service.recordAgentRun("100023", 7, "vendor/model-a", 120, 30, null, now)

        with(saved.captured) {
            assertEquals("100023", companyId)
            assertEquals(UsageType.AGENT_RUN, usageType)
            assertEquals(7L, referenceId)
            assertEquals(UsageProvider.OPENROUTER, provider)
            assertEquals("vendor/model-a", model)
            assertEquals(120, inputTokens)
            assertEquals(30, outputTokens)
            assertNull(cost)
            assertNull(audioSeconds)
            assertEquals(now, createdAt)
        }
    }
}
