package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.agent.AgentEntity
import br.com.vipsolutions.vipia.agent.AgentKind
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.AgentVisibility
import br.com.vipsolutions.vipia.agent.CallDirection
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.OutputType
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.time.LocalDate

class ProactiveRunControllerTest : IntegrationTest() {

    @Autowired lateinit var agentRepository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository
    @Autowired lateinit var runRepository: ProactiveRunRepository

    private val now = Instant.parse("2026-12-17T13:00:00Z")
    private val today: LocalDate = LocalDate.now(PROACTIVE_ZONE)
    private val yesterday: LocalDate = today.minusDays(1)

    private val supervisorRoles = listOf("ROLE_COMPANY_USER", "ROLE_COMPANY_SUPERVISOR")
    private fun supervisorIa(company: String = "A") = TestTokens.bearer(company, supervisorRoles, listOf("IA"))
    private fun supervisor() = TestTokens.bearer("A", supervisorRoles, listOf("PABX"))
    private fun admin() = TestTokens.bearer("A", listOf("ROLE_COMPANY_ADMIN"))

    private fun proactive(
        company: String = "A",
        name: String = "Assuntos",
        active: Boolean = true,
        visibility: AgentVisibility = AgentVisibility.PRIVATE,
    ) = agentRepository.save(
        AgentEntity(
            ownerCompanyId = company, name = name, prompt = "p", outputType = OutputType.TEXT,
            visibility = visibility, active = active, kind = AgentKind.PROACTIVE, sourceAgentId = 1,
            scheduleHours = "8", scheduleDays = "1", createdAt = now, updatedAt = now,
        )
    ).also { autoRepository.link(company, it.id!!, CallDirection.BOTH, now) }

    private fun run(
        agent: AgentEntity,
        date: LocalDate,
        hour: Int,
        status: TranscriptionStatus = TranscriptionStatus.DONE,
        text: String? = "r-$date-$hour",
        company: String = agent.ownerCompanyId!!,
    ) = runRepository.save(
        ProactiveRunEntity(
            companyId = company, agentId = agent.id!!, agentVersion = 1, runDate = date, runHour = hour,
            status = status, nextAttemptAt = now, resultText = text, sourceCount = 3, sourceTotal = 4,
            lastError = if (status == TranscriptionStatus.FAILED) "erro" else null, createdAt = now, updatedAt = now,
        )
    )

