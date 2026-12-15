package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.agent.executor.AgentExecutionResult
import br.com.vipsolutions.vipia.usage.UsageService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.slf4j.LoggerFactory
import java.time.Clock

/** Grava o resultado da execução e o consumo (tokens/custo) numa única transação. */
@Service
class AgentRunCompletionService(
    private val repository: AgentRunRepository,
    private val usageService: UsageService,
    private val clock: Clock,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    fun complete(run: AgentRunEntity, promptSnapshot: String, result: AgentExecutionResult) {
        val id = requireNotNull(run.id) { "Execucao sem id" }
        val now = clock.instant()
        val updated = repository.markDone(
            id, result.text, result.model, promptSnapshot, result.inputTokens, result.outputTokens, result.cost, now,
        )
        if (updated == 0) {
            // outra execução já assumiu (resetStale devolveu o run à fila): não duplica o consumo
            logger.warn("agent_run $id >> nao esta mais em PROCESSING; resultado descartado e consumo nao registrado")
            return
        }
        usageService.recordAgentRun(run.companyId, id, result.model, result.inputTokens, result.outputTokens, result.cost, now)
    }
}
