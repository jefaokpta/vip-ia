package br.com.vipsolutions.vipia.agent

import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.CrudRepository

interface LlmModelRepository : CrudRepository<LlmModelEntity, Long> {

    @Query("SELECT * FROM llm_model WHERE active = TRUE ORDER BY priority")
    fun findActiveOrdered(): List<LlmModelEntity>
}
