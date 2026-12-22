package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionCompletionService
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionResult
import br.com.vipsolutions.vipia.transcription.turn.TurnService
import br.com.vipsolutions.vipia.agent.speaker.SpeakerNamesRepository
import br.com.vipsolutions.vipia.usage.UsageRecordRepository
import br.com.vipsolutions.vipia.usage.UsageType
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset

class EmbeddingJobProcessorTest : IntegrationTest() {

    @Autowired lateinit var jobRepository: EmbeddingJobRepository
    @Autowired lateinit var jobService: EmbeddingJobService
    @Autowired lateinit var configRepository: EmbeddingConfigRepository
    @Autowired lateinit var chunkRepository: CallChunkRepository
    @Autowired lateinit var transcriptionRepository: TranscriptionRepository
    @Autowired lateinit var transcriptionCompletion: TranscriptionCompletionService
    @Autowired lateinit var usageRepository: UsageRecordRepository
    @Autowired lateinit var turnService: TurnService
    @Autowired lateinit var speakerRepository: SpeakerNamesRepository
    @Autowired lateinit var completionService: EmbeddingCompletionService
    @Autowired lateinit var properties: SearchProperties

    private val client = mockk<EmbeddingClient>()
    /** A conclusão da transcrição enfileira com o relógio real; o processador roda logo depois. */
    private val now = java.time.Instant.now().plusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private lateinit var processor: EmbeddingJobProcessor

    @BeforeEach
    fun setUp() {
        processor = EmbeddingJobProcessor(
            jobRepository, configRepository, transcriptionRepository, turnService, speakerRepository, client,
            completionService, ChunkSplitter(properties.chunkTargetChars, properties.chunkMaxChars), properties, clock,
        )
        every { client.embed(any(), any(), any()) } answers {
            val texts = firstArg<List<String>>()
            EmbeddingResult(texts.map { FloatArray(thirdArg()) { i -> (i + 1).toFloat() } }, 50, BigDecimal("0.000001"))
        }
    }

    private fun enableSearch(model: String = "m/emb") =
        configRepository.save(EmbeddingConfig(model, 4, BigDecimal("0.6"), BigDecimal("0.45"), BigDecimal("0.35")), NOW)

    /** Transcrição concluída pelo caminho real, o que já enfileira o embedding quando a busca está ligada. */
    private fun doneTranscription(companyId: String = "100023"): Long {
        val task = transcriptionRepository.save(Fixtures.task(companyId = companyId, status = TranscriptionStatus.PROCESSING))
        transcriptionCompletion.complete(
            task, TranscriptionResult("texto", 5.0, "pt", "scribe_v3", "p1", Fixtures.elevenLabsJson("response-two-speakers.json")),
        )
        return task.id!!
    }

    private fun job(transcriptionId: Long) = jobRepository.findAll().single { it.transcriptionId == transcriptionId }

    @Test
    fun `busca desligada nao cria fila`() {
        doneTranscription()
        assertEquals(0, jobRepository.count())
    }

    @Test
    fun `transcricao concluida gera trechos, consumo EMBEDDING e conclui a fila`() {
        enableSearch()
        val id = doneTranscription()
        assertEquals(1, processor.processDueTasks())

        assertEquals(TranscriptionStatus.DONE, job(id).status)
        val chunks = chunkRepository.findByTranscription(id)
        assertEquals(1, chunks.size)
        val chunk = chunks.single()
        assertEquals("Pessoa A: Olá, bom dia.\nPessoa B: Bom dia.\nPessoa B: Pode falar.", chunk.text)
        assertEquals("1772633126.1880", chunk.cdrUniqueId)
        assertEquals("m/emb", chunk.model)
        assertEquals(4, chunk.dims)
        assertEquals(4, chunk.vector.size)
        val usage = usageRepository.findAll().single { it.usageType == UsageType.EMBEDDING }
        assertEquals(id, usage.referenceId)
        assertEquals(50, usage.inputTokens)
        verify(exactly = 1) { client.embed(any(), "m/emb", 4) }
    }

    @Test
    fun `erro temporario reagenda e erro permanente vira FAILED sem tocar a transcricao`() {
        enableSearch()
        val id = doneTranscription()
        every { client.embed(any(), any(), any()) } throws EmbeddingFailedException("HTTP 503", retryable = true)
        processor.processDueTasks()
        assertEquals(TranscriptionStatus.RETRY, job(id).status)
        assertEquals(now.plus(properties.retryBaseDelay), job(id).nextAttemptAt)

        every { client.embed(any(), any(), any()) } throws EmbeddingFailedException("HTTP 400", retryable = false)
        jdbcTemplate.update("UPDATE embedding_job SET next_attempt_at = ?", java.sql.Timestamp.from(now))
        processor.processDueTasks()
        assertEquals(TranscriptionStatus.FAILED, job(id).status)
        assertEquals(0, chunkRepository.findByTranscription(id).size)
        assertEquals(TranscriptionStatus.DONE, transcriptionRepository.findById(id).get().status)
    }

    @Test
    fun `tentativas esgotadas viram FAILED`() {
        enableSearch()
        val id = doneTranscription()
        every { client.embed(any(), any(), any()) } throws EmbeddingFailedException("timeout", retryable = true)
        jdbcTemplate.update("UPDATE embedding_job SET attempts = ?", properties.maxAttempts - 1)
        processor.processDueTasks()
        assertEquals(TranscriptionStatus.FAILED, job(id).status)
    }

    @Test
    fun `modelo trocado depois de enfileirar vira FAILED sem chamar o provedor`() {
        enableSearch("m/antigo")
        val id = doneTranscription()
        enableSearch("m/novo")
        processor.processDueTasks()
        assertEquals(TranscriptionStatus.FAILED, job(id).status)
        verify(exactly = 0) { client.embed(any(), any(), any()) }
    }

    @Test
    fun `fila e unica por transcricao e modelo`() {
        enableSearch()
        val id = doneTranscription()
        jobService.enqueue("100023", id, now)
        assertEquals(1, jobRepository.count())
    }

    @Test
    fun `processamento preso volta para a fila`() {
        enableSearch()
        val id = doneTranscription()
        jdbcTemplate.update(
            "UPDATE embedding_job SET status = 'PROCESSING', updated_at = ?",
            java.sql.Timestamp.from(now.minus(properties.stuckTimeout).minus(Duration.ofSeconds(1))),
        )
        processor.processDueTasks()
        assertEquals(TranscriptionStatus.DONE, job(id).status)
        assertNull(job(id).lastError)
    }
}
