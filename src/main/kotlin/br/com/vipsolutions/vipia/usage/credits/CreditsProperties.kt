package br.com.vipsolutions.vipia.usage.credits

import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal
import java.time.Duration

/** Consulta de créditos dos provedores (painel de consumo de IA) e limites do alerta de saldo baixo. */
@ConfigurationProperties(prefix = "vip-ia.credits")
data class CreditsProperties(
    /** Intervalo entre consultas às APIs dos provedores. */
    val refreshInterval: Duration = Duration.ofMinutes(15),
    /** OpenRouter fica baixo quando o saldo da conta ou o restante do limite da chave cai abaixo disso (US$). */
    val openRouterLowUsd: BigDecimal = BigDecimal("10"),
    /** ElevenLabs fica baixo quando os créditos restantes do ciclo caem abaixo deste percentual do limite. */
    val elevenLabsLowPercent: BigDecimal = BigDecimal("10"),
)
