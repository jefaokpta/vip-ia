package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.AgentEntity
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.AgentVisibility
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.OutputType
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

class AgentControllerTest : IntegrationTest() {

    @Autowired lateinit var repository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository

    private val now = Instant.parse("2026-12-15T10:00:00Z")

    private fun admin(companyId: String = "A") = TestTokens.bearer(companyId, listOf("ROLE_COMPANY_ADMIN"))
    private fun saasAdmin() = TestTokens.bearer("A", listOf("ROLE_SAAS_ADMIN"))
    private fun user(companyId: String = "A") = TestTokens.bearer(companyId, listOf("ROLE_COMPANY_USER"))
    private val supervisorRoles = listOf("ROLE_COMPANY_USER", "ROLE_COMPANY_SUPERVISOR")
    private fun supervisorIa(companyId: String = "A") = TestTokens.bearer(companyId, supervisorRoles, listOf("IA"))
    private fun supervisor(companyId: String = "A") = TestTokens.bearer(companyId, supervisorRoles, listOf("PABX"))

    private fun agent(
        owner: String? = "A",
        name: String = "Agente",
        visibility: AgentVisibility = AgentVisibility.PRIVATE,
        active: Boolean = true,
    ) = repository.save(
        AgentEntity(
            ownerCompanyId = owner, name = name, prompt = "prompt", outputType = OutputType.TEXT,
            visibility = visibility, active = active, createdAt = now, updatedAt = now,
        )
    )

    private fun body(
        name: String = "Resumo",
        prompt: String = "Resuma",
        extra: String = "",
    ) = """{"name":"$name","prompt":"$prompt"$extra}"""

