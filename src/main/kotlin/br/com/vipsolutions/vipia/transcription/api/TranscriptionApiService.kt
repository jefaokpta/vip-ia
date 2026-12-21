package br.com.vipsolutions.vipia.transcription.api

import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.AgentRunRepository
import br.com.vipsolutions.vipia.common.PageResponse
import br.com.vipsolutions.vipia.transcription.TranscriptionEntity
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import br.com.vipsolutions.vipia.transcription.api.dto.AgentRunResponse
import br.com.vipsolutions.vipia.transcription.api.dto.RecordStatus
import br.com.vipsolutions.vipia.transcription.api.dto.TranscriptionDetail
import br.com.vipsolutions.vipia.transcription.api.dto.TranscriptionFilter
import br.com.vipsolutions.vipia.transcription.api.dto.TranscriptionSummary
import br.com.vipsolutions.vipia.transcription.api.dto.UtteranceResponse
import br.com.vipsolutions.vipia.transcription.turn.TurnService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock

/** Toda consulta recebe o companyId do token: transcrição de outra empresa é tratada como inexistente (404). */
@Service
class TranscriptionApiService(
    private val repository: TranscriptionRepository,
    private val turnService: TurnService,
    private val queryRepository: TranscriptionQueryRepository,
    private val agentRunRepository: AgentRunRepository,
    private val agentRepository: AgentRepository,
    private val speakerRepository: br.com.vipsolutions.vipia.agent.speaker.SpeakerNamesRepository,
    private val clock: Clock,
) {

    fun search(filter: TranscriptionFilter): PageResponse<TranscriptionSummary> = queryRepository.search(filter)

    fun detail(id: Long, companyId: String): TranscriptionDetail =
        toDetails(listOf(repository.findByIdAndCompanyId(id, companyId) ?: throw notFound()), companyId).single()

    fun byCdr(uniqueId: String, companyId: String): List<TranscriptionDetail> =
        toDetails(repository.findByCompanyIdAndCdrUniqueIdOrderByRecordName(companyId, uniqueId), companyId)

    /** Ids vazios ou repetidos são descartados; mais de [MAX_STATUS_IDS] chamadas por pedido é 400. */
    fun statuses(cdrUniqueIds: List<String>, companyId: String): List<RecordStatus> {
        val ids = cdrUniqueIds.map(String::trim).filter(String::isNotEmpty).toSet()
        if (ids.size > MAX_STATUS_IDS) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "No maximo $MAX_STATUS_IDS chamadas por pedido (recebido: ${ids.size})")
        }
        return queryRepository.statuses(companyId, ids)
    }

    fun retry(id: Long, companyId: String) {
        val task = repository.findByIdAndCompanyId(id, companyId) ?: throw notFound()
        if (task.status != TranscriptionStatus.FAILED) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "So transcricoes FAILED podem ser reprocessadas (atual: ${task.status})")
        }
        repository.resetFailedForRetry(id, companyId, clock.instant())
    }

    /** Uma consulta de execuções e uma de nomes de agentes para o lote inteiro (sem N+1). */
    private fun toDetails(entities: List<TranscriptionEntity>, companyId: String): List<TranscriptionDetail> {
        if (entities.isEmpty()) return emptyList()
        val runsByTranscription = agentRunRepository.findByTranscriptionIds(entities.map { requireNotNull(it.id) })
            .filter { it.companyId == companyId }
            .groupBy { it.transcriptionId }
        val agentNames = agentRepository.findAllById(runsByTranscription.values.flatten().map { it.agentId }.toSet())
            .associate { requireNotNull(it.id) to it.name }
        val namesByTranscription = speakerRepository.namesOf(entities.map { requireNotNull(it.id) })
        return entities.map { entity ->
            val id = requireNotNull(entity.id)
            TranscriptionDetail(
                summary = TranscriptionSummary(entity),
                transcript = entity.transcript,
                language = entity.language,
                model = entity.model,
                utterances = turnService.turnsOf(id).map(::UtteranceResponse),
                agentRuns = runsByTranscription[id].orEmpty()
                    .map { AgentRunResponse(it, agentNames[it.agentId] ?: it.agentName ?: "Agente ${it.agentId}") }
                    .sortedWith(compareBy({ it.agentName }, { it.id })),
                speakerNames = namesByTranscription[id].orEmpty(),
            )
        }
    }

    private fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND, "Transcricao nao encontrada")

    companion object {
        const val MAX_STATUS_IDS = 2000
    }
}
