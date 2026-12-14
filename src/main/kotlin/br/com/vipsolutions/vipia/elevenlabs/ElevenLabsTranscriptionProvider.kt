package br.com.vipsolutions.vipia.elevenlabs

import br.com.vipsolutions.vipia.transcription.TranscriptionProperties
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionFailedException
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionProvider
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionResult
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException

/** Transcreve com o Scribe da ElevenLabs (`POST /v1/speech-to-text`, multipart), com diarização de 2 falantes. */
@Component
class ElevenLabsTranscriptionProvider(
    @Qualifier("elevenLabsRestClientBuilder") builder: RestClient.Builder,
    private val words: ElevenLabsWords,
    private val properties: ElevenLabsProperties,
    private val transcriptionProperties: TranscriptionProperties,
) : TranscriptionProvider {

    private val logger = LoggerFactory.getLogger(this::class.java)

    /** Construído uma única vez: o builder compartilhado nunca é mutado aqui. */
    private val client: RestClient = builder.build()

    override fun transcribe(audio: ByteArray): TranscriptionResult {
        val body = try {
            client.post()
                .uri("/v1/speech-to-text")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(multipart(audio))
                .retrieve()
                .body(String::class.java)
        } catch (e: RestClientResponseException) {
            throw httpFailure(e)
        } catch (e: ResourceAccessException) {
            throw TranscriptionFailedException("Falha de comunicacao com a ElevenLabs: ${e.message}", true, e)
        } ?: throw TranscriptionFailedException("ElevenLabs respondeu sem corpo", false)
        return toResult(body)
    }

    private fun multipart(audio: ByteArray) = LinkedMultiValueMap<String, Any>().apply {
        add("file", object : ByteArrayResource(audio) {
            override fun getFilename() = "audio.mp3"
        })
        add("model_id", properties.model)
        add("language_code", transcriptionProperties.language)
        add("diarize", "true")
        add("num_speakers", "2")
        add("tag_audio_events", "false")
    }

    private fun httpFailure(e: RestClientResponseException): TranscriptionFailedException {
        val status = e.statusCode.value()
        val message = "ElevenLabs HTTP $status: ${e.responseBodyAsString.take(500)}"
        if (status in ACCOUNT_ERRORS) {
            // chave inválida ou sem saldo: problema da conta, precisa de ação humana
            logger.error("Erro de conta na ElevenLabs: $message")
        }
        val retryable = status in RETRYABLE_STATUS || status >= 500
        return TranscriptionFailedException(message, retryable, e)
    }

    private fun toResult(body: String): TranscriptionResult {
        val response = try {
            words.readResponse(body)
        } catch (e: IllegalStateException) {
            throw TranscriptionFailedException("Resposta invalida da ElevenLabs: ${e.message}", false, e)
        }
        val audioSeconds = response.audioDurationSecs
            ?: response.words.lastOrNull { it.end != null }?.end
            ?: 0.0
        return TranscriptionResult(
            transcript = response.text.trim(),
            audioSeconds = audioSeconds,
            language = response.languageCode,
            model = properties.model,
            providerTranscriptionId = response.transcriptionId,
            rawResponse = body,
        )
    }

    private companion object {
        val ACCOUNT_ERRORS = setOf(401, 402, 403)
        val RETRYABLE_STATUS = setOf(408, 429)
    }
}
