package br.com.vipsolutions.vipia.search.api

import br.com.vipsolutions.vipia.search.EmbeddingConfig
import br.com.vipsolutions.vipia.search.EmbeddingConfigRepository
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.math.BigDecimal
import java.time.Instant

class SearchControllerTest : IntegrationTest() {

    @Autowired lateinit var configRepository: EmbeddingConfigRepository

    private val supervisor = TestTokens.bearer(roles = listOf("ROLE_COMPANY_SUPERVISOR"), modules = listOf("IA"))
    private val body = """{"query":"cancelar","from":"2026-12-01","to":"2026-12-21"}"""

    private fun search(auth: String?) = mockMvc.perform(
        post("/search").contentType(MediaType.APPLICATION_JSON).content(body).apply { auth?.let { header("Authorization", it) } }
    )

    @Test
    fun `exige token e modulo IA`() {
        search(null).andExpect(status().isUnauthorized)
        search(TestTokens.bearer(roles = listOf("ROLE_COMPANY_SUPERVISOR"))).andExpect(status().isForbidden)
        search(TestTokens.bearer(roles = listOf("ROLE_COMPANY_USER"), modules = listOf("IA"))).andExpect(status().isForbidden)
        mockMvc.perform(get("/search/status").header("Authorization", TestTokens.bearer())).andExpect(status().isForbidden)
    }

    @Test
    fun `status e busca desligada`() {
        mockMvc.perform(get("/search/status").header("Authorization", supervisor))
            .andExpect(status().isOk).andExpect(jsonPath("$.enabled").value(false))
        search(supervisor).andExpect(status().isConflict)

        configRepository.save(EmbeddingConfig("m/emb", 768, BigDecimal("0.6"), BigDecimal("0.45"), BigDecimal("0.35")), Instant.now())
        mockMvc.perform(get("/search/status").header("Authorization", supervisor))
            .andExpect(jsonPath("$.enabled").value(true))
    }

    @Test
    fun `CORS liberado para o frontend`() {
        mockMvc.perform(
            options("/search").header("Origin", "http://localhost:4200").header("Access-Control-Request-Method", "POST")
        ).andExpect(status().isOk).andExpect(header().exists("Access-Control-Allow-Origin"))
    }
}
