package br.com.vipsolutions.vipia.transcription.turn

import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.Fixtures.elevenLabsJson
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

class TurnServiceTest : IntegrationTest() {

    @Autowired lateinit var repository: TranscriptionRepository
    @Autowired lateinit var turnService: TurnService

    private fun doneWith(rawResponse: String): Long {
        val id = repository.save(Fixtures.task()).id!!
        repository.markDone(id, 42.5, "por", "scribe_v3", "tr-1", rawResponse, "texto", NOW)
        return id
    }

    @Test
    fun `monta os turnos a partir do json gravado`() {
        assertEquals(Fixtures.TWO_SPEAKERS_TURNS, turnService.turnsOf(doneWith(elevenLabsJson("response-two-speakers.json"))))
    }

    @Test
    fun `silencio nao gera turnos`() {
        assertEquals(emptyList<Turn>(), turnService.turnsOf(doneWith(elevenLabsJson("response-silence.json"))))
    }

    @Test
    fun `sem raw_response devolve lista vazia`() {
        val id = repository.save(Fixtures.task()).id!!

        assertEquals(emptyList<Turn>(), turnService.turnsOf(id))
    }

    @Test
    fun `raw_response invalido lanca IllegalStateException`() {
        val id = repository.save(Fixtures.task()).id!!
        jdbcTemplate.update("UPDATE transcription SET raw_response = ? WHERE id = ?", "{x", id)

        assertThrows<IllegalStateException> { turnService.turnsOf(id) }
    }
}