    @Test
    fun `ultima execucao de hoje vem com o fechamento do dia anterior`() {
        val a = proactive()
        run(a, today, 8)
        run(a, today, 10)
        run(a, today, 12, status = TranscriptionStatus.PENDING, text = null)
        run(a, yesterday, 18)
        run(a, yesterday, 20, status = TranscriptionStatus.FAILED, text = null)
        run(a, yesterday.minusDays(1), 18)

        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisorIa()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(1)))
            .andExpect(jsonPath("$[0].agentId").value(a.id!!))
            .andExpect(jsonPath("$[0].agentName").value("Assuntos"))
            .andExpect(jsonPath("$[0].latest.runDate").value(today.toString()))
            .andExpect(jsonPath("$[0].latest.runHour").value(10))
            .andExpect(jsonPath("$[0].latest.status").value("DONE"))
            .andExpect(jsonPath("$[0].latest.resultText").value("r-$today-10"))
            .andExpect(jsonPath("$[0].latest.sourceCount").value(3))
            .andExpect(jsonPath("$[0].latest.sourceTotal").value(4))
            .andExpect(jsonPath("$[0].previousDay.runDate").value(yesterday.toString()))
            .andExpect(jsonPath("$[0].previousDay.runHour").value(18))
    }

    @Test
    fun `sem execucao hoje mostra a ultima, sem fechamento anterior`() {
        val a = proactive()
        run(a, yesterday, 18)

        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", admin()))
            .andExpect(jsonPath("$[0].latest.runDate").value(yesterday.toString()))
            .andExpect(jsonPath("$[0].previousDay").doesNotExist())
    }

    @Test
    fun `lista so proativos ativos da empresa com execucao concluida`() {
        run(proactive(name = "B Falhou"), today, 8, status = TranscriptionStatus.FAILED, text = null)
        proactive(name = "Sem execucao")
        run(proactive(name = "Inativo", active = false), today, 8)
        run(proactive(company = "B", name = "Outra empresa"), today, 8)

        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisorIa()))
            .andExpect(jsonPath("$", hasSize<Any>(1)))
            .andExpect(jsonPath("$[0].agentName").value("B Falhou"))
            .andExpect(jsonPath("$[0].latest.status").value("FAILED"))
            .andExpect(jsonPath("$[0].latest.lastError").value("erro"))
    }

    @Test
    fun `supervisor sem modulo IA e usuario comum recebem 403`() {
        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisor())).andExpect(status().isForbidden)
        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", TestTokens.bearer("A", listOf("ROLE_COMPANY_USER"), listOf("IA"))))
            .andExpect(status().isForbidden)
        mockMvc.perform(get("/proactive-runs/latest")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `cada empresa ve so as proprias execucoes de um proativo publico`() {
        val a = proactive(visibility = AgentVisibility.PUBLIC)
        run(a, today, 8, text = "da A")
        run(a, yesterday, 18, text = "ontem da A")
        run(a, today, 7, text = "da B", company = "B")

        // B ainda não ligou o agente
        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisorIa("B")))
            .andExpect(jsonPath("$", hasSize<Any>(0)))

        autoRepository.link("B", a.id!!, CallDirection.BOTH, now)
        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisorIa("B")))
            .andExpect(jsonPath("$", hasSize<Any>(1)))
            .andExpect(jsonPath("$[0].latest.resultText").value("da B"))
            .andExpect(jsonPath("$[0].previousDay").doesNotExist())
        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisorIa()))
            .andExpect(jsonPath("$[0].latest.resultText").value("da A"))
            .andExpect(jsonPath("$[0].previousDay.resultText").value("ontem da A"))
    }

    @Test
    fun `proativo publico que virou privado some da outra empresa`() {
        val a = proactive(visibility = AgentVisibility.PUBLIC)
        autoRepository.link("B", a.id!!, CallDirection.BOTH, now)
        run(a, today, 7, company = "B")
        agentRepository.save(a.copy(visibility = AgentVisibility.PRIVATE))

        mockMvc.perform(get("/proactive-runs/latest").header("Authorization", supervisorIa("B")))
            .andExpect(jsonPath("$", hasSize<Any>(0)))
    }

    private fun daily(auth: String, from: LocalDate = yesterday.minusDays(5), to: LocalDate = today) =
        mockMvc.perform(get("/proactive-runs/daily?from=$from&to=$to").header("Authorization", auth))

    @Test
    fun `daily traz o ultimo resumo com conteudo de cada agente em cada dia do periodo`() {
        val a = proactive(name = "Assuntos")
        val b = proactive(name = "Elogios")
        run(a, today, 8)
        run(a, today, 10)
        run(a, today, 12, status = TranscriptionStatus.FAILED, text = null)
        runRepository.save(run(a, today, 11, text = null).copy(sourceCount = 0)) // sem respostas analisadas
        run(b, today, 9)
        run(a, yesterday, 18)
        run(a, yesterday.minusDays(20), 18)

        daily(supervisorIa()).andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(3)))
            .andExpect(jsonPath("$[0].agentName").value("Assuntos"))
            .andExpect(jsonPath("$[0].run.runDate").value(today.toString()))
            .andExpect(jsonPath("$[0].run.runHour").value(10))
            .andExpect(jsonPath("$[0].run.resultText").value("r-$today-10"))
            .andExpect(jsonPath("$[1].agentName").value("Elogios"))
            .andExpect(jsonPath("$[2].run.runDate").value(yesterday.toString()))
    }

    @Test
    fun `daily so traz execucoes da propria empresa e mantem historico de agente desligado`() {
        val a = proactive(visibility = AgentVisibility.PUBLIC)
        run(a, today, 8, text = "da A")
        run(a, today, 9, text = "da B", company = "B")
        autoRepository.unlink("A", a.id!!)

        daily(supervisorIa()).andExpect(jsonPath("$", hasSize<Any>(1))).andExpect(jsonPath("$[0].run.resultText").value("da A"))
        daily(supervisorIa("B")).andExpect(jsonPath("$", hasSize<Any>(1))).andExpect(jsonPath("$[0].run.resultText").value("da B"))
    }

    @Test
    fun `daily exige supervisor com modulo IA e periodo valido`() {
        daily(supervisor()).andExpect(status().isForbidden)
        daily(supervisorIa(), from = today, to = yesterday).andExpect(status().isBadRequest)
        daily(supervisorIa(), from = today.minusDays(400)).andExpect(status().isBadRequest)
        mockMvc.perform(
            options("/proactive-runs/daily").header("Origin", "http://localhost:4200").header("Access-Control-Request-Method", "GET")
        ).andExpect(header().string("Access-Control-Allow-Origin", "*"))
    }
}
