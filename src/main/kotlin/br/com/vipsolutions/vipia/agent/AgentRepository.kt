package br.com.vipsolutions.vipia.agent

import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.query.Param

interface AgentRepository : CrudRepository<AgentEntity, Long> {

    /** Agentes ativos da plataforma (dono nulo), da própria empresa ou públicos. */
    @Query(
        """SELECT * FROM agent
           WHERE active = TRUE
             AND (owner_company_id IS NULL OR owner_company_id = :companyId OR visibility = 'PUBLIC')
           ORDER BY name, id"""
    )
    fun findVisibleTo(@Param("companyId") companyId: String): List<AgentEntity>

    /** Inativos que a empresa pode reativar: os próprios e, com `platform`, os da plataforma (dono nulo). */
    @Query(
        """SELECT * FROM agent
           WHERE active = FALSE AND (owner_company_id = :companyId OR (:platform = TRUE AND owner_company_id IS NULL))"""
    )
    fun findInactiveEditableBy(@Param("companyId") companyId: String, @Param("platform") platform: Boolean): List<AgentEntity>

    @Query(
        """SELECT * FROM agent
           WHERE id = :id AND active = TRUE
             AND (owner_company_id IS NULL OR owner_company_id = :companyId OR visibility = 'PUBLIC')"""
    )
    fun findByIdVisibleTo(@Param("id") id: Long, @Param("companyId") companyId: String): AgentEntity?

    @Query("SELECT COUNT(*) > 0 FROM agent WHERE kind = 'PROACTIVE' AND active = TRUE AND source_agent_id = :sourceId")
    fun isSourceOfActiveProactive(@Param("sourceId") sourceId: Long): Boolean

    /** Proativos ativos que a empresa ligou no automático e ainda são visíveis a ela (mesma regra de findVisibleTo). */
    @Query(
        """SELECT a.* FROM agent a
           JOIN company_agent_auto c ON c.agent_id = a.id AND c.company_id = :companyId
           WHERE a.kind = 'PROACTIVE' AND a.active = TRUE
             AND (a.owner_company_id IS NULL OR a.owner_company_id = :companyId OR a.visibility = 'PUBLIC')
           ORDER BY a.name, a.id"""
    )
    fun findActiveProactiveOf(@Param("companyId") companyId: String): List<AgentEntity>
}
