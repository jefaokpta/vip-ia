package br.com.vipsolutions.vipia.agent.speaker

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SpeakerNamesParserTest {

    @Test
    fun `le o JSON e ignora null, vazio e locutor inexistente`() {
        val names = SpeakerNamesParser.parse("""{"0": " Alice ", "1": null, "2": "", "7": "Fantasma"}""", setOf(0, 1, 2))
        assertEquals(mapOf(0 to "Alice"), names)
    }

    @Test
    fun `extrai o primeiro objeto JSON de texto com cercas de codigo`() {
        val names = SpeakerNamesParser.parse("Claro!\n```json\n{\"0\": \"Alice\", \"1\": \"João\"}\n```", setOf(0, 1))
        assertEquals(mapOf(0 to "Alice", 1 to "João"), names)
    }

    @Test
    fun `nome acima de 60 caracteres e chave nao numerica sao ignorados`() {
        val names = SpeakerNamesParser.parse("""{"0": "${"a".repeat(61)}", "x": "Bob", "1": "Bia"}""", setOf(0, 1))
        assertEquals(mapOf(1 to "Bia"), names)
    }

    @Test
    fun `resposta sem JSON valido devolve null`() {
        assertNull(SpeakerNamesParser.parse("Não consegui identificar.", setOf(0)))
        assertNull(SpeakerNamesParser.parse("{quebrado", setOf(0)))
        assertNull(SpeakerNamesParser.parse("[\"Alice\"]", setOf(0)))
    }

    @Test
    fun `le so o primeiro objeto mesmo com texto ou outro objeto depois`() {
        assertEquals(mapOf(0 to "Ana"), SpeakerNamesParser.parse("""{"0": "Ana"} e depois {"1": null}""", setOf(0, 1)))
        assertEquals(mapOf(0 to "Ana {x}"), SpeakerNamesParser.parse("""{"0": "Ana {x}"} obs: chaves } soltas""", setOf(0)))
    }
}
