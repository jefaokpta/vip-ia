package br.com.vipsolutions.vipia.agent.executor

import com.openai.core.JsonValue
import com.openai.core.http.Headers
import com.openai.errors.BadRequestException
import com.openai.errors.InternalServerException
import com.openai.errors.RateLimitException
import com.openai.models.completions.CompletionUsage
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.ai.chat.messages.AssistantMessage
import org.springframework.ai.chat.messages.SystemMessage
import org.springframework.ai.chat.messages.UserMessage
import org.springframework.ai.chat.metadata.ChatResponseMetadata
import org.springframework.ai.chat.metadata.DefaultUsage
import org.springframework.ai.chat.model.ChatModel
import org.springframework.ai.chat.model.ChatResponse
import org.springframework.ai.chat.model.Generation
import br.com.vipsolutions.vipia.agent.LlmPriceLimit
import org.springframework.ai.chat.prompt.Prompt
import org.springframework.ai.openai.OpenAiChatOptions
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentExecutorTest {

    private val chatModel = mockk<ChatModel>()
    private val executor = AgentExecutor(chatModel)

    private fun modelOf(prompt: Prompt) = (prompt.options as OpenAiChatOptions).model

    private fun response(text: String, cost: Any? = null): ChatResponse {
        val usage = CompletionUsage.builder()
            .promptTokens(10).completionTokens(5).totalTokens(15)
            .additionalProperties(if (cost == null) emptyMap() else mapOf("cost" to JsonValue.from(cost)))
            .build()
        return ChatResponse(
            listOf(Generation(AssistantMessage(text))),
            ChatResponseMetadata.builder().usage(DefaultUsage(10, 5, 15, usage)).build(),
        )
    }

    private fun status503() = InternalServerException.builder().statusCode(503).headers(Headers.builder().build()).build()
    private fun status400() = BadRequestException.builder().headers(Headers.builder().build()).build()
    private fun status429() = RateLimitException.builder().headers(Headers.builder().build()).build()

    @Test
    fun `envia provider max_price com os limites configurados`() {
        val captured = slot<Prompt>()
        every { chatModel.call(capture(captured)) } returns response("ok")

        executor.execute(LlmPriceLimit(BigDecimal("0.15"), BigDecimal("0.40")), "p", "t", "a", listOf("m1"))

        val extra = (captured.captured.options as OpenAiChatOptions).extraBody
        assertEquals(mapOf("provider" to mapOf("max_price" to mapOf("prompt" to BigDecimal("0.15"), "completion" to BigDecimal("0.40")))), extra)
    }

    @Test
    fun `limite so de saida envia apenas completion`() {
        val captured = slot<Prompt>()
        every { chatModel.call(capture(captured)) } returns response("ok")

        executor.execute(LlmPriceLimit(null, BigDecimal("0.40")), "p", "t", "a", listOf("m1"))

        val extra = (captured.captured.options as OpenAiChatOptions).extraBody
        assertEquals(mapOf("provider" to mapOf("max_price" to mapOf("completion" to BigDecimal("0.40")))), extra)
    }

    @Test
    fun `sem limite nao envia provider`() {
        val captured = slot<Prompt>()
        every { chatModel.call(capture(captured)) } returns response("ok")

        executor.execute(NO_LIMIT, "p", "t", "a", listOf("m1"))

        val extra = (captured.captured.options as OpenAiChatOptions).extraBody
        assertTrue(extra.isNullOrEmpty())
    }

    @Test
    fun `system prompt da plataforma em branco nao envia SystemMessage`() {
        val captured = slot<Prompt>()
        every { chatModel.call(capture(captured)) } returns response("ok")

        executor.execute(NO_LIMIT, "  ", "transcricao", "seja breve", listOf("m1"))

        val msgs = captured.captured.instructions
        assertEquals(2, msgs.size)
        assertTrue(msgs[0] is UserMessage && msgs[0].text == "transcricao")
        assertTrue(msgs[1] is UserMessage && msgs[1].text == "seja breve")
    }

    @Test
    fun `primeiro modelo responde e nao chama o segundo`() {
        val captured = slot<Prompt>()
        every { chatModel.call(capture(captured)) } returns response("resumo", 0.0012)

        val result = executor.execute(NO_LIMIT, "plataforma", "transcricao", "seja breve", listOf("m1", "m2"))

        assertEquals("resumo", result.text)
        assertEquals("m1", result.model)
        assertEquals(10, result.inputTokens)
        assertEquals(5, result.outputTokens)
        assertEquals(0, BigDecimal("0.0012").compareTo(result.cost))
        assertEquals("m1", modelOf(captured.captured))
        val msgs = captured.captured.instructions
        assertEquals(3, msgs.size)
        assertTrue(msgs[0] is SystemMessage && msgs[0].text == "plataforma")
        assertTrue(msgs[1] is UserMessage && msgs[1].text == "transcricao")
        assertTrue(msgs[2] is UserMessage && msgs[2].text == "seja breve")
        verify(exactly = 1) { chatModel.call(any<Prompt>()) }
    }

    @Test
    fun `primeiro falha com 503 e segundo responde`() {
        every { chatModel.call(match<Prompt> { modelOf(it) == "m1" }) } throws status503()
        every { chatModel.call(match<Prompt> { modelOf(it) == "m2" }) } returns response("ok")

        val result = executor.execute(NO_LIMIT, "plataforma", "t", "p", listOf("m1", "m2"))

        assertEquals("m2", result.model)
        assertEquals("ok", result.text)
    }

    @Test
    fun `resposta vazia passa ao proximo modelo`() {
        every { chatModel.call(match<Prompt> { modelOf(it) == "m1" }) } returns response("   ")
        every { chatModel.call(match<Prompt> { modelOf(it) == "m2" }) } returns response("ok")

        assertEquals("m2", executor.execute(NO_LIMIT, "plataforma", "t", "p", listOf("m1", "m2")).model)
    }

    @Test
    fun `todos falham com 400 gera excecao nao retentavel`() {
        every { chatModel.call(any<Prompt>()) } throws status400()

        val ex = assertThrows<AgentExecutionFailedException> { executor.execute(NO_LIMIT, "plataforma", "t", "p", listOf("m1", "m2")) }

        assertEquals(false, ex.retryable)
        assertTrue(ex.message!!.contains("m1: ") && ex.message!!.contains("m2: "))
    }

    @Test
    fun `todos falham com mistura 400 e 429 gera excecao retentavel`() {
        every { chatModel.call(match<Prompt> { modelOf(it) == "m1" }) } throws status400()
        every { chatModel.call(match<Prompt> { modelOf(it) == "m2" }) } throws status429()

        val ex = assertThrows<AgentExecutionFailedException> { executor.execute(NO_LIMIT, "plataforma", "t", "p", listOf("m1", "m2")) }

        assertEquals(true, ex.retryable)
    }

    @Test
    fun `lista vazia gera excecao retentavel Nenhum modelo LLM ativo`() {
        val ex = assertThrows<AgentExecutionFailedException> { executor.execute(NO_LIMIT, "plataforma", "t", "p", emptyList()) }

        assertEquals("Nenhum modelo LLM ativo", ex.message)
        assertEquals(true, ex.retryable)
    }

    @Test
    fun `OpenRouterCost le usage cost e devolve null quando ausente`() {
        assertEquals(0, BigDecimal("0.0034").compareTo(OpenRouterCost.from(response("x", 0.0034))))
        assertNull(OpenRouterCost.from(response("x")))
        assertNull(OpenRouterCost.from(ChatResponse(listOf(Generation(AssistantMessage("x"))))))
    }

    private companion object {
        val NO_LIMIT = LlmPriceLimit(null, null)
    }
}
