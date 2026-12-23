package br.com.vipsolutions.vipia.alert

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.test.web.client.ExpectedCount.never
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient

class TelegramNotifierTest {

    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()

    private fun notifier(token: String, chatId: String = "-100123") =
        TelegramNotifier(TelegramProperties(token, chatId, "http://tg"), builder)

    @Test
    fun `envia a mensagem para o chat configurado`() {
        val notifier = notifier("abc:123")
        server.expect(requestTo("http://tg/botabc:123/sendMessage")).andExpect(method(HttpMethod.POST))
            .andExpect(content().json("""{"chat_id":"-100123","text":"Saldo baixo"}"""))
            .andRespond(withSuccess())
        assertTrue(notifier.send("Saldo baixo"))
        server.verify()
    }

    @Test
    fun `sem token ou sem chat nao envia nada`() {
        server.expect(never(), requestTo("http://tg/bot/sendMessage"))
        assertFalse(notifier("").send("x"))
        assertFalse(notifier("abc:123", chatId = "").send("x"))
        server.verify()
    }

    @Test
    fun `falha do telegram nao propaga`() {
        val notifier = notifier("abc:123")
        server.expect(requestTo("http://tg/botabc:123/sendMessage")).andRespond(withStatus(HttpStatus.BAD_REQUEST))
        assertFalse(notifier.send("x"))
    }
}
