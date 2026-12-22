package br.com.vipsolutions.vipia.search

import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.query.Param
import java.time.Instant

interface EmbeddingJobRepository : CrudRepository<EmbeddingJobEntity, Long> {

    /** Idempotente pela chave única (transcrição, modelo). */
    @Modifying
    @Query(
        """INSERT IGNORE INTO embedding_job
               (company_id, transcription_id, model, status, attempts, next_attempt_at, created_at, updated_at)
           VALUES (:companyId, :transcriptionId, :model, 'PENDING', 0, :now, :now, :now)"""
    )
    fun enqueue(
        @Param("companyId") companyId: String,
        @Param("transcriptionId") transcriptionId: Long,
        @Param("model") model: String,
        @Param("now") now: Instant,
    ): Int

    @Query(
        """SELECT * FROM embedding_job
           WHERE status IN ('PENDING', 'RETRY') AND next_attempt_at <= :now
           ORDER BY next_attempt_at
           LIMIT :limit"""
    )
    fun findDue(@Param("now") now: Instant, @Param("limit") limit: Int): List<EmbeddingJobEntity>

    @Modifying
    @Query("UPDATE embedding_job SET status = 'PROCESSING', updated_at = :now WHERE id = :id AND status IN ('PENDING', 'RETRY')")
    fun claim(@Param("id") id: Long, @Param("now") now: Instant): Int

    @Modifying
    @Query(
        """UPDATE embedding_job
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
    @Query("UPDATE embedding_job SET status = 'FAILED', attempts = :attempts, last_error = :error, updated_at = :now WHERE id = :id AND status = 'PROCESSING'")
    fun markFailed(
        @Param("id") id: Long,
        @Param("attempts") attempts: Int,
        @Param("error") error: String,
        @Param("now") now: Instant,
    ): Int

    /** Só conclui quem ainda está em PROCESSING (0 se o item foi devolvido à fila enquanto rodava). */
    @Modifying
    @Query("UPDATE embedding_job SET status = 'DONE', last_error = NULL, updated_at = :now WHERE id = :id AND status = 'PROCESSING'")
    fun markDone(@Param("id") id: Long, @Param("now") now: Instant): Int

    /** PROCESSING parado desde antes de `before` volta para a fila, contando como uma tentativa. */
    @Modifying
    @Query(
        """UPDATE embedding_job
           SET status = 'RETRY', attempts = attempts + 1, next_attempt_at = :now, updated_at = :now
           WHERE status = 'PROCESSING' AND updated_at < :before"""
    )
    fun resetStale(@Param("before") before: Instant, @Param("now") now: Instant): Int
}
