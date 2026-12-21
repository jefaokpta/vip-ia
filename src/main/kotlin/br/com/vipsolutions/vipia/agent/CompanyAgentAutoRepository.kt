package br.com.vipsolutions.vipia.agent

import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import java.time.Instant

interface CompanyAgentAutoRepository : Repository<CompanyAgentAutoEntity, String> {

    /**
     * Liga o automático ou troca a direção de um vínculo existente, num único comando (sem corrida entre UPDATE e
     * INSERT em PUTs simultâneos). `VALUES()` é obsoleto no MySQL 8 mas ainda suportado; o alias de linha não roda no H2.
     */
    @Modifying
    @Query(
        """INSERT INTO company_agent_auto (company_id, agent_id, call_direction, created_at)
           VALUES (:companyId, :agentId, :direction, :now)
           ON DUPLICATE KEY UPDATE call_direction = VALUES(call_direction)"""
    )
    fun link(
        @Param("companyId") companyId: String,
        @Param("agentId") agentId: Long,
        @Param("direction") direction: CallDirection,
        @Param("now") now: Instant,
    ): Int

    @Modifying
    @Query("DELETE FROM company_agent_auto WHERE company_id = :companyId AND agent_id = :agentId")
    fun unlink(@Param("companyId") companyId: String, @Param("agentId") agentId: Long): Int

    /** Remove o agente do automático de todas as empresas (exclusão do agente). */
    @Modifying
    @Query("DELETE FROM company_agent_auto WHERE agent_id = :agentId")
    fun unlinkAll(@Param("agentId") agentId: Long): Int

    @Query("SELECT COUNT(*) > 0 FROM company_agent_auto WHERE company_id = :companyId AND agent_id = :agentId")
    fun exists(@Param("companyId") companyId: String, @Param("agentId") agentId: Long): Boolean

    /**
     * Ids dos agentes por chamada ativos no automático da empresa, ainda visíveis a ela (mesma regra de findVisibleTo) e
     * configurados para a direção da chamada (`userfield`) ou para BOTH.
     */
    @Query(
        """SELECT c.agent_id FROM company_agent_auto c
           JOIN agent a ON a.id = c.agent_id
           WHERE c.company_id = :companyId AND a.active = TRUE AND a.kind = 'PER_CALL'
             AND (a.owner_company_id IS NULL OR a.owner_company_id = :companyId OR a.visibility = 'PUBLIC')
             AND (c.call_direction = 'BOTH' OR c.call_direction = :userfield)
           ORDER BY c.agent_id"""
    )
    fun activeAgentIdsFor(@Param("companyId") companyId: String, @Param("userfield") userfield: String): List<Long>

    /** Vínculos de todas as empresas com proativos ativos e ainda visíveis a elas (quem roda na agenda). */
    @Query(
        """SELECT c.* FROM company_agent_auto c
           JOIN agent a ON a.id = c.agent_id
           WHERE a.kind = 'PROACTIVE' AND a.active = TRUE
             AND (a.owner_company_id IS NULL OR a.owner_company_id = c.company_id OR a.visibility = 'PUBLIC')
           ORDER BY c.agent_id, c.company_id"""
    )
    fun findActiveProactive(): List<CompanyAgentAutoEntity>

    /** Vínculos da empresa (qualquer direção), para mostrar a direção de cada agente na API. */
    @Query("SELECT * FROM company_agent_auto WHERE company_id = :companyId")
    fun findByCompany(@Param("companyId") companyId: String): List<CompanyAgentAutoEntity>

    @Query("SELECT call_direction FROM company_agent_auto WHERE company_id = :companyId AND agent_id = :agentId")
    fun directionOf(@Param("companyId") companyId: String, @Param("agentId") agentId: Long): CallDirection?
}
