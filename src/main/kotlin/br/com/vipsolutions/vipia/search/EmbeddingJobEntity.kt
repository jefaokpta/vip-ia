package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant

/** Fila de geração de embeddings de uma transcrição com um modelo. Estados mudam só por UPDATEs explícitos. */
@Table("embedding_job")
data class EmbeddingJobEntity(
    @Id
    val id: Long? = null,
    val companyId: String,
    val transcriptionId: Long,
    val model: String,
    val status: TranscriptionStatus,
    val attempts: Int = 0,
    val nextAttemptAt: Instant,
    val lastError: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
)
