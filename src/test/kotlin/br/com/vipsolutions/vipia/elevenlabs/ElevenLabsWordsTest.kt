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

    /**
     * Caso real (URA, anonimizado): mesmo com num_speakers=2 a ElevenLabs devolveu três falantes.
     * O falante 2 precisa ser preservado, e a pausa de 5,6 s no meio do falante 1 abre turno novo.
     */
    @Test
    fun `ura real com tres falantes apesar de num_speakers 2`() {
        val turns = TurnBuilder.build(words.parse(Fixtures.elevenLabsJson("response-ivr-three-speakers.json")))

        assertEquals(listOf(0, 1, 1, 2, 1), turns.map { it.speaker })
        assertEquals(
            listOf(0.04 to 23.4, 24.12 to 32.88, 38.5 to 47.36, 51.9 to 52.94, 53.22 to 58.8),
            turns.map { it.startSeconds to it.endSeconds },
        )
        assertEquals("Não reconhece áudio?", turns[3].content)
    }

    /**
     * Caso real (conversa entre duas pessoas, anonimizado). A diarização acertou todas as trocas.
     * Pausas de 1,46 s ficam no mesmo turno; a de 1,66 s antes de "Até logo." abre turno novo do mesmo falante.
     */
    @Test
    fun `conversa real entre duas pessoas alterna os falantes`() {
        val turns = TurnBuilder.build(words.parse(Fixtures.elevenLabsJson("response-two-people.json")))

        assertEquals(listOf(0, 1, 0, 1, 0, 0), turns.map { it.speaker })
        assertEquals(
            listOf(
                "Oi, fala aí, quem fala?",
                "É o Fulano. Quem fala aí do outro lado?",
                "É o Fulano dois. Tá chovendo por aí?",
                "Não. Tááá bem sol aqui. Tá bem calor.",
                "Ok, bom saber.",
                "Até logo.",
            ),
            turns.map { it.content },
        )
        assertEquals(37.18 to 43.5, turns[3].startSeconds to turns[3].endSeconds)
    }

    /** Caso real (mensagem gravada, anonimizado): um único falante vira um único turno. */
    @Test
    fun `gravacao real com um falante vira um turno so`() {
        val response = words.readResponse(Fixtures.elevenLabsJson("response-one-speaker.json"))
        val turns = TurnBuilder.build(words.parse(Fixtures.elevenLabsJson("response-one-speaker.json")))

        assertEquals(13.22, response.audioDurationSecs)
        assertEquals(1, turns.size)
        assertEquals(0, turns[0].speaker)
        assertEquals(0.0 to 12.52, turns[0].startSeconds to turns[0].endSeconds)
        assertEquals(
            "Bem-vindo ao Operadora Saúde. Atenção ao golpe de boleto falso. Antes de efetuar o pagamento " +
                "da sua mensalidade, verifique sempre se o beneficiário é o Operadora. Fique atento.",
            turns[0].content,
        )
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
