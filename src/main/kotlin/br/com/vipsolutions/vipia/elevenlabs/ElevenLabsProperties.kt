package br.com.vipsolutions.vipia.elevenlabs

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "elevenlabs")
data class ElevenLabsProperties(
    val apiKey: String,
    val baseUrl: String,
    val model: String,
    /** Timeout de leitura da requisição de transcrição (gravações longas demoram). */
    val timeoutSeconds: Int,
)
