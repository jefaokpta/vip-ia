package br.com.vipsolutions.vipia.transcription.provider

/** Serviço de speech-to-text. Em produção é a ElevenLabs (Scribe); nos testes, um fake. */
interface TranscriptionProvider {

    /** @throws TranscriptionFailedException com retryable indicando se vale tentar de novo. */
    fun transcribe(audio: ByteArray): TranscriptionResult
}

/** Resultado da transcrição. [rawResponse] é o JSON do provedor, gravado intacto; os turnos saem dele na leitura. */
data class TranscriptionResult(
    val transcript: String,
    val audioSeconds: Double,
    val language: String,
    val model: String,
    val providerTranscriptionId: String?,
    val rawResponse: String,
)

class TranscriptionFailedException(
    message: String,
    val retryable: Boolean,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
