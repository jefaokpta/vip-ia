package br.com.vipsolutions.vipia.agent

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant

/** Modelo do OpenRouter, global da plataforma. `priority` 1 é tentado primeiro. */
@Table("llm_model")
data class LlmModelEntity(
    @Id
    val id: Long? = null,
    val model: String,
    val priority: Int,
    val active: Boolean = true,
    val updatedAt: Instant,
)
