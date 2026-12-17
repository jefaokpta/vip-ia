package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.agent.executor.AgentExecutionResult
import br.com.vipsolutions.vipia.usage.UsageService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Grava o resultado da execução proativa e o consumo numa única transação. */
@Service
class ProactiveRunCompletionService(
    private val repository: ProactiveRunRepository,
    private val usageService: UsageService,
    private val clock: Clock,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    fun complete(run: ProactiveRunEntity, sourceCount: Int, sourceTotal: Int, promptSnapshot: String, result: AgentExecutionResult) {
        val id = requireNotNull(run.id) { "Execucao sem id" }
        val now = clock.instant()
        val updated = repository.markDone(
            id, result.text, sourceCount, sourceTotal, result.model, promptSnapshot,
            result.inputTokens, result.outputTokens, result.cost, now,
        )
        if (updated == 0) {
            logger.warn("proactive_run $id >> nao esta mais em PROCESSING; resultado descartado e consumo nao registrado")
            return
        }
        usageService.recordProactiveRun(run.companyId, id, result.model, result.inputTokens, result.outputTokens, result.cost, now)
    }

    /** Dia sem respostas do agente de origem: conclui sem LLM e sem consumo. */
    fun completeEmpty(run: ProactiveRunEntity) {
        repository.markDone(requireNotNull(run.id), null, 0, 0, null, null, null, null, null, clock.instant())
    }
}
