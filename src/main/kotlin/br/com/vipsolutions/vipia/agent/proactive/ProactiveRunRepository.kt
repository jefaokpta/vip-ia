package br.com.vipsolutions.vipia.agent.proactive

import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

interface ProactiveRunRepository : CrudRepository<ProactiveRunEntity, Long> {

    /**
     * Cria a execução PENDING da hora, idempotente pela chave única (company_id, agent_id, run_date, run_hour): várias instâncias
     * ou varreduras na mesma hora não duplicam. Retorna 1 quando inseriu.
     */
    @Modifying
    @Query(
        """INSERT INTO proactive_run (company_id, agent_id, agent_version, run_date, run_hour, status, attempts,
                                      next_attempt_at, created_at, updated_at)
           VALUES (:companyId, :agentId, :agentVersion, :runDate, :runHour, 'PENDING', 0, :now, :now, :now)
           ON DUPLICATE KEY UPDATE agent_id = agent_id"""
    )
    fun insertIfAbsent(
        @Param("companyId") companyId: String,
        @Param("agentId") agentId: Long,
        @Param("agentVersion") agentVersion: Int,
        @Param("runDate") runDate: LocalDate,
        @Param("runHour") runHour: Int,
        @Param("now") now: Instant,
    ): Int

    @Query("SELECT COUNT(*) > 0 FROM proactive_run WHERE company_id = :companyId AND agent_id = :agentId AND run_date = :runDate AND run_hour = :runHour")
    fun exists(
        @Param("companyId") companyId: String,
        @Param("agentId") agentId: Long,
        @Param("runDate") runDate: LocalDate,
        @Param("runHour") runHour: Int,
    ): Boolean

    @Query(
        """SELECT * FROM proactive_run
           WHERE status IN ('PENDING', 'RETRY') AND next_attempt_at <= :now
           ORDER BY next_attempt_at
           LIMIT :limit"""
    )
    fun findDue(@Param("now") now: Instant, @Param("limit") limit: Int): List<ProactiveRunEntity>

    @Modifying
    @Query("UPDATE proactive_run SET status = 'PROCESSING', updated_at = :now WHERE id = :id AND status IN ('PENDING', 'RETRY')")
    fun claim(@Param("id") id: Long, @Param("now") now: Instant): Int

    @Modifying
    @Query(
        """UPDATE proactive_run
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
    @Query("UPDATE proactive_run SET status = 'FAILED', attempts = :attempts, last_error = :error, updated_at = :now WHERE id = :id AND status = 'PROCESSING'")
    fun markFailed(
        @Param("id") id: Long,
        @Param("attempts") attempts: Int,
        @Param("error") error: String,
        @Param("now") now: Instant,
    ): Int

    /** Só conclui quem ainda está em PROCESSING. `resultText`/modelo nulos = dia sem respostas (LLM não chamado). */
    @Modifying
    @Query(
        """UPDATE proactive_run
           SET status = 'DONE', result_text = :resultText, source_count = :sourceCount, source_total = :sourceTotal,
               model_used = :modelUsed, prompt_snapshot = :promptSnapshot, input_tokens = :inputTokens,
               output_tokens = :outputTokens, cost = :cost, last_error = NULL, updated_at = :now
           WHERE id = :id AND status = 'PROCESSING'"""
    )
    fun markDone(
        @Param("id") id: Long,
        @Param("resultText") resultText: String?,
        @Param("sourceCount") sourceCount: Int,
        @Param("sourceTotal") sourceTotal: Int,
        @Param("modelUsed") modelUsed: String?,
        @Param("promptSnapshot") promptSnapshot: String?,
        @Param("inputTokens") inputTokens: Int?,
        @Param("outputTokens") outputTokens: Int?,
        @Param("cost") cost: BigDecimal?,
        @Param("now") now: Instant,
    ): Int

    @Modifying
    @Query(
        """UPDATE proactive_run
           SET status = 'RETRY', attempts = attempts + 1, next_attempt_at = :now, updated_at = :now
           WHERE status = 'PROCESSING' AND updated_at < :before"""
    )
    fun resetStale(@Param("before") before: Instant, @Param("now") now: Instant): Int

    /** Execução concluída (DONE ou FAILED) mais recente do agente na empresa. */
    @Query(
        """SELECT * FROM proactive_run
           WHERE company_id = :companyId AND agent_id = :agentId AND status IN ('DONE', 'FAILED')
           ORDER BY run_date DESC, run_hour DESC LIMIT 1"""
    )
    fun findLatestFinished(@Param("companyId") companyId: String, @Param("agentId") agentId: Long): ProactiveRunEntity?

    /** Última execução DONE do dia mais recente antes de `before` que tenha alguma. */
    @Query(
        """SELECT * FROM proactive_run
           WHERE company_id = :companyId AND agent_id = :agentId AND status = 'DONE' AND run_date < :before
           ORDER BY run_date DESC, run_hour DESC LIMIT 1"""
    )
    fun findLastDoneBefore(
        @Param("companyId") companyId: String,
        @Param("agentId") agentId: Long,
        @Param("before") before: LocalDate,
    ): ProactiveRunEntity?
}
