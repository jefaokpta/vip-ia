package br.com.vipsolutions.vipia.elevenlabs

import br.com.vipsolutions.vipia.support.Fixtures
import br.com.vipsolutions.vipia.transcription.turn.TurnBuilder
import br.com.vipsolutions.vipia.transcription.turn.Word
import br.com.vipsolutions.vipia.transcription.turn.WordType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import tools.jackson.databind.json.JsonMapper

class ElevenLabsWordsTest {

    private val words = ElevenLabsWords(JsonMapper.builder().build())

    @Test
    fun `parse two-speakers devolve 13 palavras neutras`() {
        val result = words.parse(Fixtures.elevenLabsJson("response-two-speakers.json"))

        assertEquals(13, result.size)
        assertEquals(Word(0, 0.5, 0.9, "Olá,", WordType.WORD), result[0])
        assertEquals(WordType.AUDIO_EVENT, result[9].type)
    }

    @Test
    fun `turnos de two-speakers batem com o esperado`() {
        val turns = TurnBuilder.build(words.parse(Fixtures.elevenLabsJson("response-two-speakers.json")))

        assertEquals(Fixtures.TWO_SPEAKERS_TURNS, turns)
    }

    @Test
    fun `readResponse sem duracao nem id devolve nulos`() {
        val response = words.readResponse(Fixtures.elevenLabsJson("response-no-duration.json"))

        assertNull(response.audioDurationSecs)
        assertNull(response.transcriptionId)
    }

    @Test
    fun `parse three-speakers devolve os falantes 0 1 2`() {
        val result = words.parse(Fixtures.elevenLabsJson("response-three-speakers.json"))

        assertEquals(listOf(0, 1, 2), result.map { it.speaker })
    }

    @Test
    fun `speaker_id ausente vira falante nulo`() {
        val json = """{"language_code":"por","text":"Oi","words":[{"text":"Oi","type":"word","start":0.0,"end":0.2}]}"""

        assertNull(words.parse(json).single().speaker)
    }

    @Test
    fun `json invalido lanca IllegalStateException`() {
        assertThrows<IllegalStateException> { words.parse("{x") }
    }
}
