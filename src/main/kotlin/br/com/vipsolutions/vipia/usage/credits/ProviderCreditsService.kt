package br.com.vipsolutions.vipia.usage.credits

import br.com.vipsolutions.vipia.alert.TelegramNotifier
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

enum class CreditsProvider { OPENROUTER, ELEVENLABS }

/**
 * Créditos de um provedor no painel. OpenRouter em US$ ([remaining] = saldo da conta, [keyRemaining]/[keyLimit] =
 * limite da chave, quando existe); ElevenLabs em créditos do ciclo ([remaining]/[limit], renova em [resetsAt]).
 * Quando a consulta falha, [available] é false e [error] diz o motivo.
 */
data class ProviderCredits(
    val provider: CreditsProvider,
    val available: Boolean,
    val error: String? = null,
    val low: Boolean = false,
    val checkedAt: Instant,
    val remaining: BigDecimal? = null,
    val limit: BigDecimal? = null,
    val keyRemaining: BigDecimal? = null,
    val keyLimit: BigDecimal? = null,
    val resetsAt: Instant? = null,
)

/** Consulta periódica dos créditos (cache em memória) e alerta em log quando um provedor entra em saldo baixo. */
@Service
class ProviderCreditsService(
    private val fetcher: ProviderCreditsFetcher,
    private val properties: CreditsProperties,
    private val clock: Clock,
    private val telegram: TelegramNotifier,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val snapshot = AtomicReference<List<ProviderCredits>?>(null)

    /** Último resultado; na primeira vez (antes do agendamento rodar) consulta na hora. */
    fun current(): List<ProviderCredits> = snapshot.get() ?: refresh()

    @Scheduled(fixedDelayString = "\${vip-ia.credits.refresh-interval:PT15M}")
    fun refresh(): List<ProviderCredits> {
        val now = clock.instant()
        val result = listOf(openRouter(now), elevenLabs(now))
        val previous = snapshot.getAndSet(result)
        result.filter { it.low }.forEach { credits ->
            if (previous?.firstOrNull { it.provider == credits.provider }?.low != true) {
                val detail = when (credits.provider) {
                    CreditsProvider.OPENROUTER -> "saldo US$ ${credits.remaining}" +
                        (credits.keyRemaining?.let { ", limite da chave US$ $it" } ?: "")
                    CreditsProvider.ELEVENLABS -> "${credits.remaining} de ${credits.limit} créditos"
                }
                log.warn("Créditos baixos no provedor {}: {}", credits.provider, detail)
                telegram.send("⚠️ vip-ia: créditos baixos em ${credits.provider} ($detail)")
            }
        }
        return result
    }

    private fun openRouter(now: Instant): ProviderCredits = attempt(CreditsProvider.OPENROUTER, now) {
        val c = fetcher.openRouter()
        val threshold = properties.openRouterLowUsd
        ProviderCredits(
            CreditsProvider.OPENROUTER, true,
            low = c.balance < threshold || (c.keyRemaining != null && c.keyRemaining < threshold),
            checkedAt = now, remaining = c.balance, limit = c.totalCredits,
            keyRemaining = c.keyRemaining, keyLimit = c.keyLimit,
        )
    }

    private fun elevenLabs(now: Instant): ProviderCredits = attempt(CreditsProvider.ELEVENLABS, now) {
        val c = fetcher.elevenLabs()
        val percent = if (c.limit.signum() == 0) BigDecimal.ZERO
        else c.remaining.multiply(BigDecimal(100)).divide(c.limit, 2, RoundingMode.HALF_UP)
        ProviderCredits(
            CreditsProvider.ELEVENLABS, true, low = percent < properties.elevenLabsLowPercent,
            checkedAt = now, remaining = c.remaining, limit = c.limit, resetsAt = c.resetsAt,
        )
    }

    private fun attempt(provider: CreditsProvider, now: Instant, block: () -> ProviderCredits): ProviderCredits =
        try {
            block()
        } catch (e: Exception) {
            log.warn("Não foi possível consultar os créditos de {}: {}", provider, e.message)
            ProviderCredits(provider, false, error = e.message, checkedAt = now)
        }
}
