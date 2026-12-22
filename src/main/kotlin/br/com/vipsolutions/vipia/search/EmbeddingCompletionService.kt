package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.usage.UsageService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Grava os trechos, o consumo e conclui o item da fila numa única transação. */
@Service
class EmbeddingCompletionService(
    private val jobRepository: EmbeddingJobRepository,
    private val chunkRepository: CallChunkRepository,
    private val usageService: UsageService,
    private val clock: Clock,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    fun complete(job: EmbeddingJobEntity, chunks: List<CallChunk>, result: EmbeddingResult?) {
        val id = requireNotNull(job.id) { "Item sem id" }
        val now = clock.instant()
        if (jobRepository.markDone(id, now) == 0) {
            logger.warn("embedding_job $id >> nao esta mais em PROCESSING; trechos descartados")
            return
        }
        chunkRepository.replace(job.transcriptionId, job.model, chunks, now)
        if (result != null) {
            usageService.recordEmbedding(job.companyId, job.transcriptionId, job.model, result.inputTokens, result.cost, now)
        }
    }
}
