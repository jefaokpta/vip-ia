package br.com.vipsolutions.vipia.agent

import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import java.time.Instant

interface CompanyAgentAutoRepository : Repository<CompanyAgentAutoEntity, String> {

    /** Idempotente: se o vínculo já existe, não faz nada (NOT EXISTS funciona no MySQL e no H2). */
    @Modifying
    @Query(
        """INSERT INTO company_agent_auto (company_id, agent_id, created_at)
           SELECT :companyId, :agentId, :now
           FROM (SELECT 1) AS dummy
           WHERE NOT EXISTS (SELECT 1 FROM company_agent_auto WHERE company_id = :companyId AND agent_id = :agentId)"""
    )
    fun link(@Param("companyId") companyId: String, @Param("agentId") agentId: Long, @Param("now") now: Instant): Int

    @Modifying
    @Query("DELETE FROM company_agent_auto WHERE company_id = :companyId AND agent_id = :agentId")
    fun unlink(@Param("companyId") companyId: String, @Param("agentId") agentId: Long): Int

    @Query("SELECT COUNT(*) > 0 FROM company_agent_auto WHERE company_id = :companyId AND agent_id = :agentId")
    fun exists(@Param("companyId") companyId: String, @Param("agentId") agentId: Long): Boolean

    /** Ids dos agentes ativos no automático da empresa e ainda visíveis a ela (mesma regra de findVisibleTo). */
    @Query(
        """SELECT c.agent_id FROM company_agent_auto c
           JOIN agent a ON a.id = c.agent_id
           WHERE c.company_id = :companyId AND a.active = TRUE
             AND (a.owner_company_id IS NULL OR a.owner_company_id = :companyId OR a.visibility = 'PUBLIC')
           ORDER BY c.agent_id"""
    )
    fun activeAgentIdsFor(@Param("companyId") companyId: String): List<Long>
}
