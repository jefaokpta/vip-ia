package br.com.vipsolutions.vipia.agent

import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DuplicateKeyException
import java.math.BigDecimal

class AgentRunRepositoryTest : IntegrationTest() {

    @Autowired
    lateinit var runRepository: AgentRunRepository

    @Autowired
    lateinit var agentRepository: AgentRepository

    @Autowired
    lateinit var autoRepository: CompanyAgentAutoRepository

    private fun agent(active: Boolean = true, owner: String? = null, visibility: AgentVisibility = AgentVisibility.PRIVATE) =
        agentRepository.save(
            AgentEntity(
                ownerCompanyId = owner,
                name = "Resumo",
                prompt = "Resuma",
                outputType = OutputType.TEXT,
                visibility = visibility,
                active = active,
                createdAt = NOW,
                updatedAt = NOW,
            )
        )

    private fun run(
        agentId: Long = 1,
        transcriptionId: Long = 10,
        status: TranscriptionStatus = TranscriptionStatus.PENDING,
        nextAttemptAt: java.time.Instant = NOW.minusSeconds(10),
        agentVersion: Int = 1,
    ) = AgentRunEntity(
        companyId = "100023",
        agentId = agentId,
        agentVersion = agentVersion,
        transcriptionId = transcriptionId,
        trigger = AgentRunTrigger.AUTO,
        status = status,
        nextAttemptAt = nextAttemptAt,
        createdAt = NOW,
        updatedAt = NOW,
    )

    @Test
    fun `findDue retorna PENDING e RETRY vencidos em ordem`() {
        runRepository.save(run(transcriptionId = 1, nextAttemptAt = NOW.minusSeconds(30)))
        runRepository.save(run(transcriptionId = 2, status = TranscriptionStatus.RETRY, nextAttemptAt = NOW.minusSeconds(60)))
        runRepository.save(run(transcriptionId = 3, nextAttemptAt = NOW.plusSeconds(60)))
        runRepository.save(run(transcriptionId = 4, status = TranscriptionStatus.DONE))

        assertEquals(listOf(2L, 1L), runRepository.findDue(NOW, 10).map { it.transcriptionId })
        assertEquals(1, runRepository.findDue(NOW, 1).size)
    }

    @Test
    fun `claim so funciona uma vez`() {
        val id = runRepository.save(run()).id!!

        assertEquals(1, runRepository.claim(id, NOW))
        assertEquals(0, runRepository.claim(id, NOW))
    }

    @Test
    fun `markDone grava texto, modelo, snapshot, tokens e custo`() {
        val id = runRepository.save(run()).id!!
        runRepository.claim(id, NOW)

        assertEquals(1, runRepository.markDone(id, "resumo", "modelo/x", "prompt usado", 100, 50, BigDecimal("0.001234"), NOW))

        val loaded = runRepository.findByTranscriptionIds(listOf(10)).single()
        assertEquals(TranscriptionStatus.DONE, loaded.status)
        assertEquals("resumo", loaded.resultText)
        assertEquals("modelo/x", loaded.modelUsed)
        assertEquals("prompt usado", loaded.promptSnapshot)
        assertEquals(100, loaded.inputTokens)
        assertEquals(50, loaded.outputTokens)
        assertEquals(0, BigDecimal("0.001234").compareTo(loaded.cost))
    }

    @Test
    fun `markDone guarda custo do OpenRouter com 10 casas sem truncar`() {
        val id = runRepository.save(run()).id!!
        runRepository.claim(id, NOW)

        runRepository.markDone(id, "resumo", "modelo/x", "prompt", 225, 212, BigDecimal("0.0000801234"), NOW)

        val loaded = runRepository.findByTranscriptionIds(listOf(10)).single()
        assertEquals(0, BigDecimal("0.0000801234").compareTo(loaded.cost))
    }

    @Test
    fun `markRetry, markFailed e resetStale atualizam o estado`() {
        val id = runRepository.save(run()).id!!
        runRepository.claim(id, NOW.minusSeconds(600))

        assertEquals(1, runRepository.resetStale(NOW.minusSeconds(300), NOW))
        var loaded = runRepository.findByTranscriptionIds(listOf(10)).single()
        assertEquals(TranscriptionStatus.RETRY, loaded.status)
        assertEquals(1, loaded.attempts)

        runRepository.claim(id, NOW)
        runRepository.markRetry(id, 2, NOW.plusSeconds(60), "erro", NOW)
        loaded = runRepository.findByTranscriptionIds(listOf(10)).single()
        assertEquals(2, loaded.attempts)
        assertEquals("erro", loaded.lastError)

        runRepository.claim(id, NOW)
        runRepository.markFailed(id, 3, "fim", NOW)
        loaded = runRepository.findByTranscriptionIds(listOf(10)).single()
        assertEquals(TranscriptionStatus.FAILED, loaded.status)
    }

    @Test
    fun `markDone, markRetry e markFailed nao atualizam run fora de PROCESSING`() {
        val id = runRepository.save(run()).id!!

        assertEquals(0, runRepository.markDone(id, "r", "m", "p", 1, 1, null, NOW))
        assertEquals(0, runRepository.markRetry(id, 1, NOW, "e", NOW))
        assertEquals(0, runRepository.markFailed(id, 1, "e", NOW))
        assertEquals(TranscriptionStatus.PENDING, runRepository.findById(id).get().status)
    }

    @Test
    fun `activeAgentIdsFor ignora agente de outra empresa que virou PRIVATE`() {
        val publico = agent(owner = "999", visibility = AgentVisibility.PUBLIC)
        val privado = agent(owner = "999", visibility = AgentVisibility.PRIVATE)
        autoRepository.link("100023", publico.id!!, CallDirection.BOTH, NOW)
        autoRepository.link("100023", privado.id!!, CallDirection.BOTH, NOW)

        assertEquals(listOf(publico.id), autoRepository.activeAgentIdsFor("100023", "OUTBOUND"))
    }

    @Test
    fun `unique impede run duplicado para mesma transcricao, agente e versao`() {
        runRepository.save(run())

        assertThrows<DuplicateKeyException> { runRepository.save(run()) }
        runRepository.save(run(agentVersion = 2))
    }

    @Test
    fun `activeAgentIdsFor ignora agente inativo`() {
        val ativo = agent(active = true)
        val inativo = agent(active = false)
        autoRepository.link("100023", ativo.id!!, CallDirection.BOTH, NOW)
        autoRepository.link("100023", inativo.id!!, CallDirection.BOTH, NOW)
        autoRepository.link("100023", ativo.id!!, CallDirection.BOTH, NOW)

        assertEquals(listOf(ativo.id), autoRepository.activeAgentIdsFor("100023", "OUTBOUND"))
        assertTrue(autoRepository.exists("100023", ativo.id!!))
        autoRepository.unlink("100023", ativo.id!!)
        assertTrue(!autoRepository.exists("100023", ativo.id!!))
    }

    @Test
    fun `findVisibleTo considera plataforma, dona e publicos ativos`() {
        val plataforma = agent()
        val propria = agent(owner = "100023")
        val publica = agent(owner = "999", visibility = AgentVisibility.PUBLIC)
        agent(owner = "999")
        agent(owner = "100023", active = false)

        val ids = agentRepository.findVisibleTo("100023").map { it.id }.toSet()
        assertEquals(setOf(plataforma.id, propria.id, publica.id), ids)
        assertEquals(null, agentRepository.findByIdVisibleTo(propria.id!!, "555"))
        assertEquals(publica.id, agentRepository.findByIdVisibleTo(publica.id!!, "555")?.id)
    }
}
