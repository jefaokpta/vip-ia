package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.api.AGENT_READER
import br.com.vipsolutions.vipia.auth.UserPrincipal
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class ProactiveRunView(
    val runDate: LocalDate,
    val runHour: Int,
    val status: TranscriptionStatus,
    val resultText: String?,
    val sourceCount: Int?,
    val sourceTotal: Int?,
    val lastError: String?,
)

/** `previousDay` só vem quando `latest` é de hoje: a última execução DONE do último dia anterior que tenha alguma. */
data class ProactiveLatestResponse(
    val agentId: Long,
    val agentName: String,
    val latest: ProactiveRunView,
    val previousDay: ProactiveRunView?,
)

/** Último resumo com conteúdo de um agente num dia. */
data class ProactiveDailyResponse(val agentId: Long, val agentName: String, val run: ProactiveRunView)

/** Resultados dos agentes proativos ligados na empresa para a tela inicial (todos os supervisores com módulo IA veem todos). */
@RestController
@RequestMapping("/proactive-runs")
class ProactiveRunController(
    private val agentRepository: AgentRepository,
    private val runRepository: ProactiveRunRepository,
    private val clock: Clock,
) {

    @GetMapping("/latest")
    @PreAuthorize(AGENT_READER)
    fun latest(@AuthenticationPrincipal user: UserPrincipal): List<ProactiveLatestResponse> {
        val today = LocalDate.ofInstant(clock.instant(), PROACTIVE_ZONE)
        return agentRepository.findActiveProactiveOf(user.companyId).mapNotNull { agent ->
            val latest = runRepository.findLatestFinished(user.companyId, agent.id!!) ?: return@mapNotNull null
            val previous = if (latest.runDate == today) runRepository.findLastDoneBefore(user.companyId, agent.id, today) else null
            ProactiveLatestResponse(agent.id, agent.name, latest.toView(), previous?.toView())
        }
    }

    /**
     * Resumos do relatório de chamadas: o último de cada agente em cada dia do período. É histórico, então inclui agentes
     * que a empresa já desligou; os excluídos ficam de fora.
     */
    @GetMapping("/daily")
    @PreAuthorize(AGENT_READER)
    fun daily(
        @AuthenticationPrincipal user: UserPrincipal,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
    ): List<ProactiveDailyResponse> {
        if (to < from || ChronoUnit.DAYS.between(from, to) > MAX_DAYS) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Periodo invalido (maximo de $MAX_DAYS dias)")
        }
        val runs = runRepository.findLastOfEachDay(user.companyId, from, to)
        val names = agentRepository.findAllById(runs.map { it.agentId }.toSet()).associate { it.id!! to it.name }
        return runs.mapNotNull { run -> names[run.agentId]?.let { ProactiveDailyResponse(run.agentId, it, run.toView()) } }
    }

    private companion object {
        /** O relatório permite até 2 meses. */
        const val MAX_DAYS = 100L
    }

    private fun ProactiveRunEntity.toView() =
        ProactiveRunView(runDate, runHour, status, resultText, sourceCount, sourceTotal, lastError)
}
