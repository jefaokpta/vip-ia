package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.agent.AgentKind
import br.com.vipsolutions.vipia.agent.AgentProperties
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.LlmModelRepository
import br.com.vipsolutions.vipia.agent.LlmPriceLimitRepository
import br.com.vipsolutions.vipia.agent.PlatformPromptRepository
import br.com.vipsolutions.vipia.agent.executor.AgentExecutionFailedException
import br.com.vipsolutions.vipia.agent.executor.AgentExecutor
import br.com.vipsolutions.vipia.transcription.RetryPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * Consome a fila de execuções proativas: reivindica cada uma, junta as respostas do agente de origem nas chamadas do
 * dia (00h até a hora da execução, Brasília) e chama o executor com o system prompt proativo. Mesmas regras de
 * tentativas do processador por chamada. Execuções rodam em paralelo até maxConcurrency, porque as de
 * todas as empresas vencem na mesma hora.
 */
@Service
class ProactiveRunProcessor(
    private val runRepository: ProactiveRunRepository,
    private val agentRepository: AgentRepository,
    private val autoRepository: CompanyAgentAutoRepository,
    private val sourceRepository: ProactiveSourceRepository,
    private val modelRepository: LlmModelRepository,
    private val executor: AgentExecutor,
    private val platformPromptRepository: PlatformPromptRepository,
    private val priceLimitRepository: LlmPriceLimitRepository,
    private val completionService: ProactiveRunCompletionService,
    private val properties: AgentProperties,
    private val clock: Clock,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)
    private val retryPolicy = RetryPolicy(properties.retryBaseDelay, properties.maxAttempts)

    fun processDueTasks(): Int {
        val now = clock.instant()
        val stale = runRepository.resetStale(now.minus(properties.stuckTimeout), now)
        if (stale > 0) logger.warn("$stale execucao(oes) proativa(s) presa(s) em PROCESSING devolvida(s) para RETRY")
        val due = runRepository.findDue(now, properties.batchSize)
        if (due.isEmpty()) return 0
        val permits = Semaphore(properties.maxConcurrency)
        Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            due.forEach { run ->
                pool.submit {
                    permits.acquire()
                    try {
                        processOne(run)
                    } catch (e: Throwable) {
                        logger.error("proactive_run ${run.id} >> falha ao registrar resultado", e)
                    } finally {
                        permits.release()
                    }
                }
            }
        }
        return due.size
    }

    fun processOne(run: ProactiveRunEntity) {
        val id = requireNotNull(run.id) { "Execucao sem id" }
        if (runRepository.claim(id, clock.instant()) == 0) return
        try {
            val agent = agentRepository.findByIdVisibleTo(run.agentId, run.companyId)
            if (agent == null || agent.kind != AgentKind.PROACTIVE || !autoRepository.exists(run.companyId, run.agentId)) {
                registerFailure(run, "Agente proativo inativo ou desligado", retryable = false)
                return
            }
            val sourceId = agent.sourceAgentId
            val source = sourceId?.let { agentRepository.findByIdVisibleTo(it, run.companyId) }
            if (source == null) {
                registerFailure(run, "Agente de origem inativo ou indisponivel para a empresa", retryable = false)
                return
            }
            val from = run.runDate.atStartOfDay(PROACTIVE_ZONE).toInstant()
            val to = run.runDate.atTime(LocalTime.of(run.runHour, 0)).atZone(PROACTIVE_ZONE).toInstant()
            val answers = sourceRepository.answers(run.companyId, source.id!!, from, to, properties.proactiveMaxAnswers)
            if (answers.items.isEmpty()) {
                completionService.completeEmpty(run)
                logger.info("proactive_run $id >> sem respostas do agente de origem ate ${run.runHour}h")
                return
            }
            val content = answers.items.joinToString("\n\n") { "Chamada ${HOUR.format(ZonedDateTime.ofInstant(it.callStartTime, PROACTIVE_ZONE))} — ${it.text}" }
            val models = modelRepository.findActiveOrdered().map { it.model }
            val platformPrompt = platformPromptRepository.current(PlatformPromptRepository.PROACTIVE).trim()
            val result = executor.execute(priceLimitRepository.current(), platformPrompt, content, agent.prompt, models)
            val snapshot = if (platformPrompt.isEmpty()) agent.prompt else "$platformPrompt\n\n${agent.prompt}"
            completionService.complete(run, answers.items.size, answers.total, snapshot, result)
            logger.info("proactive_run $id >> agente ${agent.id} executado com ${result.model} sobre ${answers.items.size} resposta(s)")
        } catch (e: AgentExecutionFailedException) {
            registerFailure(run, e.message ?: "Falha na execucao do agente", e.retryable)
        } catch (e: Throwable) {
            logger.error("proactive_run $id >> erro inesperado", e)
            registerFailure(run, e.message ?: e.javaClass.simpleName, retryable = true)
        }
    }

    private fun registerFailure(run: ProactiveRunEntity, error: String, retryable: Boolean) {
        val id = requireNotNull(run.id)
        val attempts = run.attempts + 1
        val now = clock.instant()
        val message = error.take(1000)
        if (!retryable || retryPolicy.shouldGiveUp(attempts)) {
            runRepository.markFailed(id, attempts, message, now)
            logger.warn("proactive_run $id >> FALHOU apos $attempts tentativa(s): $message")
        } else {
            val next = retryPolicy.nextAttemptAt(attempts, now)
            runRepository.markRetry(id, attempts, next, message, now)
            logger.info("proactive_run $id >> reagendado para $next: $message")
        }
    }

    private companion object {
        val HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
