package br.com.vipsolutions.vipia.agent

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant

/**
 * Agente de IA (um prompt). `ownerCompanyId` nulo = agente da plataforma. Não há modelo por agente:
 * os modelos são globais, em `llm_model`.
 */
@Table("agent")
data class AgentEntity(
    @Id
    val id: Long? = null,
    val ownerCompanyId: String? = null,
    val name: String,
    val description: String? = null,
    val prompt: String,
    val outputType: OutputType,
    val outputLabels: String? = null,
    val outputSchema: String? = null,
    val visibility: AgentVisibility,
    val version: Int = 1,
    val active: Boolean = true,
    val kind: AgentKind = AgentKind.PER_CALL,
    /** Só PROACTIVE: agente cujas respostas do dia são analisadas. */
    val sourceAgentId: Long? = null,
    /** Só PROACTIVE: CSV de horas 1..23 (horário de Brasília). */
    val scheduleHours: String? = null,
    /** Só PROACTIVE: CSV de dias ISO 1 (segunda)..7 (domingo). */
    val scheduleDays: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
)
