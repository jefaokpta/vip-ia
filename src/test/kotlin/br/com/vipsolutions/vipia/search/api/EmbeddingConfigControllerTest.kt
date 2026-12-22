package br.com.vipsolutions.vipia.search.api

import br.com.vipsolutions.vipia.search.EmbeddingConfigRepository
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class EmbeddingConfigControllerTest : IntegrationTest() {

    @Autowired lateinit var repository: EmbeddingConfigRepository

    private fun saas(role: String = "ROLE_SAAS_SUPPORT") = TestTokens.bearer(roles = listOf(role))

    private fun body(model: String?, dims: Int = 768, high: Double = 0.6, medium: Double = 0.45, low: Double = 0.35, confirm: Boolean = false) =
        """{"model":${model?.let { "\"$it\"" }},"dims":$dims,"bandHigh":$high,"bandMedium":$medium,"bandLow":$low,"confirmModelChange":$confirm}"""

    private fun putConfig(json: String, auth: String = saas()) =
        mockMvc.perform(put("/internal/embedding-config").contentType(MediaType.APPLICATION_JSON).content(json).header("Authorization", auth))

    @Test
    fun `comeca desligada, sem modelo`() {
        mockMvc.perform(get("/internal/embedding-config").header("Authorization", saas()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.model").doesNotExist())
            .andExpect(jsonPath("$.dims").value(768))
    }

    @Test
    fun `SAAS grava, supervisor e admin de empresa nao podem`() {
        putConfig(body("m/emb"), saas("ROLE_SAAS_ADMIN")).andExpect(status().isOk).andExpect(jsonPath("$.model").value("m/emb"))
        assertEquals("m/emb", repository.current().model)
        putConfig(body("m/x"), TestTokens.bearer(roles = listOf("ROLE_COMPANY_ADMIN"), modules = listOf("IA")))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `valida dimensoes e ordem das faixas`() {
        putConfig(body("m", dims = 100)).andExpect(status().isBadRequest)
        putConfig(body("m", dims = 2048)).andExpect(status().isBadRequest)
        putConfig(body("m", high = 0.4, medium = 0.45)).andExpect(status().isBadRequest)
        putConfig(body("m", low = 0.0)).andExpect(status().isBadRequest)
        putConfig(body("m", high = 1.2)).andExpect(status().isBadRequest)
    }

    @Test
    fun `trocar o modelo ou as dimensoes exige confirmacao, ajustar faixas nao`() {
        putConfig(body("m/a")).andExpect(status().isOk)
        putConfig(body("m/b")).andExpect(status().isConflict)
        putConfig(body("m/a", dims = 512)).andExpect(status().isConflict)
        putConfig(body("m/a", high = 0.7)).andExpect(status().isOk)
        putConfig(body("m/b", confirm = true)).andExpect(status().isOk)
        assertEquals("m/b", repository.current().model)
        putConfig(body(null)).andExpect(status().isOk) // desligar não pede confirmação
    }

    @Test
    fun `CORS liberado`() {
        mockMvc.perform(
            options("/internal/embedding-config").header("Origin", "http://localhost:4200").header("Access-Control-Request-Method", "PUT")
        ).andExpect(header().string("Access-Control-Allow-Origin", "*"))
    }
}
