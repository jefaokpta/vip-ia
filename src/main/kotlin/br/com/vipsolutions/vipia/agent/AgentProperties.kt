package br.com.vipsolutions.vipia.agent

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "vip-ia.agent")
data class AgentProperties(
    /** Intervalo entre varreduras da fila de execuções. */
    val pollInterval: Duration = Duration.ofSeconds(10),
    /** Máximo de execuções buscadas por varredura. */
    val batchSize: Int = 20,
    /** Máximo de chamadas simultâneas ao OpenRouter. */
    val maxConcurrency: Int = 4,
    /** Tentativas antes de FAILED. */
    val maxAttempts: Int = 6,
    /** Base do backoff exponencial: base * 2^(tentativas-1). */
    val retryBaseDelay: Duration = Duration.ofMinutes(1),
    /** Execução em PROCESSING sem atualização há mais que isso é considerada presa e volta para RETRY. */
    val stuckTimeout: Duration = Duration.ofMinutes(5),
    /** Timeout HTTP do OpenRouter; lido pelo `spring.ai.openai.timeout` do application.yml (placeholder). */
    val llmTimeout: Duration = Duration.ofSeconds(60),
)
