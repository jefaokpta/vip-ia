package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

/** Agentes fixos da plataforma (ids 1 e 2): ativados sozinhos em cada empresa e protegidos contra exclusão. */
class PlatformAgentsTest : IntegrationTest() {

    @Autowired lateinit var repository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository
    @Autowired lateinit var service: DefaultAgentsService

    private val now = Instant.parse("2026-12-21T10:00:00Z")

    private fun admin(modules: List<String> = listOf("IA")) = TestTokens.bearer("A", listOf("ROLE_COMPANY_ADMIN"), modules)
    private fun support() = TestTokens.bearer("P", listOf("ROLE_COMPANY_ADMIN", "ROLE_SAAS_SUPPORT"))
    private fun saasAdmin() = TestTokens.bearer("P", listOf("ROLE_COMPANY_ADMIN", "ROLE_SAAS_ADMIN"))

    @BeforeEach
    fun seed() {
        val sql = """INSERT INTO agent (id, name, prompt, output_type, visibility, active, kind, source_agent_id,
                     schedule_hours, schedule_days, created_at, updated_at)
                     VALUES (?, ?, 'p', 'TEXT', 'PUBLIC', TRUE, ?, ?, ?, ?, NOW(), NOW())"""
        jdbcTemplate.update(sql, 1, "Resumo", "PER_CALL", null, null, null)
        jdbcTemplate.update(sql, 2, "Assuntos", "PROACTIVE", 1, "10", "1")
    }

    private fun putAgent(id: Long, json: String, auth: String): ResultActions =
        mockMvc.perform(put("/agents/$id").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))

    private fun summary(extra: String = "") = """{"name":"Resumo novo","prompt":"novo","visibility":"PUBLIC"$extra}"""
    private fun topics(source: Long = 1, extra: String = "") =
        """{"name":"Assuntos","prompt":"novo","kind":"PROACTIVE","visibility":"PUBLIC","sourceAgentId":$source,
            "scheduleHours":[9],"scheduleDays":[1]$extra}"""

    @Test
    fun `ativa os dois agentes na primeira vez e nunca mais`() {
        service.ensure("A")
        assertEquals(CallDirection.BOTH, autoRepository.directionOf("A", 1))
        assertEquals(CallDirection.BOTH, autoRepository.directionOf("A", 2))

        autoRepository.unlink("A", 1)
        service.ensure("A")
        assertFalse(autoRepository.exists("A", 1))
        assertFalse(autoRepository.exists("B", 1))
    }

    @Test
    fun `nao mexe na direcao que a empresa ja escolheu`() {
        autoRepository.link("A", 1, CallDirection.OUTBOUND, now)
        service.ensure("A")
        assertEquals(CallDirection.OUTBOUND, autoRepository.directionOf("A", 1))
        assertTrue(autoRepository.exists("A", 2))
    }

    @Test
    fun `abrir a lista com o modulo IA ja mostra os dois ativados`() {
        mockMvc.perform(get("/agents").header("Authorization", admin()))
            .andExpect(jsonPath("$", hasSize<Any>(2)))
            .andExpect(jsonPath("$[0].autoEnabled").value(true))
            .andExpect(jsonPath("$[1].autoEnabled").value(true))
            .andExpect(jsonPath("$[0].builtIn").value(true))
            .andExpect(jsonPath("$[0].editable").value(false))
    }

    @Test
    fun `sem o modulo IA a lista nao ativa nada`() {
        mockMvc.perform(get("/agents").header("Authorization", admin(emptyList()))).andExpect(status().isOk)
        assertFalse(autoRepository.exists("A", 1))
    }

    @Test
    fun `ninguem exclui os agentes fixos`() {
        listOf(admin(), support(), saasAdmin()).forEach { auth ->
            listOf(1, 2).forEach {
                mockMvc.perform(delete("/agents/$it").header("Authorization", auth)).andExpect(status().isForbidden)
            }
        }
        assertEquals(2, repository.count())
    }

    @Test
    fun `SAAS_SUPPORT e SAAS_ADMIN editam, a empresa nao`() {
        putAgent(1, summary(), support()).andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Resumo novo")).andExpect(jsonPath("$.editable").value(true))
        putAgent(2, topics(), saasAdmin()).andExpect(status().isOk).andExpect(jsonPath("$.scheduleHours[0]").value(9))
        putAgent(1, summary(), admin()).andExpect(status().isForbidden)
    }

    @Test
    fun `agente fixo nao pode ser desativado, ficar privado, trocar de origem ou de tipo de saida`() {
        putAgent(1, summary(",\"outputType\":\"JSON\""), saasAdmin()).andExpect(status().isBadRequest)
        putAgent(1, summary(",\"active\":false"), saasAdmin()).andExpect(status().isBadRequest)
        putAgent(1, """{"name":"R","prompt":"p","visibility":"PRIVATE"}""", saasAdmin()).andExpect(status().isBadRequest)
        val other = repository.save(
            AgentEntity(name = "Outro", prompt = "p", outputType = OutputType.TEXT, visibility = AgentVisibility.PUBLIC, createdAt = now, updatedAt = now)
        )
        putAgent(2, topics(source = other.id!!), saasAdmin()).andExpect(status().isBadRequest)
    }

    @Test
    fun `SAAS_SUPPORT edita mas nao exclui outro agente da plataforma`() {
        val other = repository.save(
            AgentEntity(name = "Outro", prompt = "p", outputType = OutputType.TEXT, visibility = AgentVisibility.PUBLIC, createdAt = now, updatedAt = now)
        )
        mockMvc.perform(delete("/agents/${other.id}").header("Authorization", support())).andExpect(status().isForbidden)
        mockMvc.perform(delete("/agents/${other.id}").header("Authorization", saasAdmin())).andExpect(status().isNoContent)
    }
}