    private fun postAgent(json: String, auth: String = admin(), query: String = ""): ResultActions =
        mockMvc.perform(post("/agents$query").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))

    private fun putAgent(id: Long, json: String, auth: String = admin()): ResultActions =
        mockMvc.perform(put("/agents/$id").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))

    @Test
    fun `GET lista plataforma, proprios e PUBLIC de outras mas nao PRIVATE de outras`() {
        agent(owner = null, name = "plataforma", visibility = AgentVisibility.PUBLIC)
        agent(owner = "A", name = "propriaA")
        agent(owner = "B", name = "publicaB", visibility = AgentVisibility.PUBLIC)
        agent(owner = "B", name = "privadaB")

        mockMvc.perform(get("/agents").header("Authorization", admin("A")))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(3)))
            .andExpect(jsonPath("$[?(@.name=='privadaB')]", hasSize<Any>(0)))
            .andExpect(jsonPath("$[?(@.name=='plataforma')].platform").value(true))
            .andExpect(jsonPath("$[?(@.name=='propriaA')].editable").value(true))
            .andExpect(jsonPath("$[?(@.name=='publicaB')].editable").value(false))
    }

    @Test
    fun `resposta nao contem campo model nem cost`() {
        val saved = agent()
        mockMvc.perform(get("/agents/${saved.id}").header("Authorization", admin()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Agente"))
            .andExpect(jsonPath("$.model").doesNotExist())
            .andExpect(jsonPath("$.models").doesNotExist())
            .andExpect(jsonPath("$.cost").doesNotExist())
    }

    @Test
    fun `POST cria agente da empresa com version 1`() {
        postAgent(body()).andExpect(status().isOk)
            .andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.platform").value(false))
            .andExpect(jsonPath("$.editable").value(true))
        assertEquals("A", repository.findVisibleTo("A").single().ownerCompanyId)
    }

    @Test
    fun `PUT mudando prompt incrementa version`() {
        val saved = agent()
        putAgent(saved.id!!, body(name = "Agente", prompt = "outro")).andExpect(status().isOk)
            .andExpect(jsonPath("$.version").value(2))
    }

    @Test
    fun `PUT mudando saida incrementa version`() {
        val saved = agent()
        putAgent(saved.id!!, body(name = "Agente", prompt = "prompt", extra = ",\"outputType\":\"JSON\",\"outputSchema\":\"{}\""))
            .andExpect(status().isOk).andExpect(jsonPath("$.version").value(2))
    }

    @Test
    fun `PUT mudando so nome mantem version`() {
        val saved = agent()
        putAgent(saved.id!!, body(name = "Novo nome", prompt = "prompt")).andExpect(status().isOk)
            .andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.name").value("Novo nome"))
    }

    @Test
    fun `COMPANY_ADMIN nao edita agente de plataforma (403)`() {
        val platform = agent(owner = null)
        putAgent(platform.id!!, body()).andExpect(status().isForbidden)
        mockMvc.perform(delete("/agents/${platform.id}").header("Authorization", admin())).andExpect(status().isForbidden)
    }

    @Test
    fun `SAAS_ADMIN edita agente de plataforma e cria com platform=true`() {
        val platform = agent(owner = null)
        putAgent(platform.id!!, body(prompt = "novo"), saasAdmin()).andExpect(status().isOk)
            .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.platform").value(true))
        postAgent(body(name = "Nova"), saasAdmin(), "?platform=true").andExpect(status().isOk)
            .andExpect(jsonPath("$.platform").value(true))
        postAgent(body(name = "Outra"), admin(), "?platform=true").andExpect(status().isForbidden)
    }

    @Test
    fun `empresa B recebe 404 ao editar ou ligar auto em agente PRIVATE da A`() {
        val priv = agent(owner = "A")
        putAgent(priv.id!!, body(), admin("B")).andExpect(status().isNotFound)
        mockMvc.perform(delete("/agents/${priv.id}").header("Authorization", admin("B"))).andExpect(status().isNotFound)
        mockMvc.perform(put("/agents/${priv.id}/auto").header("Authorization", admin("B"))).andExpect(status().isNotFound)
        mockMvc.perform(get("/agents/${priv.id}").header("Authorization", admin("B"))).andExpect(status().isNotFound)
    }

    @Test
    fun `empresa B nao edita agente PUBLIC da A mas pode liga-lo no auto`() {
        val pub = agent(owner = "A", visibility = AgentVisibility.PUBLIC)
        putAgent(pub.id!!, body(), admin("B")).andExpect(status().isNotFound)
        mockMvc.perform(put("/agents/${pub.id}/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)
        assertTrue(autoRepository.exists("B", pub.id!!))
    }

    @Test
    fun `COMPANY_ADMIN liga e desliga auto do agente de plataforma`() {
        val platform = agent(owner = null)
        mockMvc.perform(put("/agents/${platform.id}/auto").header("Authorization", admin())).andExpect(status().isNoContent)
        mockMvc.perform(get("/agents/${platform.id}").header("Authorization", admin()))
            .andExpect(jsonPath("$.autoEnabled").value(true))
        mockMvc.perform(delete("/agents/${platform.id}/auto").header("Authorization", admin())).andExpect(status().isNoContent)
        mockMvc.perform(get("/agents/${platform.id}").header("Authorization", admin()))
            .andExpect(jsonPath("$.autoEnabled").value(false))
    }

    @Test
    fun `empresa desliga auto de agente que virou PRIVATE ou inativo`() {
        val pub = agent(owner = "A", visibility = AgentVisibility.PUBLIC)
        mockMvc.perform(put("/agents/${pub.id}/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)
        repository.save(pub.copy(visibility = AgentVisibility.PRIVATE, active = false))
        mockMvc.perform(put("/agents/${pub.id}/auto").header("Authorization", admin("B"))).andExpect(status().isNotFound)
        mockMvc.perform(delete("/agents/${pub.id}/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)
        assertFalse(autoRepository.exists("B", pub.id!!))
        mockMvc.perform(delete("/agents/${pub.id}/auto").header("Authorization", admin("B"))).andExpect(status().isNoContent)
    }

    @Test
    fun `COMPANY_USER recebe 403 no POST, PUT, DELETE e auto`() {
        val saved = agent()
        postAgent(body(), user()).andExpect(status().isForbidden)
        putAgent(saved.id!!, body(), user()).andExpect(status().isForbidden)
        mockMvc.perform(delete("/agents/${saved.id}").header("Authorization", user())).andExpect(status().isForbidden)
        mockMvc.perform(put("/agents/${saved.id}/auto").header("Authorization", user())).andExpect(status().isForbidden)
        mockMvc.perform(delete("/agents/${saved.id}/auto").header("Authorization", user())).andExpect(status().isForbidden)
    }

    @Test
    fun `DELETE apaga o agente e os vinculos do automatico de todas as empresas`() {
        val saved = agent(visibility = AgentVisibility.PUBLIC)
        val other = agent(name = "Outro")
        listOf("A", "B").forEach {
            mockMvc.perform(put("/agents/${saved.id}/auto").header("Authorization", admin(it))).andExpect(status().isNoContent)
        }
        mockMvc.perform(put("/agents/${other.id}/auto").header("Authorization", admin())).andExpect(status().isNoContent)

        mockMvc.perform(delete("/agents/${saved.id}").header("Authorization", admin())).andExpect(status().isNoContent)

        assertFalse(repository.existsById(saved.id!!))
        assertFalse(autoRepository.exists("A", saved.id!!))
        assertFalse(autoRepository.exists("B", saved.id!!))
        assertTrue(repository.existsById(other.id!!))
        assertTrue(autoRepository.exists("A", other.id!!))
        mockMvc.perform(delete("/agents/${saved.id}").header("Authorization", admin())).andExpect(status().isNotFound)
    }

    @Test
    fun `DELETE apaga tambem agente ja inativo`() {
        val saved = agent(active = false)
        mockMvc.perform(delete("/agents/${saved.id}").header("Authorization", admin())).andExpect(status().isNoContent)
        assertFalse(repository.existsById(saved.id!!))
    }

    @Test
    fun `agente inativado continua na lista do admin para ser reativado`() {
        val saved = agent()
        putAgent(saved.id!!, body(name = "Agente", prompt = "prompt", extra = ",\"active\":false"), admin()).andExpect(status().isOk)
        assertFalse(repository.findById(saved.id!!).get().active)
        mockMvc.perform(get("/agents").header("Authorization", admin()))
            .andExpect(jsonPath("$", hasSize<Any>(1))).andExpect(jsonPath("$[0].active").value(false))
        mockMvc.perform(get("/agents/${saved.id}").header("Authorization", admin()))
            .andExpect(status().isOk).andExpect(jsonPath("$.active").value(false))
        // quem não edita (supervisor, outra empresa) não vê o inativo
        mockMvc.perform(get("/agents").header("Authorization", supervisorIa())).andExpect(jsonPath("$", hasSize<Any>(0)))
        mockMvc.perform(get("/agents").header("Authorization", admin("B"))).andExpect(jsonPath("$", hasSize<Any>(0)))
        mockMvc.perform(get("/agents/${saved.id}").header("Authorization", supervisorIa())).andExpect(status().isNotFound)
        putAgent(saved.id!!, body(name = "Agente", prompt = "prompt"), admin()).andExpect(status().isOk)
            .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.version").value(1))
    }

    @Test
    fun `name ou prompt em branco retorna 400`() {
        postAgent(body(name = "  ")).andExpect(status().isBadRequest)
        postAgent(body(prompt = " ")).andExpect(status().isBadRequest)
        val saved = agent()
        putAgent(saved.id!!, body(name = " ")).andExpect(status().isBadRequest)
    }

    @Test
    fun `outputLabels ou outputSchema que nao sao JSON retornam 400`() {
        postAgent(body(extra = ",\"outputLabels\":\"nao json\"")).andExpect(status().isBadRequest)
        postAgent(body(extra = ",\"outputSchema\":\"{x\"")).andExpect(status().isBadRequest)
    }

    @Test
    fun `sem token retorna 401`() {
        mockMvc.perform(get("/agents")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/agents/1")).andExpect(status().isUnauthorized)
        mockMvc.perform(post("/agents").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isUnauthorized)
        mockMvc.perform(put("/agents/1").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isUnauthorized)
        mockMvc.perform(delete("/agents/1")).andExpect(status().isUnauthorized)
        mockMvc.perform(put("/agents/1/auto")).andExpect(status().isUnauthorized)
        mockMvc.perform(delete("/agents/1/auto")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `token invalido retorna 401`() {
        mockMvc.perform(get("/agents").header("Authorization", "Bearer token-invalido")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `auto com direcao e troca de direcao`() {
        val platform = agent(owner = null)
        val url = "/agents/${platform.id}/auto"
        mockMvc.perform(get("/agents/${platform.id}").header("Authorization", admin()))
            .andExpect(jsonPath("$.autoDirection").doesNotExist())

        mockMvc.perform(
            put(url).header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content("""{"direction":"INBOUND"}""")
        ).andExpect(status().isNoContent)
        mockMvc.perform(get("/agents").header("Authorization", admin()))
            .andExpect(jsonPath("$[0].autoEnabled").value(true))
            .andExpect(jsonPath("$[0].autoDirection").value("INBOUND"))

        mockMvc.perform(
            put(url).header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content("""{"direction":"OUTBOUND"}""")
        ).andExpect(status().isNoContent)
        mockMvc.perform(get("/agents/${platform.id}").header("Authorization", admin()))
            .andExpect(jsonPath("$.autoDirection").value("OUTBOUND"))
    }

    @Test
    fun `auto sem corpo liga para ambas as direcoes`() {
        val platform = agent(owner = null)
        mockMvc.perform(put("/agents/${platform.id}/auto").header("Authorization", admin())).andExpect(status().isNoContent)
        mockMvc.perform(get("/agents/${platform.id}").header("Authorization", admin()))
            .andExpect(jsonPath("$.autoDirection").value("BOTH"))
    }

    @Test
    fun `direcao invalida retorna 400`() {
        val platform = agent(owner = null)
        mockMvc.perform(
            put("/agents/${platform.id}/auto").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("""{"direction":"SIDEWAYS"}""")
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `supervisor com modulo IA ve agentes privados da empresa e publicos de outras`() {
        val privado = agent(owner = "A", name = "Privado")
        val publico = agent(owner = "B", name = "Publico", visibility = AgentVisibility.PUBLIC)
        agent(owner = "B", name = "Alheio")
        mockMvc.perform(get("/agents").header("Authorization", supervisorIa()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))
        mockMvc.perform(get("/agents/${privado.id}").header("Authorization", supervisorIa())).andExpect(status().isOk)
        mockMvc.perform(get("/agents/${publico.id}").header("Authorization", supervisorIa()))
            .andExpect(status().isOk).andExpect(jsonPath("$.editable").value(false))
    }

    @Test
    fun `supervisor com modulo IA nao altera agentes`() {
        val privado = agent(owner = "A")
        putAgent(privado.id!!, body(name = "X", prompt = "p"), supervisorIa()).andExpect(status().isForbidden)
        mockMvc.perform(delete("/agents/${privado.id}").header("Authorization", supervisorIa())).andExpect(status().isForbidden)
        mockMvc.perform(put("/agents/${privado.id}/auto").header("Authorization", supervisorIa())).andExpect(status().isForbidden)
    }

    @Test
    fun `sem modulo IA ou abaixo de supervisor nao le agentes`() {
        val privado = agent(owner = "A")
        mockMvc.perform(get("/agents").header("Authorization", supervisor())).andExpect(status().isForbidden)
        mockMvc.perform(get("/agents/${privado.id}").header("Authorization", supervisor())).andExpect(status().isForbidden)
        val userIa = TestTokens.bearer("A", listOf("ROLE_COMPANY_USER"), listOf("IA"))
        mockMvc.perform(get("/agents").header("Authorization", userIa)).andExpect(status().isForbidden)
    }
}
