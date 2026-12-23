package br.com.vipsolutions.vipia.usage.credits

import br.com.vipsolutions.vipia.alert.TelegramNotifier
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ProviderCreditsServiceTest {

    private val fetcher = mockk<ProviderCreditsFetcher>()
    private val clock = Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC)
    private val telegram = mockk<TelegramNotifier>(relaxed = true)
    private val service = ProviderCreditsService(fetcher, CreditsProperties(), clock, telegram)

    private fun openRouter(balance: String, keyRemaining: String? = null) = OpenRouterCredits(
        BigDecimal("100"), BigDecimal(balance), keyRemaining?.let(::BigDecimal), keyRemaining?.let { BigDecimal("50") },
    )

    private fun elevenLabs(remaining: Long, limit: Long) = ElevenLabsCredits(BigDecimal(remaining), BigDecimal(limit), null)

    @Test
    fun `saldo acima dos limites nao fica baixo`() {
        every { fetcher.openRouter() } returns openRouter("40", "45")
        every { fetcher.elevenLabs() } returns elevenLabs(5000, 10000)
        val (or, el) = service.current()
        assertFalse(or.low)
        assertFalse(el.low)
        assertEquals(BigDecimal("40"), or.remaining)
        assertEquals(BigDecimal("45"), or.keyRemaining)
        assertEquals(clock.instant(), or.checkedAt)
    }

    @Test
    fun `openrouter fica baixo pelo saldo da conta ou pelo restante da chave`() {
        every { fetcher.elevenLabs() } returns elevenLabs(5000, 10000)
        every { fetcher.openRouter() } returns openRouter("9.99")
        assertTrue(service.refresh()[0].low)
        every { fetcher.openRouter() } returns openRouter("40", "5")
        assertTrue(service.refresh()[0].low)
    }

    @Test
    fun `elevenlabs fica baixo abaixo de 10 por cento dos creditos`() {
        every { fetcher.openRouter() } returns openRouter("40")
        every { fetcher.elevenLabs() } returns elevenLabs(999, 10000)
        assertTrue(service.refresh()[1].low)
    }

    @Test
    fun `falha de um provedor nao derruba o outro`() {
        every { fetcher.openRouter() } returns openRouter("40")
        every { fetcher.elevenLabs() } throws CreditsUnavailableException("HTTP 401: sem permissao")
        val (or, el) = service.refresh()
        assertTrue(or.available)
        assertFalse(el.available)
        assertEquals("HTTP 401: sem permissao", el.error)
        assertFalse(el.low)
    }

    @Test
    fun `current usa o cache depois da primeira consulta`() {
        every { fetcher.openRouter() } returns openRouter("40")
        every { fetcher.elevenLabs() } returns elevenLabs(5000, 10000)
        service.current()
        service.current()
        verify(exactly = 1) { fetcher.openRouter() }
    }

    @Test
    fun `alerta no telegram so ao entrar em saldo baixo`() {
        every { fetcher.elevenLabs() } returns elevenLabs(5000, 10000)
        every { fetcher.openRouter() } returns openRouter("5")
        service.refresh()
        service.refresh()
        verify(exactly = 1) { telegram.send(match { it.contains("OPENROUTER") && it.contains("US$ 5") }) }
        every { fetcher.openRouter() } returns openRouter("40")
        service.refresh()
        every { fetcher.openRouter() } returns openRouter("5")
        service.refresh()
        verify(exactly = 2) { telegram.send(any()) }
    }
}
