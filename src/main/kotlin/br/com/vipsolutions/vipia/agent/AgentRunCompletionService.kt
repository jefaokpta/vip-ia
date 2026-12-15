package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.agent.executor.AgentExecutionResult
import br.com.vipsolutions.vipia.usage.UsageService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Grava o resultado da execução e o consumo (tokens/custo) numa única transação. */
@Service
class AgentRunCompletionService(
    private val repository: AgentRunRepository,
    private val usageService: UsageService,
    private val clock: Clock,
) {

    @Transactional
    fun complete(run: AgentRunEntity, promptSnapshot: String, result: AgentExecutionResult) {
        val id = requireNotNull(run.id) { "Execucao sem id" }
        val now = clock.instant()
        repository.markDone(
            id, result.text, result.model, promptSnapshot, result.inputTokens, result.outputTokens, result.cost, now,
        )
        usageService.recordAgentRun(run.companyId, id, result.model, result.inputTokens, result.outputTokens, result.cost, now)
    }
}
