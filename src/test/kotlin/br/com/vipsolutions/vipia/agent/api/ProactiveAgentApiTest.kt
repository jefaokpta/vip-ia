package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.AgentEntity
import br.com.vipsolutions.vipia.agent.AgentKind
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.AgentVisibility
import br.com.vipsolutions.vipia.agent.CallDirection
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.OutputType
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

class ProactiveAgentApiTest : IntegrationTest() {

    @Autowired lateinit var repository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository

    private val now = Instant.parse("2026-12-17T10:00:00Z")

    private fun admin(companyId: String = "A") = TestTokens.bearer(companyId, listOf("ROLE_COMPANY_ADMIN"))
    private fun saasAdmin() = TestTokens.bearer("A", listOf("ROLE_COMPANY_ADMIN", "ROLE_SAAS_ADMIN"))

    private fun source(
        owner: String? = "A",
        visibility: AgentVisibility = AgentVisibility.PRIVATE,
        kind: AgentKind = AgentKind.PER_CALL,
    ) = repository.save(
        AgentEntity(
            ownerCompanyId = owner, name = "Resumo", prompt = "Resuma", outputType = OutputType.TEXT,
            visibility = visibility, kind = kind, createdAt = now, updatedAt = now,
        )
    )

    private fun proactive(sourceId: Long, hours: String = "[8,10,12]", days: String = "[1,2,3,4,5]", extra: String = "") =
        """{"name":"Assuntos","prompt":"Quais os assuntos mais falados?","kind":"PROACTIVE",
           "sourceAgentId":$sourceId,"scheduleHours":$hours,"scheduleDays":$days$extra}"""

