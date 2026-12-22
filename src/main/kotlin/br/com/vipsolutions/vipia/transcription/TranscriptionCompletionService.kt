package br.com.vipsolutions.vipia.transcription

import br.com.vipsolutions.vipia.agent.AgentRunService
import br.com.vipsolutions.vipia.search.EmbeddingJobService
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionResult
import br.com.vipsolutions.vipia.usage.UsageService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Grava resultado + JSON bruto + consumo (e enfileira os agentes automáticos e os embeddings) numa única transação. */
@Service
class TranscriptionCompletionService(
    private val repository: TranscriptionRepository,
    private val usageService: UsageService,
    private val agentRunService: AgentRunService,
    private val embeddingJobService: EmbeddingJobService,
    private val clock: Clock,
) {

    @Transactional
    fun complete(task: TranscriptionEntity, result: TranscriptionResult) {
        val id = requireNotNull(task.id) { "Tarefa sem id" }
        val now = clock.instant()
        repository.markDone(
            id, result.audioSeconds, result.language, result.model,
            result.providerTranscriptionId, result.rawResponse, result.transcript, now,
        )
        usageService.recordTranscription(task.companyId, id, result.audioSeconds, result.model, now)
        agentRunService.enqueueAutoRuns(task.companyId, id, task.userfield, now)
        embeddingJobService.enqueue(task.companyId, id, now)
    }
}
