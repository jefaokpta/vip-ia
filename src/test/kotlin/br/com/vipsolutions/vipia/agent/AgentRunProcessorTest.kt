package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.agent.executor.AgentExecutionFailedException
import br.com.vipsolutions.vipia.agent.executor.AgentExecutionResult
import br.com.vipsolutions.vipia.agent.executor.AgentExecutor
import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import br.com.vipsolutions.vipia.transcription.turn.TurnService
import br.com.vipsolutions.vipia.usage.UsageProvider
import br.com.vipsolutions.vipia.usage.UsageRecordRepository
import br.com.vipsolutions.vipia.usage.UsageType
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset

class AgentRunProcessorTest : IntegrationTest() {

    @Autowired lateinit var runRepository: AgentRunRepository
    @Autowired lateinit var agentRepository: AgentRepository
    @Autowired lateinit var autoRepository: CompanyAgentAutoRepository
    @Autowired lateinit var modelRepository: LlmModelRepository
    @Autowired lateinit var transcriptionRepository: TranscriptionRepository
    @Autowired lateinit var usageRepository: UsageRecordRepository
    @Autowired lateinit var turnService: TurnService
    @Autowired lateinit var completionService: AgentRunCompletionService
    @Autowired lateinit var properties: AgentProperties
    @Autowired lateinit var platformPromptRepository: PlatformPromptRepository
    @Autowired lateinit var priceLimitRepository: LlmPriceLimitRepository
    @Autowired lateinit var speakerRepository: br.com.vipsolutions.vipia.agent.speaker.SpeakerNamesRepository
    @Autowired lateinit var usageService: br.com.vipsolutions.vipia.usage.UsageService

    private val executor = mockk<AgentExecutor>()
    private lateinit var processor: AgentRunProcessor

    private val okResult = AgentExecutionResult("Resumo da ligacao", "vendor/model-a", 120, 30, BigDecimal("0.000450"))

    @BeforeEach
    fun setUp() {
        processor = AgentRunProcessor(
            runRepository = runRepository,
            agentRepository = agentRepository,
            autoRepository = autoRepository,
            modelRepository = modelRepository,
            turnService = turnService,
            executor = executor,
            platformPromptRepository = platformPromptRepository,
            priceLimitRepository = priceLimitRepository,
            speakerService = br.com.vipsolutions.vipia.agent.speaker.SpeakerIdentificationService(
                speakerRepository, modelRepository, executor, platformPromptRepository, priceLimitRepository,
                usageService, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMillis(200), Duration.ofMillis(50),
            ),
            completionService = completionService,
            properties = properties,
            clock = Clock.fixed(NOW, ZoneOffset.UTC),
        )
        modelRepository.save(LlmModelEntity(model = "vendor/model-a", priority = 1, updatedAt = NOW))
    }

    private fun agent(active: Boolean = true, outputType: OutputType = OutputType.TEXT) = agentRepository.save(
        AgentEntity(
            name = "Resumo", prompt = "Resuma a ligacao", outputType = outputType, visibility = AgentVisibility.PRIVATE,
            active = active, createdAt = NOW, updatedAt = NOW,
        )
    )

    private fun transcription2() = transcription(recordName = "outra-gravacao")

    private fun transcription(withTurns: Boolean = true, recordName: String = "100023-1772633126.1880-MIXED"): Long {
        val saved = transcriptionRepository.save(Fixtures.task(recordName = recordName, status = TranscriptionStatus.DONE))
        val raw = if (withTurns) Fixtures.elevenLabsJson("response-two-speakers.json") else Fixtures.elevenLabsJson("response-silence.json")
        jdbcTemplate.update("UPDATE transcription SET raw_response = ? WHERE id = ?", raw, saved.id)
        return saved.id!!
    }

    private fun run(
        agent: AgentEntity,
        transcriptionId: Long,
        trigger: AgentRunTrigger = AgentRunTrigger.ON_DEMAND,
        status: TranscriptionStatus = TranscriptionStatus.PENDING,
        attempts: Int = 0,
    ) = runRepository.save(
        AgentRunEntity(
            companyId = "100023", agentId = agent.id!!, agentVersion = agent.version, transcriptionId = transcriptionId,
            trigger = trigger, status = status, attempts = attempts, nextAttemptAt = NOW.minusSeconds(1),
            createdAt = NOW, updatedAt = NOW,
        )
    )