    private fun postAgent(json: String, auth: String = admin(), query: String = ""): ResultActions =
        mockMvc.perform(post("/agents$query").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))

    private fun putAgent(id: Long, json: String, auth: String = admin()): ResultActions =
        mockMvc.perform(put("/agents/$id").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))

    @Test
    fun `cria agente proativo privado com origem, horas e dias`() {
        val src = source()
        postAgent(proactive(src.id!!, extra = ""","outputType":"JSON""""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.kind").value("PROACTIVE"))
            .andExpect(jsonPath("$.sourceAgentId").value(src.id!!))
            .andExpect(jsonPath("$.scheduleHours[0]").value(8))
            .andExpect(jsonPath("$.scheduleHours[2]").value(12))
            .andExpect(jsonPath("$.scheduleDays[4]").value(5))
            .andExpect(jsonPath("$.visibility").value("PRIVATE"))
            .andExpect(jsonPath("$.outputType").value("TEXT"))
        val saved = repository.findAll().single { it.kind == AgentKind.PROACTIVE }
        assertEquals("8,10,12", saved.scheduleHours)
        assertEquals("1,2,3,4,5", saved.scheduleDays)
    }

    @Test
    fun `origem pode ser agente publico de outra empresa ou da plataforma`() {
        postAgent(proactive(source(owner = "B", visibility = AgentVisibility.PUBLIC).id!!)).andExpect(status().isOk)
        postAgent(proactive(source(owner = null).id!!)).andExpect(status().isOk)
    }

    @Test
    fun `origem invisivel, inexistente ou proativa retorna 400`() {
        postAgent(proactive(source(owner = "B").id!!)).andExpect(status().isBadRequest)
        postAgent(proactive(999_999)).andExpect(status().isBadRequest)
        postAgent(proactive(source(kind = AgentKind.PROACTIVE).id!!)).andExpect(status().isBadRequest)
        postAgent("""{"name":"X","prompt":"p","kind":"PROACTIVE","scheduleHours":[8],"scheduleDays":[1]}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `horas fora de 1 a 23, dias fora de 1 a 7 ou vazios retornam 400`() {
        val id = source().id!!
        postAgent(proactive(id, hours = "[0]")).andExpect(status().isBadRequest)
        postAgent(proactive(id, hours = "[24]")).andExpect(status().isBadRequest)
        postAgent(proactive(id, hours = "[]")).andExpect(status().isBadRequest)
        postAgent(proactive(id, days = "[8]")).andExpect(status().isBadRequest)
        postAgent(proactive(id, days = "[]")).andExpect(status().isBadRequest)
    }

    @Test
    fun `proativo de plataforma nao e permitido`() {
        postAgent(proactive(source().id!!), auth = saasAdmin(), query = "?platform=true").andExpect(status().isBadRequest)
    }

    @Test
    fun `proativo novo nasce ligado na empresa dona e startAuto false cria desligado`() {
        val src = source().id!!
        postAgent(proactive(src)).andExpect(jsonPath("$.autoEnabled").value(true))
        postAgent(proactive(src, extra = ",\"startAuto\":false"))
            .andExpect(status().isOk).andExpect(jsonPath("$.autoEnabled").value(false))
    }

    @Test
    fun `proativo publico exige origem publica ou da plataforma`() {
        val public = ",\"visibility\":\"PUBLIC\""
        postAgent(proactive(source().id!!, extra = public)).andExpect(status().isBadRequest)
        postAgent(proactive(source(visibility = AgentVisibility.PUBLIC).id!!, extra = public))
            .andExpect(status().isOk).andExpect(jsonPath("$.visibility").value("PUBLIC"))
        postAgent(proactive(source(owner = null).id!!, extra = public))
            .andExpect(status().isOk).andExpect(jsonPath("$.visibility").value("PUBLIC"))
    }

    @Test
    fun `outra empresa liga e desliga proativo publico, sempre em BOTH`() {
        val src = source(visibility = AgentVisibility.PUBLIC)
        val id = postAgentId(proactive(src.id!!, extra = ",\"visibility\":\"PUBLIC\""))
        mockMvc.perform(
            put("/agents/$id/auto").header("Authorization", admin("B"))
                .contentType(MediaType.APPLICATION_JSON).content("""{"direction":"INBOUND"}""")
        ).andExpect(status().isNoContent)
        assertEquals(CallDirection.BOTH, autoRepository.directionOf("B", id))

        mockMvc.perform(delete("/agents/$id/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)
        assertFalse(autoRepository.exists("B", id))
        assertEquals(CallDirection.BOTH, autoRepository.directionOf("A", id))
    }

    @Test
    fun `nao liga proativo cuja origem deixou de ser visivel a empresa`() {
        val src = source(visibility = AgentVisibility.PUBLIC)
        val id = postAgentId(proactive(src.id!!, extra = ",\"visibility\":\"PUBLIC\""))
        repository.save(src.copy(visibility = AgentVisibility.PRIVATE))
        mockMvc.perform(put("/agents/$id/auto").header("Authorization", admin("B"))).andExpect(status().isBadRequest)
    }

    @Test
    fun `mudar o tipo desfaz os vinculos de todas as empresas`() {
        // sem isso, um proativo que virasse por chamada passaria a rodar em toda chamada de quem o ligou
        val src = source(visibility = AgentVisibility.PUBLIC)
        val id = postAgentId(proactive(src.id!!, extra = ",\"visibility\":\"PUBLIC\""))
        mockMvc.perform(put("/agents/$id/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)

        putAgent(id, """{"name":"Assuntos","prompt":"p","kind":"PER_CALL","visibility":"PUBLIC"}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.autoEnabled").value(false))
        assertFalse(autoRepository.exists("B", id))

        mockMvc.perform(put("/agents/$id/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)
        putAgent(id, proactive(src.id!!, extra = ",\"visibility\":\"PUBLIC\""))
            .andExpect(status().isOk).andExpect(jsonPath("$.autoEnabled").value(true))
        assertFalse(autoRepository.exists("B", id))
    }

    @Test
    fun `editar sem mudar o tipo nao religa proativo desligado`() {
        val src = source().id!!
        val id = postAgentId(proactive(src))
        mockMvc.perform(delete("/agents/$id/auto").header("Authorization", admin())).andExpect(status().isNoContent)
        putAgent(id, proactive(src, hours = "[9]")).andExpect(status().isOk).andExpect(jsonPath("$.autoEnabled").value(false))
    }

    @Test
    fun `nao muda o tipo de agente que e origem de proativo ativo`() {
        val src = source()
        postAgent(proactive(src.id!!)).andExpect(status().isOk)
        putAgent(src.id!!, proactive(source().id!!)).andExpect(status().isBadRequest)
    }

    @Test
    fun `agente por chamada ignora campos de agendamento e proativo vira por chamada limpando agenda`() {
        val id = postAgentId(proactive(source().id!!))
        putAgent(id, """{"name":"Assuntos","prompt":"Quais os assuntos?","kind":"PER_CALL"}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.kind").value("PER_CALL"))
            .andExpect(jsonPath("$.sourceAgentId").doesNotExist())
            .andExpect(jsonPath("$.scheduleHours").isEmpty)
        val saved = repository.findById(id).get()
        assertEquals(null, saved.scheduleHours)
        assertEquals(2, saved.version)
    }

    private fun postAgentId(json: String): Long {
        val body = postAgent(json).andExpect(status().isOk).andReturn().response.contentAsString
        return Regex("\"id\":(\\d+)").find(body)!!.groupValues[1].toLong()
    }
}
