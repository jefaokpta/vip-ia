package br.com.vipsolutions.vipia.agent

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant

/**
 * Vínculo de um agente ao modo automático de uma empresa. A chave é composta (company_id, agent_id), por isso
 * o repositório só usa queries explícitas (nunca save()).
 */
@Table("company_agent_auto")
data class CompanyAgentAutoEntity(
    @Id
    val companyId: String,
    val agentId: Long,
    val callDirection: CallDirection,
    val createdAt: Instant,
)
