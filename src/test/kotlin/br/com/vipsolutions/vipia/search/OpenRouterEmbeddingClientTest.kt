package br.com.vipsolutions.vipia.search

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.net.SocketTimeoutException

class OpenRouterEmbeddingClientTest {

    private val builder = RestClient.builder().baseUrl("http://or/v1")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val client = OpenRouterEmbeddingClient(builder, JsonMapper.builder().build())

    @Test
    fun `envia modelo, dimensoes e textos e devolve os vetores na ordem do indice`() {
        server.expect(requestTo("http://or/v1/embeddings")).andExpect(method(HttpMethod.POST))
            .andExpect(content().json("""{"model":"m/emb","input":["a","b"],"dimensions":2,"encoding_format":"float"}"""))
            .andRespond(
                withSuccess(
                    """{"data":[{"index":1,"embedding":[0.3,0.4]},{"index":0,"embedding":[0.1,0.2]}],
                       "usage":{"prompt_tokens":7,"total_tokens":7,"cost":0.0000014}}""",
                    MediaType.APPLICATION_JSON,
                )
            )
        val result = client.embed(listOf("a", "b"), "m/emb", 2)
        assertEquals(listOf(0.1f, 0.2f), result.vectors[0].toList())
        assertEquals(listOf(0.3f, 0.4f), result.vectors[1].toList())
        assertEquals(7, result.inputTokens)
        assertEquals(BigDecimal("0.0000014"), result.cost)
        server.verify()
    }

    @Test
    fun `dimensao diferente da pedida falha sem nova tentativa`() {
        server.expect(requestTo("http://or/v1/embeddings"))
            .andRespond(withSuccess("""{"data":[{"index":0,"embedding":[0.1,0.2,0.3]}]}""", MediaType.APPLICATION_JSON))
        val e = assertThrows<EmbeddingFailedException> { client.embed(listOf("a"), "m/emb", 2) }
        assertFalse(e.retryable)
    }

    @Test
    fun `429, 5xx e timeout podem ser tentados de novo, 400 nao`() {
        listOf(HttpStatus.TOO_MANY_REQUESTS to true, HttpStatus.BAD_GATEWAY to true, HttpStatus.BAD_REQUEST to false)
            .forEach { (status, retryable) ->
                server.reset()
                server.expect(requestTo("http://or/v1/embeddings")).andRespond(withStatus(status).body("{}"))
                assertEquals(retryable, assertThrows<EmbeddingFailedException> { client.embed(listOf("a"), "m", 2) }.retryable)
            }
        server.reset()
        server.expect(requestTo("http://or/v1/embeddings")).andRespond(withException(SocketTimeoutException("lento")))
        assertTrue(assertThrows<EmbeddingFailedException> { client.embed(listOf("a"), "m", 2) }.retryable)
    }
}
