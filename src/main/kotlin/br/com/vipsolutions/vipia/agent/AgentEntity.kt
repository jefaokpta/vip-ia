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
    val createdAt: Instant,
    val updatedAt: Instant,
)
