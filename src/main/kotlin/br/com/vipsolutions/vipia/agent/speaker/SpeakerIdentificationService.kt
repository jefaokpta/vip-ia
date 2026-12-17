package br.com.vipsolutions.vipia.agent.speaker

import br.com.vipsolutions.vipia.agent.LlmModelRepository
import br.com.vipsolutions.vipia.agent.LlmPriceLimitRepository
import br.com.vipsolutions.vipia.agent.PlatformPromptRepository
import br.com.vipsolutions.vipia.agent.executor.AgentExecutor
import br.com.vipsolutions.vipia.transcription.turn.Turn
import br.com.vipsolutions.vipia.usage.UsageService
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * Identifica o nome dos locutores de uma transcrição uma única vez (na primeira execução de agente que chegar).
 * Nunca impede o agente: qualquer falha devolve mapa vazio e marca FAILED, sem nova tentativa.
 */
@Service
class SpeakerIdentificationService(
    private val repository: SpeakerNamesRepository,
    private val modelRepository: LlmModelRepository,
    private val executor: AgentExecutor,
    private val platformPromptRepository: PlatformPromptRepository,
    private val priceLimitRepository: LlmPriceLimitRepository,
    private val usageService: UsageService,
    private val clock: Clock,
    /** Quanto esperar quando outra execução está identificando a mesma transcrição. */
    private val maxWait: Duration,
    private val pollEvery: Duration,
) {

    @Autowired
    constructor(
        repository: SpeakerNamesRepository,
        modelRepository: LlmModelRepository,
        executor: AgentExecutor,
        platformPromptRepository: PlatformPromptRepository,
        priceLimitRepository: LlmPriceLimitRepository,
        usageService: UsageService,
        clock: Clock,
    ) : this(
        repository, modelRepository, executor, platformPromptRepository, priceLimitRepository, usageService, clock,
        Duration.ofSeconds(30), Duration.ofSeconds(1),
    )

    private val logger = LoggerFactory.getLogger(this::class.java)

    fun namesFor(transcriptionId: Long, companyId: String, turns: List<Turn>): Map<Int, String> {
        val prompt = platformPromptRepository.current(PlatformPromptRepository.SPEAKERS).trim()
        if (prompt.isEmpty() || turns.isEmpty()) return emptyMap()
        val now = clock.instant()
        if (repository.claim(transcriptionId, now, now.minus(STALE)) == 1) return identify(transcriptionId, companyId, turns, prompt)
        return awaitOther(transcriptionId)
    }

    private fun identify(id: Long, companyId: String, turns: List<Turn>, prompt: String): Map<Int, String> {
        try {
            val transcript = turns.joinToString("\n") { "${speakerLabel(it.speaker)}: ${it.content}" }
            val models = modelRepository.findActiveOrdered().map { it.model }
            val result = executor.execute(priceLimitRepository.current(), prompt, transcript, null, models)
            val names = SpeakerNamesParser.parse(result.text, turns.map { it.speaker }.toSet())
            if (names == null) {
                repository.markFailed(id, clock.instant())
                logger.warn("transcription $id >> identificacao de locutores sem JSON valido")
                return emptyMap()
            }
            val now = clock.instant()
            repository.markDone(id, names, now)
            usageService.recordSpeakerIdentification(companyId, id, result.model, result.inputTokens, result.outputTokens, result.cost, now)
            logger.info("transcription $id >> locutores identificados: ${names.size}")
            return names
        } catch (e: Exception) {
            repository.markFailed(id, clock.instant())
            logger.warn("transcription $id >> falha na identificacao de locutores: ${e.message}")
            return emptyMap()
        }
    }

    /** Espera a outra execução terminar; PROCESSING antigo (> 5 min) ou fim da espera segue sem nomes. */
    private fun awaitOther(id: Long): Map<Int, String> {
        val deadline = System.nanoTime() + maxWait.toNanos()
        while (true) {
            val state = repository.state(id) ?: return emptyMap()
            when (state.status) {
                SpeakerStatus.DONE -> return state.names
                SpeakerStatus.FAILED, null -> return emptyMap()
                SpeakerStatus.PROCESSING -> {
                    val stale = state.changedAt?.isBefore(clock.instant().minus(STALE)) ?: true
                    if (stale || System.nanoTime() >= deadline) return emptyMap()
                    Thread.sleep(pollEvery.toMillis())
                }
            }
        }
    }

    private companion object {
        val STALE: Duration = Duration.ofMinutes(5)
    }
}
