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
    /** Timeout HTTP do OpenRouter; aplicado via `spring.ai.openai.timeout` (propriedade real do Spring AI 2.1.0) no application.yml, por placeholder. Por modelo; o stuck-timeout deve superar llmTimeout x modelos (max 3). */
    val llmTimeout: Duration = Duration.ofSeconds(60),
    /** Máximo de respostas do agente de origem enviadas por execução proativa (as mais recentes). */
    val proactiveMaxAnswers: Int = 500,
)
