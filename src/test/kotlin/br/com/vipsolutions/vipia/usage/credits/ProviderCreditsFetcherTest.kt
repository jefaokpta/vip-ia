package br.com.vipsolutions.vipia.usage.credits

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.Instant

class ProviderCreditsFetcherTest {

    private val orBuilder = RestClient.builder().baseUrl("http://or/v1")
    private val elBuilder = RestClient.builder().baseUrl("http://el")
    private val orServer = MockRestServiceServer.bindTo(orBuilder).build()
    private val elServer = MockRestServiceServer.bindTo(elBuilder).build()
    private val fetcher = ProviderCreditsFetcher(orBuilder, elBuilder, JsonMapper.builder().build())

    @Test
    fun `openrouter devolve saldo da conta e restante do limite da chave`() {
        orServer.expect(requestTo("http://or/v1/credits"))
            .andRespond(withSuccess("""{"data":{"total_credits":100.5,"total_usage":25.75}}""", MediaType.APPLICATION_JSON))
        orServer.expect(requestTo("http://or/v1/key"))
            .andRespond(withSuccess("""{"data":{"limit":50,"limit_remaining":49.5,"usage":0.5}}""", MediaType.APPLICATION_JSON))
        val result = fetcher.openRouter()
        assertEquals(BigDecimal("74.75"), result.balance)
        assertEquals(BigDecimal("100.5"), result.totalCredits)
        assertEquals(BigDecimal("49.5"), result.keyRemaining)
        assertEquals(BigDecimal("50"), result.keyLimit)
    }

    @Test
    fun `openrouter com chave sem limite devolve restante nulo`() {
        orServer.expect(requestTo("http://or/v1/credits"))
            .andRespond(withSuccess("""{"data":{"total_credits":10,"total_usage":1}}""", MediaType.APPLICATION_JSON))
        orServer.expect(requestTo("http://or/v1/key"))
            .andRespond(withSuccess("""{"data":{"limit":null,"limit_remaining":null}}""", MediaType.APPLICATION_JSON))
        val result = fetcher.openRouter()
        assertNull(result.keyRemaining)
        assertNull(result.keyLimit)
    }

    @Test
    fun `elevenlabs devolve creditos restantes, limite e renovacao`() {
        elServer.expect(requestTo("http://el/v1/user/subscription")).andRespond(
            withSuccess(
                """{"character_count":1000,"character_limit":10000,"next_character_count_reset_unix":1738356858}""",
                MediaType.APPLICATION_JSON,
            )
        )
        val result = fetcher.elevenLabs()
        assertEquals(BigDecimal(9000), result.remaining)
        assertEquals(BigDecimal(10000), result.limit)
        assertEquals(Instant.ofEpochSecond(1738356858), result.resetsAt)
    }

    @Test
    fun `elevenlabs sem permissao user_read vira erro com a mensagem do provedor`() {
        elServer.expect(requestTo("http://el/v1/user/subscription")).andRespond(
            withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(
                """{"detail":{"status":"missing_permissions","message":"The API key you used is missing the permission user_read to execute this operation."}}"""
            )
        )
        val e = assertThrows<CreditsUnavailableException> { fetcher.elevenLabs() }
        assertEquals("HTTP 401: The API key you used is missing the permission user_read to execute this operation.", e.message)
    }
}
