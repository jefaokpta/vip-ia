package br.com.vipsolutions.vipia.agent.speaker

import br.com.vipsolutions.vipia.agent.LlmModelEntity
import br.com.vipsolutions.vipia.agent.LlmModelRepository
import br.com.vipsolutions.vipia.agent.LlmPriceLimitRepository
import br.com.vipsolutions.vipia.agent.PlatformPromptRepository
import br.com.vipsolutions.vipia.agent.executor.AgentExecutionFailedException
import br.com.vipsolutions.vipia.agent.executor.AgentExecutionResult
import br.com.vipsolutions.vipia.agent.executor.AgentExecutor
import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import br.com.vipsolutions.vipia.transcription.turn.Turn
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
import java.time.Duration
import java.time.ZoneOffset

class SpeakerIdentificationServiceTest : IntegrationTest() {

    @Autowired lateinit var speakerRepository: SpeakerNamesRepository
    @Autowired lateinit var transcriptionRepository: TranscriptionRepository
    @Autowired lateinit var modelRepository: LlmModelRepository
    @Autowired lateinit var platformPromptRepository: PlatformPromptRepository
    @Autowired lateinit var priceLimitRepository: LlmPriceLimitRepository
    @Autowired lateinit var usageRepository: UsageRecordRepository

    private val executor = mockk<AgentExecutor>()
    private val turns = listOf(Turn(0, 0.0, 1.0, "Oi, aqui é a Alice"), Turn(1, 1.0, 2.0, "Olá Alice"), Turn(0, 2.0, 3.0, "Tudo bem?"))

    private fun service(wait: Duration = Duration.ofMillis(300)) = SpeakerIdentificationService(
        speakerRepository, modelRepository, executor, platformPromptRepository, priceLimitRepository,
        usageService(), Clock.fixed(NOW, ZoneOffset.UTC), wait, Duration.ofMillis(50),
    )

    @Autowired lateinit var usageServiceBean: br.com.vipsolutions.vipia.usage.UsageService
    private fun usageService() = usageServiceBean

    @BeforeEach
    fun setUp() {
        modelRepository.save(LlmModelEntity(model = "vendor/model-a", priority = 1, updatedAt = NOW))
        platformPromptRepository.save("Identifique os locutores", NOW, PlatformPromptRepository.SPEAKERS)
    }

    private var seq = 0
    private fun transcription() =
        transcriptionRepository.save(Fixtures.task(status = TranscriptionStatus.DONE, recordName = "rec-${seq++}")).id!!

    private fun result(text: String) = AgentExecutionResult(text, "vendor/model-a", 300, 10, BigDecimal("0.0001"))

    @Test
    fun `identifica, grava o mapa e o custo, e reaproveita sem nova chamada`() {
        val id = transcription()
        val system = slot<String>()
        val content = slot<String>()
        every { executor.execute(any(), capture(system), capture(content), null, listOf("vendor/model-a")) } returns
            result("""{"0": "Alice", "1": null}""")

        assertEquals(mapOf(0 to "Alice"), service().namesFor(id, "100023", turns))
        assertEquals(mapOf(0 to "Alice"), service().namesFor(id, "100023", turns))

        verify(exactly = 1) { executor.execute(any(), any(), any(), any(), any()) }
        assertEquals("Identifique os locutores", system.captured)
        assertEquals("Pessoa A: Oi, aqui é a Alice\nPessoa B: Olá Alice\nPessoa A: Tudo bem?", content.captured)
        assertEquals(SpeakerStatus.DONE, speakerRepository.statusOf(id))
        val usage = usageRepository.findAll().single()
        assertEquals(UsageType.SPEAKER_ID, usage.usageType)
        assertEquals(id, usage.referenceId)
    }

    @Test
    fun `falha do LLM ou JSON invalido marca FAILED, devolve vazio e nao tenta de novo`() {
        val id = transcription()
        every { executor.execute(any(), any(), any(), any(), any()) } throws AgentExecutionFailedException("timeout", true)
        assertEquals(emptyMap<Int, String>(), service().namesFor(id, "100023", turns))
        assertEquals(emptyMap<Int, String>(), service().namesFor(id, "100023", turns))
        verify(exactly = 1) { executor.execute(any(), any(), any(), any(), any()) }
        assertEquals(SpeakerStatus.FAILED, speakerRepository.statusOf(id))

        val id2 = transcription()
        every { executor.execute(any(), any(), any(), any(), any()) } returns result("sem json")
        assertEquals(emptyMap<Int, String>(), service().namesFor(id2, "100023", turns))
        assertEquals(SpeakerStatus.FAILED, speakerRepository.statusOf(id2))
        assertTrue(usageRepository.findAll().none())
    }

    @Test
    fun `prompt em branco desliga a identificacao sem marcar status`() {
        platformPromptRepository.save("  ", NOW, PlatformPromptRepository.SPEAKERS)
        val id = transcription()
        assertEquals(emptyMap<Int, String>(), service().namesFor(id, "100023", turns))
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }
        assertEquals(null, speakerRepository.statusOf(id))
    }

    @Test
    fun `outra execucao identificando espera e usa o resultado ou segue sem nomes no limite`() {
        val id = transcription()
        speakerRepository.claim(id, NOW)
        assertEquals(emptyMap<Int, String>(), service().namesFor(id, "100023", turns))
        verify(exactly = 0) { executor.execute(any(), any(), any(), any(), any()) }

        Thread { Thread.sleep(100); speakerRepository.markDone(id, mapOf(1 to "Bob"), NOW) }.start()
        assertEquals(mapOf(1 to "Bob"), service(Duration.ofSeconds(3)).namesFor(id, "100023", turns))
    }

    @Test
    fun `PROCESSING parado ha mais de 5 minutos e reivindicado e identificado de novo`() {
        val id = transcription()
        speakerRepository.claim(id, NOW.minus(Duration.ofMinutes(6)))
        every { executor.execute(any(), any(), any(), null, any()) } returns result("""{"0": "Alice"}""")
        assertEquals(mapOf(0 to "Alice"), service().namesFor(id, "100023", turns))
        verify(exactly = 1) { executor.execute(any(), any(), any(), any(), any()) }
    }
}
