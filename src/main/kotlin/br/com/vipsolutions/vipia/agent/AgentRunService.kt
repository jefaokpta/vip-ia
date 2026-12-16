package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.springframework.stereotype.Service
import java.time.Instant

/** Enfileira execuções de agentes. Só faz INSERTs: roda dentro da transação de conclusão da transcrição. */
@Service
class AgentRunService(
    private val runRepository: AgentRunRepository,
    private val agentRepository: AgentRepository,
    private val autoRepository: CompanyAgentAutoRepository,
) {

    /**
     * Cria um run PENDING (trigger AUTO) por agente ativo vinculado à empresa para a direção da chamada
     * (`userfield` INBOUND/OUTBOUND). Retorna quantos foram criados.
     */
    fun enqueueAutoRuns(companyId: String, transcriptionId: Long, userfield: String, now: Instant): Int {
        // normaliza para não depender da collation (no MySQL a comparação ignora caixa, no H2 não)
        val agentIds = autoRepository.activeAgentIdsFor(companyId, userfield.trim().uppercase())
        if (agentIds.isEmpty()) return 0
        val agents = agentRepository.findAllById(agentIds)
        agents.forEach { agent ->
            runRepository.save(
                AgentRunEntity(
                    companyId = companyId,
                    agentId = requireNotNull(agent.id),
                    agentVersion = agent.version,
                    transcriptionId = transcriptionId,
                    trigger = AgentRunTrigger.AUTO,
                    status = TranscriptionStatus.PENDING,
                    nextAttemptAt = now,
                    createdAt = now,
                    updatedAt = now,
                )
            )
        }
        return agents.count()
    }
}
