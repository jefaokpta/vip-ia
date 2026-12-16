package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.LlmPriceLimitRepository
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.math.BigDecimal

class LlmPriceLimitControllerTest : IntegrationTest() {

    @Autowired lateinit var repository: LlmPriceLimitRepository

    private fun support() = TestTokens.bearer(roles = listOf("ROLE_SAAS_SUPPORT"))

    private fun putLimit(json: String, auth: String? = support()) =
        mockMvc.perform(
            put("/internal/llm-price-limit").contentType(MediaType.APPLICATION_JSON).content(json)
                .also { if (auth != null) it.header("Authorization", auth) }
        )

    @Test
    fun `SAAS_SUPPORT grava e le o limite`() {
        putLimit("""{"maxPromptPrice":0.15,"maxCompletionPrice":0.40}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.maxPromptPrice").value(0.15))
            .andExpect(jsonPath("$.maxCompletionPrice").value(0.4))

        mockMvc.perform(get("/internal/llm-price-limit").header("Authorization", support()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.maxPromptPrice").value(0.15))
            .andExpect(jsonPath("$.maxCompletionPrice").value(0.4))
    }

    @Test
    fun `campos nulos removem o limite`() {
        putLimit("""{"maxPromptPrice":null,"maxCompletionPrice":null}""").andExpect(status().isOk)
        assertNull(repository.current().maxPromptPrice)
        assertNull(repository.current().maxCompletionPrice)
    }

    @Test
    fun `valor negativo retorna 400`() {
        putLimit("""{"maxPromptPrice":-0.1,"maxCompletionPrice":0.4}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `mais de 4 casas decimais retorna 400`() {
        putLimit("""{"maxPromptPrice":0.12345,"maxCompletionPrice":0.4}""").andExpect(status().isBadRequest)
        assertEquals(null, repository.current().maxPromptPrice)
    }

    @Test
    fun `COMPANY_ADMIN recebe 403 e sem token 401`() {
        val auth = TestTokens.bearer(roles = listOf("ROLE_COMPANY_ADMIN"))
        mockMvc.perform(get("/internal/llm-price-limit").header("Authorization", auth)).andExpect(status().isForbidden)
        putLimit("""{"maxPromptPrice":1,"maxCompletionPrice":1}""", auth).andExpect(status().isForbidden)
        putLimit("""{"maxPromptPrice":1,"maxCompletionPrice":1}""", auth = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `preflight CORS liberado`() {
        mockMvc.perform(
            options("/internal/llm-price-limit")
                .header("Origin", "http://localhost:4200")
                .header("Access-Control-Request-Method", "PUT")
        ).andExpect(status().isOk).andExpect(header().string("Access-Control-Allow-Origin", "*"))
    }

    @Test
    fun `limite gravado e lido com BigDecimal`() {
        putLimit("""{"maxPromptPrice":0.0700,"maxCompletionPrice":0.35}""").andExpect(status().isOk)
        assertEquals(0, BigDecimal("0.07").compareTo(repository.current().maxPromptPrice))
    }
}
