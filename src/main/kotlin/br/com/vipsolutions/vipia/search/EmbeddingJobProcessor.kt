package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.agent.speaker.SpeakerNamesRepository
import br.com.vipsolutions.vipia.transcription.RetryPolicy
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.turn.TurnService
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * Consome a fila de embeddings: divide a conversa em trechos, gera um embedding por trecho numa única chamada ao
 * OpenRouter e grava em int8. Uma falha aqui nunca afeta a transcrição nem os agentes: depois das tentativas a
 * chamada só fica sem embedding (fora da busca).
 */
@Service
class EmbeddingJobProcessor(
    private val jobRepository: EmbeddingJobRepository,
    private val configRepository: EmbeddingConfigRepository,
    private val transcriptionRepository: TranscriptionRepository,
    private val turnService: TurnService,
    private val speakerRepository: SpeakerNamesRepository,
    private val client: EmbeddingClient,
    private val completionService: EmbeddingCompletionService,
    private val splitter: ChunkSplitter,
    private val properties: SearchProperties,
    private val clock: Clock,
) {

    @Autowired
    constructor(
        jobRepository: EmbeddingJobRepository,
        configRepository: EmbeddingConfigRepository,
        transcriptionRepository: TranscriptionRepository,
        turnService: TurnService,
        speakerRepository: SpeakerNamesRepository,
        client: EmbeddingClient,
        completionService: EmbeddingCompletionService,
        properties: SearchProperties,
        clock: Clock,
    ) : this(
        jobRepository, configRepository, transcriptionRepository, turnService, speakerRepository, client,
        completionService, ChunkSplitter(properties.chunkTargetChars, properties.chunkMaxChars), properties, clock,
    )

    private val logger = LoggerFactory.getLogger(this::class.java)
    private val retryPolicy = RetryPolicy(properties.retryBaseDelay, properties.maxAttempts)

    fun processDueTasks(): Int {
        val now = clock.instant()
        val stale = jobRepository.resetStale(now.minus(properties.stuckTimeout), now)
        if (stale > 0) logger.warn("$stale embedding(s) preso(s) em PROCESSING devolvido(s) para RETRY")
        val due = jobRepository.findDue(now, properties.batchSize)
        if (due.isEmpty()) return 0
        val permits = Semaphore(properties.maxConcurrency)
        Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            due.forEach { job ->
                pool.submit {
                    permits.acquire()
                    try {
                        processOne(job)
                    } catch (e: Throwable) {
                        logger.error("embedding_job ${job.id} >> falha ao registrar resultado", e)
                    } finally {
                        permits.release()
                    }
                }
            }
        }
        return due.size
    }

    fun processOne(job: EmbeddingJobEntity) {
        val id = requireNotNull(job.id) { "Item sem id" }
        if (jobRepository.claim(id, clock.instant()) == 0) return
        try {
            val config = configRepository.current()
            if (config.model != job.model) {
                registerFailure(job, "Modelo de embedding trocado para ${config.model}", retryable = false)
                return
            }
            val transcription = transcriptionRepository.findById(job.transcriptionId).orElse(null)
            val turns = if (transcription == null) emptyList() else turnService.turnsOf(job.transcriptionId)
            val names = speakerRepository.namesOf(listOf(job.transcriptionId))[job.transcriptionId].orEmpty()
            val parts = splitter.split(turns, names)
            if (transcription == null || parts.isEmpty()) {
                completionService.complete(job, emptyList(), null) // nada a buscar: conclui sem trechos
                return
            }
            val result = client.embed(parts.map { it.text }, job.model, config.dims)
            val chunks = parts.mapIndexed { i, part ->
                val encoded = VectorCodec.encode(result.vectors[i])
                CallChunk(
                    job.companyId, transcription.cdrUniqueId, job.transcriptionId, transcription.callStartTime,
                    part.index, part.startSecond, part.text, job.model, config.dims, encoded.bytes, encoded.scale,
                )
            }
            completionService.complete(job, chunks, result)
            logger.info("embedding_job $id >> ${chunks.size} trecho(s) com ${job.model}")
        } catch (e: EmbeddingFailedException) {
            registerFailure(job, e.message ?: "Falha ao gerar embeddings", e.retryable)
        } catch (e: Throwable) {
            logger.error("embedding_job $id >> erro inesperado", e)
            registerFailure(job, e.message ?: e.javaClass.simpleName, retryable = true)
        }
    }

    private fun registerFailure(job: EmbeddingJobEntity, error: String, retryable: Boolean) {
        val id = requireNotNull(job.id)
        val attempts = job.attempts + 1
        val now = clock.instant()
        val message = error.take(1000)
        if (!retryable || retryPolicy.shouldGiveUp(attempts)) {
            jobRepository.markFailed(id, attempts, message, now)
            logger.warn("embedding_job $id >> FALHOU apos $attempts tentativa(s): $message")
        } else {
            val next = retryPolicy.nextAttemptAt(attempts, now)
            jobRepository.markRetry(id, attempts, next, message, now)
            logger.info("embedding_job $id >> reagendado para $next: $message")
        }
    }
}
