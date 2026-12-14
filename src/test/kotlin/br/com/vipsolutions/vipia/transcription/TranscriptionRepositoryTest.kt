package br.com.vipsolutions.vipia.transcription

import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DuplicateKeyException

class TranscriptionRepositoryTest : IntegrationTest() {

    @Autowired
    lateinit var repository: TranscriptionRepository

    @Test
    fun `salva e le uma tarefa com todos os campos`() {
        val saved = repository.save(Fixtures.task())

        val loaded = repository.findByIdAndCompanyId(saved.id!!, "100023")!!
        assertEquals(TranscriptionStatus.PENDING, loaded.status)
        assertEquals(Fixtures.task().callStartTime, loaded.callStartTime)
        assertEquals("100023-1772633126.1880-MIXED", loaded.recordName)
    }

    @Test
    fun `findByIdAndCompanyId nao retorna tarefa de outra empresa`() {
        val saved = repository.save(Fixtures.task(companyId = "100023"))

        assertNull(repository.findByIdAndCompanyId(saved.id!!, "999999"))
    }

    @Test
    fun `chave unica impede a mesma gravacao duas vezes`() {
        repository.save(Fixtures.task())

        assertThrows<DuplicateKeyException> { repository.save(Fixtures.task()) }
    }

    @Test
    fun `findDue traz so PENDING e RETRY vencidas, em ordem e com limite`() {
        repository.save(Fixtures.task(recordName = "a", nextAttemptAt = NOW.minusSeconds(30)))
        repository.save(Fixtures.task(recordName = "b", status = TranscriptionStatus.RETRY, nextAttemptAt = NOW.minusSeconds(60)))
        repository.save(Fixtures.task(recordName = "c", nextAttemptAt = NOW.plusSeconds(60)))
        repository.save(Fixtures.task(recordName = "d", status = TranscriptionStatus.DONE))
        repository.save(Fixtures.task(recordName = "e", status = TranscriptionStatus.PROCESSING))

        val due = repository.findDue(NOW, 10)
        assertEquals(listOf("b", "a"), due.map { it.recordName })
        assertEquals(1, repository.findDue(NOW, 1).size)
    }

    @Test
    fun `claim so funciona uma vez`() {
        val id = repository.save(Fixtures.task()).id!!

        assertEquals(1, repository.claim(id, NOW))
        assertEquals(0, repository.claim(id, NOW))
        assertEquals(TranscriptionStatus.PROCESSING, repository.findById(id).get().status)
    }

    @Test
    fun `markRetry, markFailed e markDone atualizam estado`() {
        val id = repository.save(Fixtures.task()).id!!

        repository.markRetry(id, 1, NOW.plusSeconds(60), "sem audio", NOW)
        repository.findById(id).get().let {
            assertEquals(TranscriptionStatus.RETRY, it.status)
            assertEquals(1, it.attempts)
            assertEquals(NOW.plusSeconds(60), it.nextAttemptAt)
            assertEquals("sem audio", it.lastError)
        }

        repository.markFailed(id, 2, "erro fatal", NOW)
        assertEquals(TranscriptionStatus.FAILED, repository.findById(id).get().status)

        repository.markDone(id, 42.5, "por", "scribe_v3", "tr-1", "{\"words\":[]}", "Olá", NOW)
        repository.findById(id).get().let {
            assertEquals(TranscriptionStatus.DONE, it.status)
            assertEquals(42.5, it.audioSeconds)
            assertEquals("Olá", it.transcript)
            assertEquals("tr-1", it.providerTranscriptionId)
            assertNull(it.lastError)
        }
    }

    @Test
    fun `markDone aceita providerTranscriptionId nulo e findRawResponse devolve o json`() {
        val id = repository.save(Fixtures.task()).id!!
        val json = Fixtures.elevenLabsJson("response-no-duration.json")

        assertNull(repository.findRawResponse(id))
        repository.markDone(id, 5.3, "por", "scribe_v3", null, json, "Olá", NOW)

        assertNull(repository.findById(id).get().providerTranscriptionId)
        assertEquals(json, repository.findRawResponse(id))
    }

    @Test
    fun `findDue nao quebra com raw_response gravado`() {
        val id = repository.save(Fixtures.task()).id!!
        repository.markDone(id, 42.5, "por", "scribe_v3", "tr-1", Fixtures.elevenLabsJson("response-two-speakers.json"), "Olá", NOW)
        repository.markRetry(id, 1, NOW.minusSeconds(1), "reprocessar", NOW)

        assertEquals(listOf(id), repository.findDue(NOW, 10).map { it.id })
    }

    @Test
    fun `resetStuck devolve PROCESSING para RETRY`() {
        val id = repository.save(Fixtures.task(status = TranscriptionStatus.PROCESSING)).id!!

        assertEquals(1, repository.resetStuck(NOW))
        repository.findById(id).get().let {
            assertEquals(TranscriptionStatus.RETRY, it.status)
            assertEquals(NOW, it.nextAttemptAt)
        }
    }

    @Test
    fun `resetFailedForRetry so reabre FAILED da propria empresa`() {
        val failed = repository.save(Fixtures.task(status = TranscriptionStatus.FAILED, attempts = 6)).id!!
        val done = repository.save(Fixtures.task(recordName = "x", status = TranscriptionStatus.DONE)).id!!

        assertEquals(0, repository.resetFailedForRetry(failed, "999999", NOW))
        assertEquals(0, repository.resetFailedForRetry(done, "100023", NOW))
        assertEquals(1, repository.resetFailedForRetry(failed, "100023", NOW))
        repository.findById(failed).get().let {
            assertEquals(TranscriptionStatus.PENDING, it.status)
            assertEquals(0, it.attempts)
        }
    }
}
