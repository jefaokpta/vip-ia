package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.agent.AgentEntity
import br.com.vipsolutions.vipia.agent.AgentKind
import br.com.vipsolutions.vipia.agent.AgentProperties
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.AgentRunEntity
import br.com.vipsolutions.vipia.agent.AgentRunRepository
import br.com.vipsolutions.vipia.agent.AgentRunTrigger
import br.com.vipsolutions.vipia.agent.AgentVisibility
import br.com.vipsolutions.vipia.agent.CallDirection
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.LlmModelEntity
import br.com.vipsolutions.vipia.agent.LlmModelRepository
import br.com.vipsolutions.vipia.agent.LlmPriceLimitRepository
import br.com.vipsolutions.vipia.agent.OutputType
import br.com.vipsolutions.vipia.agent.PlatformPromptRepository
import br.com.vipsolutions.vipia.agent.executor.AgentExecutionResult
import br.com.vipsolutions.vipia.agent.executor.AgentExecutor
import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import br.com.vipsolutions.vipia.usage.UsageRecordRepository
import br.com.vipsolutions.vipia.usage.UsageType
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ProactiveRunTest : IntegrationTest() {

    @Autowired lateinit var agentRepository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository
    @Autowired lateinit var agentRunRepository: AgentRunRepository
    @Autowired lateinit var runRepository: ProactiveRunRepository
    @Autowired lateinit var sourceRepository: ProactiveSourceRepository
    @Autowired lateinit var transcriptionRepository: TranscriptionRepository
    @Autowired lateinit var modelRepository: LlmModelRepository
    @Autowired lateinit var platformPromptRepository: PlatformPromptRepository
    @Autowired lateinit var priceLimitRepository: LlmPriceLimitRepository
    @Autowired lateinit var completionService: ProactiveRunCompletionService
    @Autowired lateinit var usageRepository: UsageRecordRepository
    @Autowired lateinit var properties: AgentProperties

    /** Quinta-feira 17/12/2026, 10:05 em Brasília (UTC-3). */
    private val now = Instant.parse("2026-12-17T13:05:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val today = LocalDate.parse("2026-12-17")
    private val executor = mockk<AgentExecutor>()
    private val okResult = AgentExecutionResult("Assuntos: entrega", "vendor/model-a", 500, 80, BigDecimal("0.0012"))

    private fun enqueuer() = ProactiveRunEnqueuer(agentRepository, autoRepository, runRepository, clock)

    private fun processor(props: AgentProperties = properties) = ProactiveRunProcessor(
        runRepository, agentRepository, autoRepository, sourceRepository, modelRepository, executor,
        platformPromptRepository, priceLimitRepository, completionService, props, clock,
    )

    @BeforeEach
    fun setUp() {
        modelRepository.save(LlmModelEntity(model = "vendor/model-a", priority = 1, updatedAt = now))
        platformPromptRepository.save("Prompt proativo", now, PlatformPromptRepository.PROACTIVE)
        platformPromptRepository.save("Prompt por chamada", now)
    }

    private fun source(
        company: String? = "100023",
        active: Boolean = true,
        visibility: AgentVisibility = AgentVisibility.PRIVATE,
    ) = agentRepository.save(
        AgentEntity(
            ownerCompanyId = company, name = "Resumo", prompt = "Resuma", outputType = OutputType.TEXT,
            visibility = visibility, active = active, createdAt = now, updatedAt = now,
        )
    )

    private fun proactive(
        sourceId: Long,
        hours: String = "8,10",
        days: String = "4",
        active: Boolean = true,
        visibility: AgentVisibility = AgentVisibility.PRIVATE,
    ) =
        agentRepository.save(
            AgentEntity(
                ownerCompanyId = "100023", name = "Assuntos", prompt = "Quais os assuntos?", outputType = OutputType.TEXT,
                visibility = visibility, active = active, kind = AgentKind.PROACTIVE, version = 3,
                sourceAgentId = sourceId, scheduleHours = hours, scheduleDays = days, createdAt = now, updatedAt = now,
            )
        ).also { autoRepository.link("100023", it.id!!, CallDirection.BOTH, now) }

    private var recordSeq = 0

    /** Resposta do agente de origem numa chamada iniciada em `callStart`. */
    private fun answer(
        sourceId: Long,
        callStart: String,
        text: String,
        company: String = "100023",
        status: TranscriptionStatus = TranscriptionStatus.DONE,
    ) {
        val t = transcriptionRepository.save(
            Fixtures.task(companyId = company, recordName = "rec-${recordSeq++}", callStartTime = Instant.parse(callStart))
        )
        agentRunRepository.save(
            AgentRunEntity(
                companyId = company, agentId = sourceId, agentVersion = 1, transcriptionId = t.id!!,
                trigger = AgentRunTrigger.AUTO, status = status, nextAttemptAt = now,
                resultText = if (status == TranscriptionStatus.DONE) text else null, createdAt = now, updatedAt = now,
            )
        )
    }

    private fun onlyRun() = runRepository.findAll().single()

    @Test
    fun `agendador cria uma execucao por hora marcada, idempotente`() {
        val p = proactive(source().id!!)

        assertEquals(1, enqueuer().enqueueDue())
        assertEquals(0, enqueuer().enqueueDue())

        val run = onlyRun()
        assertEquals(p.id, run.agentId)
        assertEquals("100023", run.companyId)
        assertEquals(today, run.runDate)
        assertEquals(10, run.runHour)
        assertEquals(3, run.agentVersion)
        assertEquals(TranscriptionStatus.PENDING, run.status)
    }

    @Test
    fun `agendador ignora hora ou dia nao marcados e agente inativo`() {
        val src = source().id!!
        proactive(src, hours = "9")
        proactive(src, days = "1,2,3,5")
        proactive(src, active = false)

        assertEquals(0, enqueuer().enqueueDue())
    }

    @Test
    fun `processa com prompt proativo, respostas do dia ate a hora da execucao e registra consumo`() {
        val src = source().id!!
        val p = proactive(src)
        answer(src, "2026-12-17T12:00:00Z", "Cliente quer entrega")        // 09:00 BRT: entra
        answer(src, "2026-12-17T11:30:00Z", "Cliente reclama de atraso")   // 08:30 BRT: entra
        answer(src, "2026-12-17T02:00:00Z", "Ontem")                       // 23:00 de ontem: fora
        answer(src, "2026-12-17T13:30:00Z", "Depois das 10h")              // 10:30 BRT: fora
        answer(src, "2026-12-17T12:10:00Z", "Falhou", status = TranscriptionStatus.FAILED)
        answer(src, "2026-12-17T12:20:00Z", "Outra empresa", company = "999")
        enqueuer().enqueueDue()
        val system = slot<String>()
        val content = slot<String>()
        every { executor.execute(any(), capture(system), capture(content), "Quais os assuntos?", listOf("vendor/model-a")) } returns okResult

        processor().processDueTasks()

        assertEquals("Prompt proativo", system.captured)
        assertEquals(
            "Chamada 09:00 — Cliente quer entrega\n\nChamada 08:30 — Cliente reclama de atraso",
            content.captured,
        )
        val run = onlyRun()
        assertEquals(TranscriptionStatus.DONE, run.status)
        assertEquals("Assuntos: entrega", run.resultText)
        assertEquals(2, run.sourceCount)
        assertEquals(2, run.sourceTotal)
        assertEquals("vendor/model-a", run.modelUsed)
        assertEquals("Prompt proativo\n\nQuais os assuntos?", run.promptSnapshot)
        val usage = usageRepository.findAll().single()
        assertEquals(UsageType.PROACTIVE_RUN, usage.usageType)
        assertEquals(run.id, usage.referenceId)
        assertEquals(p.ownerCompanyId, usage.companyId)
    }

    @Test
    fun `sem respostas no dia conclui sem chamar o LLM`() {
        proactive(source().id!!)
        enqueuer().enqueueDue()

        processor().processDueTasks()

        val run = onlyRun()
        assertEquals(TranscriptionStatus.DONE, run.status)
        assertEquals(0, run.sourceCount)
        assertEquals(0, run.sourceTotal)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `limite de respostas envia as mais recentes e guarda o total`() {
        val src = source().id!!
        proactive(src)
        answer(src, "2026-12-17T11:00:00Z", "A")
        answer(src, "2026-12-17T12:00:00Z", "B")
        answer(src, "2026-12-17T12:30:00Z", "C")
        enqueuer().enqueueDue()
        val content = slot<String>()
        every { executor.execute(any(), any(), capture(content), any(), any()) } returns okResult

        processor(properties.copy(proactiveMaxAnswers = 2)).processDueTasks()

        assertEquals("Chamada 09:30 — C\n\nChamada 09:00 — B", content.captured)
        assertEquals(2, onlyRun().sourceCount)
        assertEquals(3, onlyRun().sourceTotal)
    }

    @Test
    fun `origem inativa ou invisivel falha sem chamar o LLM`() {
        val inativa = source(active = false).id!!
        proactive(inativa)
        enqueuer().enqueueDue()

        processor().processDueTasks()

        val run = onlyRun()
        assertEquals(TranscriptionStatus.FAILED, run.status)
        assertTrue(run.lastError!!.contains("origem"))
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `proativo publico roda uma vez por empresa que ligou, com as chamadas e o custo dela`() {
        val src = source(visibility = AgentVisibility.PUBLIC).id!!
        val p = proactive(src, visibility = AgentVisibility.PUBLIC)
        autoRepository.link("999", p.id!!, CallDirection.BOTH, now)
        answer(src, "2026-12-17T12:00:00Z", "Da dona")
        answer(src, "2026-12-17T12:00:00Z", "Da outra", company = "999")
        val contents = java.util.Collections.synchronizedList(mutableListOf<String>())
        every { executor.execute(any(), any(), capture(contents), any(), any()) } returns okResult

        assertEquals(2, enqueuer().enqueueDue())
        assertEquals(0, enqueuer().enqueueDue())
        processor().processDueTasks()

        assertEquals(setOf("100023", "999"), runRepository.findAll().map { it.companyId }.toSet())
        assertEquals(setOf("Chamada 09:00 — Da dona", "Chamada 09:00 — Da outra"), contents.toSet())
        assertEquals(setOf("100023", "999"), usageRepository.findAll().map { it.companyId }.toSet())
    }

    @Test
    fun `agendador ignora empresa que desligou ou que nao ve mais o agente`() {
        val p = proactive(source().id!!)
        autoRepository.link("999", p.id!!, CallDirection.BOTH, now) // privado de outra empresa
        autoRepository.unlink("100023", p.id!!)

        assertEquals(0, enqueuer().enqueueDue())
    }

    @Test
    fun `execucao na fila falha se a empresa desligou o proativo`() {
        val p = proactive(source().id!!)
        enqueuer().enqueueDue()
        autoRepository.unlink("100023", p.id!!)

        processor().processDueTasks()

        assertEquals(TranscriptionStatus.FAILED, onlyRun().status)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }
}
