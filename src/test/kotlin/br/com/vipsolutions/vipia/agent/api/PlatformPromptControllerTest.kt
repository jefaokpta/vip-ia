package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.PlatformPromptRepository
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class PlatformPromptControllerTest : IntegrationTest() {

    @Autowired lateinit var repository: PlatformPromptRepository

    private fun support() = TestTokens.bearer(roles = listOf("ROLE_SAAS_SUPPORT"))

    private fun putPrompt(json: String, auth: String? = support()) =
        mockMvc.perform(
            put("/internal/platform-prompt").contentType(MediaType.APPLICATION_JSON).content(json)
                .also { if (auth != null) it.header("Authorization", auth) }
        )

    @Test
    fun `SAAS_SUPPORT grava e le o system prompt`() {
        putPrompt("""{"content":"Responda sempre em português do Brasil."}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content").value("Responda sempre em português do Brasil."))

        mockMvc.perform(get("/internal/platform-prompt").header("Authorization", support()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content").value("Responda sempre em português do Brasil."))
        assertEquals("Responda sempre em português do Brasil.", repository.current())
    }

    @Test
    fun `conteudo em branco e aceito e desliga o prefixo`() {
        putPrompt("""{"content":"  "}""").andExpect(status().isOk)
        assertEquals("", repository.current())
    }

    @Test
    fun `conteudo acima de 10000 caracteres retorna 400`() {
        putPrompt("""{"content":"${"a".repeat(10_001)}"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `COMPANY_ADMIN recebe 403`() {
        val auth = TestTokens.bearer(roles = listOf("ROLE_COMPANY_ADMIN"))
        mockMvc.perform(get("/internal/platform-prompt").header("Authorization", auth)).andExpect(status().isForbidden)
        putPrompt("""{"content":"x"}""", auth).andExpect(status().isForbidden)
    }

    @Test
    fun `sem token retorna 401`() {
        mockMvc.perform(get("/internal/platform-prompt")).andExpect(status().isUnauthorized)
        putPrompt("""{"content":"x"}""", auth = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `preflight CORS liberado para platform-prompt e llm-models`() {
        listOf("/internal/platform-prompt", "/internal/platform-prompt/proactive", "/internal/platform-prompt/speakers", "/internal/llm-models").forEach { path ->
            mockMvc.perform(
                options(path)
                    .header("Origin", "http://localhost:4200")
                    .header("Access-Control-Request-Method", "PUT")
            )
                .andExpect(status().isOk)
                .andExpect(header().string("Access-Control-Allow-Origin", "*"))
        }
    }

    @Test
    fun `prompt dos proativos e independente do prompt por chamada`() {
        repository.save("Prompt por chamada", java.time.Instant.parse("2026-12-17T10:00:00Z"))
        mockMvc.perform(
            put("/internal/platform-prompt/proactive").header("Authorization", support())
                .contentType(MediaType.APPLICATION_JSON).content("""{"content":"  Prompt proativo  "}""")
        ).andExpect(status().isOk).andExpect(jsonPath("$.content").value("Prompt proativo"))

        mockMvc.perform(get("/internal/platform-prompt/proactive").header("Authorization", support()))
            .andExpect(jsonPath("$.content").value("Prompt proativo"))
        assertEquals("Prompt por chamada", repository.current())
        assertEquals("Prompt proativo", repository.current(PlatformPromptRepository.PROACTIVE))
        mockMvc.perform(
            get("/internal/platform-prompt/proactive").header("Authorization", TestTokens.bearer(roles = listOf("ROLE_COMPANY_ADMIN")))
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `prompt de identificacao dos locutores le e grava a linha 3`() {
        mockMvc.perform(
            put("/internal/platform-prompt/speakers").header("Authorization", support())
                .contentType(MediaType.APPLICATION_JSON).content("""{"content":"Identifique"}""")
        ).andExpect(status().isOk)
        mockMvc.perform(get("/internal/platform-prompt/speakers").header("Authorization", support()))
            .andExpect(jsonPath("$.content").value("Identifique"))
        assertEquals("Identifique", repository.current(PlatformPromptRepository.SPEAKERS))
    }
}
