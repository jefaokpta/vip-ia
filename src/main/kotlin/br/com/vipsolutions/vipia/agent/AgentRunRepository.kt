package br.com.vipsolutions.vipia.agent

import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant

interface AgentRunRepository : CrudRepository<AgentRunEntity, Long> {

    @Query(
        """SELECT * FROM agent_run
           WHERE status IN ('PENDING', 'RETRY') AND next_attempt_at <= :now
           ORDER BY next_attempt_at
           LIMIT :limit"""
    )
    fun findDue(@Param("now") now: Instant, @Param("limit") limit: Int): List<AgentRunEntity>

    /** Reivindica a execução de forma atômica: retorna 1 só para quem conseguiu mudar para PROCESSING. */
    @Modifying
    @Query("UPDATE agent_run SET status = 'PROCESSING', updated_at = :now WHERE id = :id AND status IN ('PENDING', 'RETRY')")
    fun claim(@Param("id") id: Long, @Param("now") now: Instant): Int

    @Modifying
    @Query(
        """UPDATE agent_run
           SET status = 'RETRY', attempts = :attempts, next_attempt_at = :nextAttemptAt, last_error = :error, updated_at = :now
           WHERE id = :id AND status = 'PROCESSING'"""
    )
    fun markRetry(
        @Param("id") id: Long,
        @Param("attempts") attempts: Int,
        @Param("nextAttemptAt") nextAttemptAt: Instant,
        @Param("error") error: String,
        @Param("now") now: Instant,
    ): Int

    @Modifying
    @Query("UPDATE agent_run SET status = 'FAILED', attempts = :attempts, last_error = :error, updated_at = :now WHERE id = :id AND status = 'PROCESSING'")
    fun markFailed(
        @Param("id") id: Long,
        @Param("attempts") attempts: Int,
        @Param("error") error: String,
        @Param("now") now: Instant,
    ): Int

    /** Só conclui quem ainda está em PROCESSING (retorna 0 se a execução foi devolvida à fila enquanto rodava). */
    @Modifying
    @Query(
        """UPDATE agent_run
           SET status = 'DONE', result_text = :resultText, model_used = :modelUsed, prompt_snapshot = :promptSnapshot,
               input_tokens = :inputTokens, output_tokens = :outputTokens, cost = :cost, last_error = NULL, updated_at = :now
           WHERE id = :id AND status = 'PROCESSING'"""
    )
    fun markDone(
        @Param("id") id: Long,
        @Param("resultText") resultText: String,
        @Param("modelUsed") modelUsed: String,
        @Param("promptSnapshot") promptSnapshot: String,
        @Param("inputTokens") inputTokens: Int?,
        @Param("outputTokens") outputTokens: Int?,
        @Param("cost") cost: BigDecimal?,
        @Param("now") now: Instant,
    ): Int

    /** PROCESSING parado desde antes de `before` volta para a fila, contando como uma tentativa. */
    @Modifying
    @Query(
        """UPDATE agent_run
           SET status = 'RETRY', attempts = attempts + 1, next_attempt_at = :now, updated_at = :now
           WHERE status = 'PROCESSING' AND updated_at < :before"""
    )
    fun resetStale(@Param("before") before: Instant, @Param("now") now: Instant): Int

    /** Guarda o nome do agente nas execuções dele, antes de o agente ser excluído. */
    @Modifying
    @Query("UPDATE agent_run SET agent_name = :name WHERE agent_id = :agentId")
    fun keepAgentName(@Param("agentId") agentId: Long, @Param("name") name: String): Int

    @Query("SELECT * FROM agent_run WHERE transcription_id IN (:ids) ORDER BY id")
    fun findByTranscriptionIds(@Param("ids") ids: Collection<Long>): List<AgentRunEntity>
}
