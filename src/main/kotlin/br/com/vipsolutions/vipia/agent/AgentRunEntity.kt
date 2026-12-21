package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.math.BigDecimal
import java.time.Instant

/**
 * Uma execução de um agente sobre uma transcrição (também é a fila de tarefas). Mudanças de estado são feitas
 * por UPDATEs explícitos no repositório, nunca por save() da entidade inteira.
 */
@Table("agent_run")
data class AgentRunEntity(
    @Id
    val id: Long? = null,
    val companyId: String,
    val agentId: Long,
    /** Nome do agente, gravado só quando ele é excluído, para identificar os resultados que ficam. */
    val agentName: String? = null,
    val agentVersion: Int,
    val transcriptionId: Long,
    val trigger: AgentRunTrigger,
    val status: TranscriptionStatus,
    val attempts: Int = 0,
    val nextAttemptAt: Instant,
    val lastError: String? = null,
    val resultText: String? = null,
    val resultJson: String? = null,
    val resultLabels: String? = null,
    val modelUsed: String? = null,
    val promptSnapshot: String? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cost: BigDecimal? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
)
