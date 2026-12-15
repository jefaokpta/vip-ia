package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.LlmModelEntity
import br.com.vipsolutions.vipia.agent.LlmModelRepository
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

class LlmModelControllerTest : IntegrationTest() {

    @Autowired lateinit var repository: LlmModelRepository

    private fun support() = TestTokens.bearer(roles = listOf("ROLE_SAAS_SUPPORT"))

    private fun putModels(json: String, auth: String = support()) =
        mockMvc.perform(put("/internal/llm-models").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))

    @Test
    fun `SAAS_SUPPORT substitui lista e GET devolve em ordem`() {
        putModels("""[{"model":"a/old"}]""").andExpect(status().isOk)

        putModels("""[{"model":"openai/gpt-4o-mini"},{"model":"google/gemini-flash"}]""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))

        mockMvc.perform(get("/internal/llm-models").header("Authorization", support()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))
            .andExpect(jsonPath("$[0].model").value("openai/gpt-4o-mini"))
            .andExpect(jsonPath("$[0].priority").value(1))
            .andExpect(jsonPath("$[0].active").value(true))
            .andExpect(jsonPath("$[1].model").value("google/gemini-flash"))
            .andExpect(jsonPath("$[1].priority").value(2))
    }

    @Test
    fun `COMPANY_ADMIN recebe 403`() {
        val auth = TestTokens.bearer(roles = listOf("ROLE_COMPANY_ADMIN"))
        mockMvc.perform(get("/internal/llm-models").header("Authorization", auth)).andExpect(status().isForbidden)
        putModels("""[{"model":"a/b"}]""", auth).andExpect(status().isForbidden)
    }

    @Test
    fun `sem token retorna 401`() {
        mockMvc.perform(get("/internal/llm-models")).andExpect(status().isUnauthorized)
        mockMvc.perform(put("/internal/llm-models").contentType(MediaType.APPLICATION_JSON).content("""[{"model":"a/b"}]"""))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `token invalido retorna 401`() {
        mockMvc.perform(get("/internal/llm-models").header("Authorization", "Bearer token-invalido"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `SAAS_ADMIN tambem pode gerenciar os modelos`() {
        val auth = TestTokens.bearer(roles = listOf("ROLE_SAAS_ADMIN"))
        putModels("""[{"model":"a/1"}]""", auth).andExpect(status().isOk)
        mockMvc.perform(get("/internal/llm-models").header("Authorization", auth))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].model").value("a/1"))
    }

    @Test
    fun `nome de modelo maior que 100 caracteres retorna 400`() {
        putModels("""[{"model":"${"a".repeat(101)}"}]""").andExpect(status().isBadRequest)
        putModels("""[{"model":"${"a".repeat(100)}"}]""").andExpect(status().isOk)
    }

    @Test
    fun `lista com 4 modelos retorna 400`() {
        putModels("""[{"model":"a/1"},{"model":"a/2"},{"model":"a/3"},{"model":"a/4"}]""").andExpect(status().isBadRequest)
    }

    @Test
    fun `lista vazia retorna 400`() {
        putModels("[]").andExpect(status().isBadRequest)
    }

    @Test
    fun `modelo em branco retorna 400`() {
        putModels("""[{"model":"  "}]""").andExpect(status().isBadRequest)
    }

    @Test
    fun `modelos duplicados retornam 400`() {
        putModels("""[{"model":"a/1"},{"model":"a/1"}]""").andExpect(status().isBadRequest)
    }

    @Test
    fun `requisicao invalida preserva a lista anterior`() {
        putModels("""[{"model":"a/1"}]""").andExpect(status().isOk)
        putModels("[]").andExpect(status().isBadRequest)
        assertEquals(listOf("a/1"), repository.findActiveOrdered().map { it.model })
    }

    @Test
    fun `findActiveOrdered exclui modelos inativos`() {
        val now = Instant.parse("2026-12-15T10:00:00Z")
        repository.save(LlmModelEntity(model = "a/ativo2", priority = 2, updatedAt = now))
        repository.save(LlmModelEntity(model = "a/inativo", priority = 3, active = false, updatedAt = now))
        repository.save(LlmModelEntity(model = "a/ativo1", priority = 1, updatedAt = now))

        assertEquals(listOf("a/ativo1", "a/ativo2"), repository.findActiveOrdered().map { it.model })
    }
}
