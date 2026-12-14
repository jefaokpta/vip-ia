package br.com.vipsolutions.vipia.elevenlabs

import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal

@ConfigurationProperties(prefix = "elevenlabs")
data class ElevenLabsProperties(
    val apiKey: String,
    val baseUrl: String,
    val model: String,
    /** Timeout de leitura da requisição de transcrição (gravações longas demoram). */
    val timeoutSeconds: Int,
    /** Preço da transcrição por hora de áudio, em USD (API Scribe: 0.20). Base do `cost` em `usage_record`. */
    val costPerHour: BigDecimal,
)