    @Test
    fun `run concluido grava resultado, modelo, prompt_snapshot e usage_record AGENT_RUN`() {
        val agent = agent()
        val run = run(agent, transcription())
        val transcriptSlot = slot<String>()
        platformPromptRepository.save("Responda sempre em português do Brasil.", NOW)
        priceLimitRepository.save(LlmPriceLimit(BigDecimal("0.15"), BigDecimal("0.40")), NOW)
        every {
            executor.execute(
                LlmPriceLimit(BigDecimal("0.1500"), BigDecimal("0.4000")),
                "Responda sempre em português do Brasil.", capture(transcriptSlot), "Resuma a ligacao", listOf("vendor/model-a"),
            )
        } returns okResult

        assertEquals(1, processor.processDueTasks())

        val done = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.DONE, done.status)
        assertEquals("Resumo da ligacao", done.resultText)
        assertEquals("vendor/model-a", done.modelUsed)
        assertEquals("Responda sempre em português do Brasil.\n\nResuma a ligacao", done.promptSnapshot)
        assertEquals(120, done.inputTokens)
        assertEquals(30, done.outputTokens)
        assertEquals(0, BigDecimal("0.000450").compareTo(done.cost))
        assertEquals(
            "Pessoa A: Olá, bom dia.\nPessoa B: Bom dia.\nPessoa B: Pode falar.",
            transcriptSlot.captured,
        )
        val usage = usageRepository.findByReferenceIdAndUsageType(run.id!!, UsageType.AGENT_RUN).single()
        assertEquals(UsageProvider.OPENROUTER, usage.provider)
        assertEquals("vendor/model-a", usage.model)
        assertEquals(120, usage.inputTokens)
        assertEquals(30, usage.outputTokens)
        assertEquals(0, BigDecimal("0.000450").compareTo(usage.cost))
        assertEquals("100023", usage.companyId)
    }

    @Test
    fun `falha retentavel vai para RETRY com next_attempt_at`() {
        val run = run(agent(), transcription())
        every { executor.execute(any(), any(), any(), any(), any()) } throws AgentExecutionFailedException("timeout", retryable = true)

        processor.processDueTasks()

        val retry = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.RETRY, retry.status)
        assertEquals(1, retry.attempts)
        assertEquals(NOW.plus(Duration.ofMinutes(1)), retry.nextAttemptAt)
        assertEquals("timeout", retry.lastError)
        assertEquals(0, usageRepository.count())
    }

    @Test
    fun `falha nao retentavel vai para FAILED`() {
        val run = run(agent(), transcription())
        every { executor.execute(any(), any(), any(), any(), any()) } throws AgentExecutionFailedException("HTTP 400", retryable = false)

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals(1, failed.attempts)
        assertEquals("HTTP 400", failed.lastError)
    }

    @Test
    fun `esgotadas as tentativas vai para FAILED`() {
        val run = run(agent(), transcription(), status = TranscriptionStatus.RETRY, attempts = 5)
        every { executor.execute(any(), any(), any(), any(), any()) } throws AgentExecutionFailedException("timeout", retryable = true)

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals(6, failed.attempts)
    }

    @Test
    fun `erro longa e truncada em 1000 caracteres`() {
        val run = run(agent(), transcription())
        every { executor.execute(any(), any(), any(), any(), any()) } throws AgentExecutionFailedException("x".repeat(5000), retryable = false)

        processor.processDueTasks()

        assertEquals(1000, runRepository.findById(run.id!!).get().lastError!!.length)
    }

    @Test
    fun `agente desativado apos enqueue vira FAILED sem chamar executor`() {
        val agent = agent(active = false)
        val run = run(agent, transcription())

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals("Agente inativo ou desvinculado", failed.lastError)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `agente de outra empresa que virou PRIVATE vira FAILED sem chamar executor`() {
        val outro = agentRepository.save(
            AgentEntity(
                ownerCompanyId = "999", name = "Resumo", prompt = "Resuma", outputType = OutputType.TEXT,
                visibility = AgentVisibility.PRIVATE, active = true, createdAt = NOW, updatedAt = NOW,
            )
        )
        autoRepository.link("100023", outro.id!!, CallDirection.BOTH, NOW)
        val run = run(outro, transcription(), trigger = AgentRunTrigger.AUTO)

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals("Agente inativo ou desvinculado", failed.lastError)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `conclusao de run devolvido a fila durante a execucao nao duplica usage_record`() {
        val agent = agent()
        val run = run(agent, transcription())
        val id = run.id!!
        runRepository.claim(id, NOW)
        runRepository.resetStale(NOW.plusSeconds(1), NOW) // volta para RETRY enquanto "executava"

        completionService.complete(run, "Resuma a ligacao", okResult)

        assertEquals(TranscriptionStatus.RETRY, runRepository.findById(id).get().status)
        assertEquals(0, usageRepository.findByReferenceIdAndUsageType(id, UsageType.AGENT_RUN).size)
    }

    @Test
    fun `run AUTO sem vinculo company_agent_auto vira FAILED sem chamar executor`() {
        val run = run(agent(), transcription(), trigger = AgentRunTrigger.AUTO)

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals("Agente inativo ou desvinculado", failed.lastError)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `run AUTO com vinculo e executado`() {
        val agent = agent()
        autoRepository.link("100023", agent.id!!, CallDirection.BOTH, NOW)
        val run = run(agent, transcription(), trigger = AgentRunTrigger.AUTO)
        every { executor.execute(any(), any(), any(), any(), any()) } returns okResult

        processor.processDueTasks()

        assertEquals(TranscriptionStatus.DONE, runRepository.findById(run.id!!).get().status)
    }

    @Test
    fun `agente com saida diferente de TEXT vira FAILED sem chamar executor`() {
        val run = run(agent(outputType = OutputType.JSON), transcription())

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals("output_type nao suportado: JSON", failed.lastError)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `transcricao sem falas vira FAILED sem chamar executor`() {
        val run = run(agent(), transcription(withTurns = false))

        processor.processDueTasks()

        val failed = runRepository.findById(run.id!!).get()
        assertEquals(TranscriptionStatus.FAILED, failed.status)
        assertEquals("Transcricao sem falas", failed.lastError)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `troca de modelos no banco vale no proximo run sem restart`() {
        val agent = agent()
        val first = run(agent, transcription())
        val models = mutableListOf<List<String>>()
        every { executor.execute(any(), any(), any(), any(), capture(models)) } returns okResult

        processor.processDueTasks()
        modelRepository.deleteAll()
        modelRepository.save(LlmModelEntity(model = "vendor/model-b", priority = 1, updatedAt = NOW))
        modelRepository.save(LlmModelEntity(model = "vendor/model-c", priority = 2, updatedAt = NOW))
        val second = run(agent, transcription2())
        processor.processDueTasks()

        assertEquals(listOf(listOf("vendor/model-a"), listOf("vendor/model-b", "vendor/model-c")), models)
        assertEquals(TranscriptionStatus.DONE, runRepository.findById(first.id!!).get().status)
        assertEquals(TranscriptionStatus.DONE, runRepository.findById(second.id!!).get().status)
    }

    @Test
    fun `run preso em PROCESSING volta para RETRY e e reprocessado`() {
        val agent = agent()
        val stuckSince = NOW.minus(properties.stuckTimeout).minusSeconds(1)
        val stuck = run(agent, transcription(), status = TranscriptionStatus.PROCESSING)
        jdbcTemplate.update("UPDATE agent_run SET updated_at = ? WHERE id = ?", java.sql.Timestamp.from(stuckSince), stuck.id)
        every { executor.execute(any(), any(), any(), any(), any()) } returns okResult

        processor.processDueTasks()

        val done = runRepository.findById(stuck.id!!).get()
        assertEquals(TranscriptionStatus.DONE, done.status)
        assertEquals(1, done.attempts)
    }

    @Test
    fun `run ja reivindicado por outro nao e processado`() {
        val run = run(agent(), transcription())
        runRepository.claim(run.id!!, NOW)

        processor.processOne(run)

        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
        assertNull(runRepository.findById(run.id!!).get().resultText)
    }

    @Test
    fun `sem system prompt da plataforma o snapshot e so o prompt do agente`() {
        val agent = agent()
        val run = run(agent, transcription())
        every { executor.execute(any(), "", any(), "Resuma a ligacao", listOf("vendor/model-a")) } returns okResult

        processor.processDueTasks()

        assertEquals("Resuma a ligacao", runRepository.findById(run.id!!).get().promptSnapshot)
    }

    @Test
    fun `agente recebe os nomes identificados no lugar de Pessoa A`() {
        val agent = agent()
        run(agent, transcription())
        platformPromptRepository.save("Identifique", NOW, PlatformPromptRepository.SPEAKERS)
        every { executor.execute(any(), "Identifique", any(), null, any()) } returns
            AgentExecutionResult("""{"0": "Alice"}""", "vendor/model-a", 50, 5, BigDecimal("0.00001"))
        val transcriptSlot = slot<String>()
        every { executor.execute(any(), any(), capture(transcriptSlot), "Resuma a ligacao", any()) } returns okResult

        processor.processDueTasks()

        assertEquals("Alice: Olá, bom dia.\nPessoa B: Bom dia.\nPessoa B: Pode falar.", transcriptSlot.captured)
    }

    @Test
    fun `falha na identificacao nao impede o agente`() {
        val agent = agent()
        val run = run(agent, transcription())
        platformPromptRepository.save("Identifique", NOW, PlatformPromptRepository.SPEAKERS)
        every { executor.execute(any(), "Identifique", any(), null, any()) } throws AgentExecutionFailedException("x", false)
        every { executor.execute(any(), any(), any(), "Resuma a ligacao", any()) } returns okResult

        processor.processDueTasks()

        assertEquals(TranscriptionStatus.DONE, runRepository.findById(run.id!!).get().status)
    }

    @Test
    fun `agente que virou proativo com execucao na fila falha sem chamar o LLM`() {
        val agent = agent()
        val run = run(agent, transcription())
        agentRepository.save(agent.copy(kind = AgentKind.PROACTIVE))

        processor.processDueTasks()

        assertEquals(TranscriptionStatus.FAILED, runRepository.findById(run.id!!).get().status)
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
    }
}
