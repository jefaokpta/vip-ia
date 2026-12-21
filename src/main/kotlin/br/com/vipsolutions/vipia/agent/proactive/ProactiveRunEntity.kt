package br.com.vipsolutions.vipia.agent.proactive

import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/**
 * Uma execução de agente proativo numa hora marcada (`runDate`/`runHour` em horário de Brasília); também é a fila.
 * Única por (empresa, agente, dia, hora). Mudanças de estado só por UPDATEs explícitos no repositório.
 */
@Table("proactive_run")
data class ProactiveRunEntity(
    @Id
    val id: Long? = null,
    val companyId: String,
    val agentId: Long,
    val agentVersion: Int,
    val runDate: LocalDate,
    val runHour: Int,
    val status: TranscriptionStatus,
    val attempts: Int = 0,
    val nextAttemptAt: Instant,
    val lastError: String? = null,
    val resultText: String? = null,
    /** Respostas do agente de origem enviadas ao LLM. */
    val sourceCount: Int? = null,
    /** Respostas do agente de origem existentes na janela (pode passar do limite enviado). */
    val sourceTotal: Int? = null,
    val modelUsed: String? = null,
    val promptSnapshot: String? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cost: BigDecimal? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
)
