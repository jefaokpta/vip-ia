package br.com.vipsolutions.vipia.transcription

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * Backoff exponencial: com base 1min e 6 tentativas (esperas de 1+2+4+8+16min), desiste ~31min após a 1ª falha.
 * O bean injetado usa as propriedades da transcrição; o processador de agentes cria a sua própria instância.
 */
@Component
class RetryPolicy(private val baseDelay: Duration, private val maxAttempts: Int) {

    @Autowired
    constructor(properties: TranscriptionProperties) : this(properties.retryBaseDelay, properties.maxAttempts)

    /** @param attempts tentativas que já falharam (>= 1). */
    fun nextAttemptAt(attempts: Int, now: Instant): Instant {
        val exponent = (attempts - 1).coerceIn(0, 20)
        return now.plus(baseDelay.multipliedBy(1L shl exponent))
    }

    fun shouldGiveUp(attempts: Int): Boolean = attempts >= maxAttempts
}
