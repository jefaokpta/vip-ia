package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.agent.executor.AgentExecutionFailedException
import br.com.vipsolutions.vipia.agent.executor.AgentExecutor
import br.com.vipsolutions.vipia.agent.speaker.SpeakerIdentificationService
import br.com.vipsolutions.vipia.agent.speaker.speakerLabel
import br.com.vipsolutions.vipia.transcription.RetryPolicy
import br.com.vipsolutions.vipia.transcription.turn.TurnService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * Consome a fila de execuções de agentes: busca as vencidas, reivindica cada uma atomicamente (claim), monta a
 * transcrição em turnos, chama o executor (OpenRouter) e conclui. Falha vira RETRY (com backoff) ou FAILED.
 * Roda cada execução numa virtual thread, limitado por maxConcurrency. A lista de modelos é lida do banco a
 * cada execução, então mudanças valem sem restart.
 */
@Service
class AgentRunProcessor(
    private val runRepository: AgentRunRepository,
    private val agentRepository: AgentRepository,
    private val autoRepository: CompanyAgentAutoRepository,
    private val modelRepository: LlmModelRepository,
    private val turnService: TurnService,
    private val executor: AgentExecutor,
    private val platformPromptRepository: PlatformPromptRepository,
    private val priceLimitRepository: LlmPriceLimitRepository,
    private val speakerService: SpeakerIdentificationService,
    private val completionService: AgentRunCompletionService,
    private val properties: AgentProperties,
    private val clock: Clock,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)
    private val retryPolicy = RetryPolicy(properties.retryBaseDelay, properties.maxAttempts)

    fun processDueTasks(): Int {
        val now = clock.instant()
        val stale = runRepository.resetStale(now.minus(properties.stuckTimeout), now)
        if (stale > 0) logger.warn("$stale execucao(oes) de agente presa(s) em PROCESSING devolvida(s) para RETRY")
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
                        // sem isso a exceção fica no Future descartado e a execução some em PROCESSING sem log
                        logger.error("agent_run ${run.id} >> falha ao registrar resultado", e)
                    } finally {
                        permits.release()
                    }
                }
            }
        }
        return due.size
    }

    fun processOne(run: AgentRunEntity) {
        val id = requireNotNull(run.id) { "Execucao sem id" }
        if (runRepository.claim(id, clock.instant()) == 0) return
        try {
            val agent = agentRepository.findByIdVisibleTo(run.agentId, run.companyId)
            if (agent == null || agent.kind != AgentKind.PER_CALL ||
                (run.trigger == AgentRunTrigger.AUTO && !autoRepository.exists(run.companyId, run.agentId))
            ) {
                registerFailure(run, "Agente inativo ou desvinculado", retryable = false)
                return
            }
            if (agent.outputType != OutputType.TEXT) {
                registerFailure(run, "output_type nao suportado: ${agent.outputType}", retryable = false)
                return
            }
            val turns = turnService.turnsOf(run.transcriptionId)
            if (turns.isEmpty()) {
                registerFailure(run, "Transcricao sem falas", retryable = false)
                return
            }
            // nomes inferidos (uma vez por gravação); sem nome, "Pessoa A"
            val names = speakerService.namesFor(run.transcriptionId, run.companyId, turns)
            val transcript = turns.joinToString("\n") { "${names[it.speaker] ?: speakerLabel(it.speaker)}: ${it.content}" }
            val models = modelRepository.findActiveOrdered().map { it.model }
            val platformPrompt = platformPromptRepository.current().trim()
            val result = executor.execute(priceLimitRepository.current(), platformPrompt, transcript, agent.prompt, models)
            val snapshot = if (platformPrompt.isEmpty()) agent.prompt else "$platformPrompt\n\n${agent.prompt}"
            completionService.complete(run, snapshot, result)
            logger.info("agent_run $id >> agente ${agent.id} executado com ${result.model}")
        } catch (e: AgentExecutionFailedException) {
            registerFailure(run, e.message ?: "Falha na execucao do agente", e.retryable)
        } catch (e: Throwable) {
            logger.error("agent_run $id >> erro inesperado", e)
            registerFailure(run, e.message ?: e.javaClass.simpleName, retryable = true)
        }
    }

    private fun registerFailure(run: AgentRunEntity, error: String, retryable: Boolean) {
        val id = requireNotNull(run.id)
        val attempts = run.attempts + 1
        val now = clock.instant()
        val message = error.take(1000)
        if (!retryable || retryPolicy.shouldGiveUp(attempts)) {
            runRepository.markFailed(id, attempts, message, now)
            logger.warn("agent_run $id >> FALHOU apos $attempts tentativa(s): $message")
        } else {
            val next = retryPolicy.nextAttemptAt(attempts, now)
            runRepository.markRetry(id, attempts, next, message, now)
            logger.info("agent_run $id >> reagendado para $next: $message")
        }
    }
}
