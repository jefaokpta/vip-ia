package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionCompletionService
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import br.com.vipsolutions.vipia.support.FakeTranscriptionProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class AgentRunServiceTest : IntegrationTest() {

    @Autowired lateinit var service: AgentRunService
    @Autowired lateinit var runRepository: AgentRunRepository
    @Autowired lateinit var agentRepository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository
    @Autowired lateinit var transcriptionRepository: TranscriptionRepository
    @Autowired lateinit var completionService: TranscriptionCompletionService

    private fun agent(active: Boolean = true, version: Int = 1) = agentRepository.save(
        AgentEntity(
            name = "Resumo", prompt = "Resuma", outputType = OutputType.TEXT, visibility = AgentVisibility.PRIVATE,
            version = version, active = active, createdAt = NOW, updatedAt = NOW,
        )
    )

    @Test
    fun `cria um run por agente vinculado e ativo`() {
        val a1 = agent(version = 3)
        val a2 = agent()
        autoRepository.link("100023", a1.id!!, CallDirection.BOTH, NOW)
        autoRepository.link("100023", a2.id!!, CallDirection.BOTH, NOW)

        assertEquals(2, service.enqueueAutoRuns("100023", 10, "OUTBOUND", NOW))

        val runs = runRepository.findByTranscriptionIds(listOf(10))
        assertEquals(setOf(a1.id, a2.id), runs.map { it.agentId }.toSet())
        val first = runs.first { it.agentId == a1.id }
        assertEquals(TranscriptionStatus.PENDING, first.status)
        assertEquals(AgentRunTrigger.AUTO, first.trigger)
        assertEquals(3, first.agentVersion)
        assertEquals(0, first.attempts)
        assertEquals(NOW, first.nextAttemptAt)
        assertEquals("100023", first.companyId)
    }

    @Test
    fun `empresa sem vinculo nao cria run`() {
        assertEquals(0, service.enqueueAutoRuns("100023", 10, "OUTBOUND", NOW))
        assertEquals(0, runRepository.findByTranscriptionIds(listOf(10)).size)
    }

    @Test
    fun `agente de outra empresa que virou PRIVATE nao gera run`() {
        val outro = agentRepository.save(
            AgentEntity(
                ownerCompanyId = "999", name = "Resumo", prompt = "Resuma", outputType = OutputType.TEXT,
                visibility = AgentVisibility.PRIVATE, active = true, createdAt = NOW, updatedAt = NOW,
            )
        )
        autoRepository.link("100023", outro.id!!, CallDirection.BOTH, NOW)

        assertEquals(0, service.enqueueAutoRuns("100023", 10, "OUTBOUND", NOW))
    }

    @Test
    fun `agente inativo nao gera run`() {
        val inativo = agent(active = false)
        autoRepository.link("100023", inativo.id!!, CallDirection.BOTH, NOW)

        assertEquals(0, service.enqueueAutoRuns("100023", 10, "OUTBOUND", NOW))
    }

    @Test
    fun `conclusao da transcricao cria agent_run PENDING`() {
        val a = agent()
        autoRepository.link("100023", a.id!!, CallDirection.BOTH, NOW)
        val task = transcriptionRepository.save(Fixtures.task())

        completionService.complete(task, FakeTranscriptionProvider.sampleResult())

        val run = runRepository.findByTranscriptionIds(listOf(task.id!!)).single()
        assertEquals(a.id, run.agentId)
        assertEquals(TranscriptionStatus.PENDING, run.status)
    }

    @Test
    fun `agente so de entrada nao roda em chamada de saida`() {
        val entrada = agent()
        val saida = agent()
        val ambas = agent()
        autoRepository.link("100023", entrada.id!!, CallDirection.INBOUND, NOW)
        autoRepository.link("100023", saida.id!!, CallDirection.OUTBOUND, NOW)
        autoRepository.link("100023", ambas.id!!, CallDirection.BOTH, NOW)

        assertEquals(2, service.enqueueAutoRuns("100023", 10, "OUTBOUND", NOW))
        assertEquals(setOf(saida.id, ambas.id), runRepository.findByTranscriptionIds(listOf(10)).map { it.agentId }.toSet())

        assertEquals(2, service.enqueueAutoRuns("100023", 11, "INBOUND", NOW))
        assertEquals(setOf(entrada.id, ambas.id), runRepository.findByTranscriptionIds(listOf(11)).map { it.agentId }.toSet())
    }

    @Test
    fun `conclusao da transcricao respeita a direcao da chamada`() {
        val entrada = agent()
        autoRepository.link("100023", entrada.id!!, CallDirection.INBOUND, NOW)
        val task = transcriptionRepository.save(Fixtures.task().copy(userfield = "OUTBOUND"))

        completionService.complete(task, FakeTranscriptionProvider.sampleResult())

        assertEquals(0, runRepository.findByTranscriptionIds(listOf(task.id!!)).size)
    }

    @Test
    fun `userfield em minusculas ou com espacos casa com a direcao`() {
        val entrada = agent()
        autoRepository.link("100023", entrada.id!!, CallDirection.INBOUND, NOW)

        assertEquals(1, service.enqueueAutoRuns("100023", 10, " inbound ", NOW))
    }

    @Test
    fun `link de novo troca a direcao sem duplicar o vinculo`() {
        val a = agent()
        autoRepository.link("100023", a.id!!, CallDirection.INBOUND, NOW)
        autoRepository.link("100023", a.id!!, CallDirection.OUTBOUND, NOW)

        assertEquals(CallDirection.OUTBOUND, autoRepository.directionOf("100023", a.id!!))
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM company_agent_auto", Int::class.java))
    }

    @Test
    fun `proativo ligado na empresa nao entra na fila por chamada`() {
        val proativo = agentRepository.save(agent().copy(kind = AgentKind.PROACTIVE))
        autoRepository.link("100023", proativo.id!!, CallDirection.BOTH, NOW)

        assertEquals(0, service.enqueueAutoRuns("100023", 10, "OUTBOUND", NOW))
    }
}
