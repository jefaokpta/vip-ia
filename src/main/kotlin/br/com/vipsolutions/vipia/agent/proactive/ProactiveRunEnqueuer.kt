package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.ZonedDateTime

/**
 * Cria as execuções da hora atual (Brasília) para os agentes proativos ativos que marcaram essa hora e esse dia, uma
 * para cada empresa que ligou o agente no automático.
 * Chamado a cada minuto; a chave única torna repetições inofensivas. Horas perdidas com o serviço parado não são
 * recuperadas.
 */
@Service
class ProactiveRunEnqueuer(
    private val agentRepository: AgentRepository,
    private val autoRepository: CompanyAgentAutoRepository,
    private val runRepository: ProactiveRunRepository,
    private val clock: Clock,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    fun enqueueDue(): Int {
        val now = clock.instant()
        val local = ZonedDateTime.ofInstant(now, PROACTIVE_ZONE)
        val hour = local.hour
        val day = local.dayOfWeek.value
        val links = autoRepository.findActiveProactive()
        if (links.isEmpty()) return 0
        val dueAgents = agentRepository.findAllById(links.map { it.agentId }.toSet())
            .filter { hour in csvInts(it.scheduleHours) && day in csvInts(it.scheduleDays) }
            .associateBy { it.id!! }
        var created = 0
        links.filter { it.agentId in dueAgents }
            // o exists evita o upsert (e a contagem enganosa do MySQL) nas varreduras seguintes da mesma hora;
            // a chave única continua protegendo a corrida entre instâncias
            .filterNot { runRepository.exists(it.companyId, it.agentId, local.toLocalDate(), hour) }
            .forEach { link ->
                val version = dueAgents.getValue(link.agentId).version
                runRepository.insertIfAbsent(link.companyId, link.agentId, version, local.toLocalDate(), hour, now)
                created++
            }
        if (created > 0) logger.info("$created execucao(oes) proativa(s) criada(s) para ${local.toLocalDate()} ${hour}h")
        return created
    }
}
