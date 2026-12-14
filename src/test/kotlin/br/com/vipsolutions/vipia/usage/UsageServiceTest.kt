package br.com.vipsolutions.vipia.usage

import br.com.vipsolutions.vipia.elevenlabs.ElevenLabsProperties
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class UsageServiceTest {

    private val service = UsageService(
        mockk(relaxed = true),
        ElevenLabsProperties("k", "http://el", "scribe_v3", 30, BigDecimal("0.20")),
    )

    /** Valores conferidos no painel da ElevenLabs em 2026-12-14 (US$ 0,0033 e US$ 0,00075). */
    @Test
    fun `custo bate com a cobranca real da ElevenLabs`() {
        assertEquals(BigDecimal("0.003271"), service.transcriptionCost(58.88))
        assertEquals(BigDecimal("0.000734"), service.transcriptionCost(13.22))
    }

    @Test
    fun `uma hora de audio custa a tarifa cheia`() {
        assertEquals(BigDecimal("0.200000"), service.transcriptionCost(3600.0))
    }

    @Test
    fun `audio vazio custa zero`() {
        assertEquals(BigDecimal("0.000000"), service.transcriptionCost(0.0))
    }
}
