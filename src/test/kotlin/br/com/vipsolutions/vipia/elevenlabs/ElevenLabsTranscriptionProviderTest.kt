package br.com.vipsolutions.vipia.elevenlabs

import br.com.vipsolutions.vipia.support.Fixtures.elevenLabsJson
import br.com.vipsolutions.vipia.transcription.TranscriptionProperties
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionFailedException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.net.SocketTimeoutException
import java.time.Duration

class ElevenLabsTranscriptionProviderTest {

    private val builder = RestClient.builder().baseUrl("http://el").defaultHeader("xi-api-key", "k")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val provider = ElevenLabsTranscriptionProvider(
        builder,
        ElevenLabsWords(JsonMapper.builder().build()),
        ElevenLabsProperties("k", "http://el", "scribe_v3", 30, java.math.BigDecimal("0.20")),
        TranscriptionProperties(
            pollInterval = Duration.ofSeconds(10),
            batchSize = 20,
            maxConcurrency = 4,
            maxAttempts = 6,
            retryBaseDelay = Duration.ofMinutes(1),
            language = "pt",
        ),
    )
    private val audio = byteArrayOf(9, 9, 9)
    private val url = "http://el/v1/speech-to-text"

    private fun respondJson(json: String) {
        server.expect(requestTo(url)).andRespond(withSuccess(json, MediaType.APPLICATION_JSON))
    }

    private fun failureFor(status: Int): TranscriptionFailedException {
        server.reset()
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.valueOf(status)).body("erro $status"))
        return assertThrows<TranscriptionFailedException> { provider.transcribe(audio) }
    }

    @Test
    fun `envia multipart com os campos e a chave`() {
        server.expect(requestTo(url))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("xi-api-key", "k"))
            .andExpect(
                content().multipartDataContains(
                    mapOf(
                        "model_id" to "scribe_v3",
                        "language_code" to "pt",
                        "diarize" to "true",
                        "num_speakers" to "2",
                        "tag_audio_events" to "false",
                    )
                )
            )
            .andRespond(withSuccess(elevenLabsJson("response-two-speakers.json"), MediaType.APPLICATION_JSON))

        provider.transcribe(audio)

        server.verify()
    }

    @Test
    fun `200 vira resultado com corpo intacto`() {
        val json = elevenLabsJson("response-two-speakers.json")
        respondJson(json)

        val result = provider.transcribe(audio)

        assertEquals(json, result.rawResponse)
        assertEquals(42.5, result.audioSeconds)
        assertEquals("por", result.language)
        assertEquals("tr-abc", result.providerTranscriptionId)
        assertEquals("scribe_v3", result.model)
    }

    @Test
    fun `sem duracao usa fim da ultima palavra`() {
        respondJson(elevenLabsJson("response-no-duration.json"))

        val result = provider.transcribe(audio)

        assertEquals(5.3, result.audioSeconds)
        assertNull(result.providerTranscriptionId)
    }

    @Test
    fun `erros de conta nao sao retentaveis`() {
        listOf(401, 402, 403).forEach { assertFalse(failureFor(it).retryable, "HTTP $it") }
    }

    @Test
    fun `4xx de requisicao nao sao retentaveis`() {
        val e400 = failureFor(400)
        assertFalse(e400.retryable)
        assertTrue(e400.message!!.contains("ElevenLabs HTTP 400"))
        assertFalse(failureFor(422).retryable)
    }

    @Test
    fun `408 429 e 5xx sao retentaveis`() {
        listOf(408, 429, 503).forEach { assertTrue(failureFor(it).retryable, "HTTP $it") }
    }

    @Test
    fun `timeout e retentavel`() {
        server.expect(requestTo(url)).andRespond(withException(SocketTimeoutException()))

        assertTrue(assertThrows<TranscriptionFailedException> { provider.transcribe(audio) }.retryable)
    }

    @Test
    fun `corpo invalido nao e retentavel`() {
        respondJson("{x")

        assertFalse(assertThrows<TranscriptionFailedException> { provider.transcribe(audio) }.retryable)
    }
}
