package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.transcription.turn.Turn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChunkSplitterTest {

    private val splitter = ChunkSplitter(targetChars = 40, maxChars = 60)

    private fun turn(speaker: Int, start: Double, text: String) = Turn(speaker, start, start + 1, text)

    @Test
    fun `sem falas nao gera trechos`() {
        assertTrue(splitter.split(emptyList(), emptyMap()).isEmpty())
    }

    @Test
    fun `conversa curta vira um trecho so com nome ou rotulo do locutor`() {
        val chunks = splitter.split(listOf(turn(0, 0.5, "Oi"), turn(1, 2.0, "Bom dia")), mapOf(0 to "Alice"))
        assertEquals(1, chunks.size)
        assertEquals(0, chunks[0].index)
        assertEquals(0.5, chunks[0].startSecond)
        assertEquals("Alice: Oi\nPessoa B: Bom dia", chunks[0].text)
    }

    @Test
    fun `junta falas ate o alvo e repete a ultima fala curta no trecho seguinte`() {
        val turns = listOf(
            turn(0, 0.0, "quero cancelar o plano"),   // "Pessoa A: ..." = 32
            turn(1, 5.0, "ajudo"),                    // 15, curta: repete no trecho seguinte
            turn(0, 9.0, "nao quero mais"),           // 24, longa: não repete
            turn(1, 12.0, "entendo"),
        )
        val chunks = splitter.split(turns, emptyMap())
        assertEquals(
            listOf(
                "Pessoa A: quero cancelar o plano\nPessoa B: ajudo",
                "Pessoa B: ajudo\nPessoa A: nao quero mais",
                "Pessoa B: entendo",
            ),
            chunks.map { it.text },
        )
        assertEquals(5.0, chunks[1].startSecond)
        assertEquals(listOf(0, 1, 2), chunks.map { it.index })
    }

    @Test
    fun `nao cria trecho final so com a fala repetida`() {
        val turns = listOf(turn(0, 0.0, "quero cancelar o plano"), turn(1, 5.0, "ajudo"))
        assertEquals(1, splitter.split(turns, emptyMap()).size)
    }

    @Test
    fun `fala maior que o maximo vira trechos sozinha, cortada no maximo`() {
        val long = "a".repeat(150)
        val chunks = splitter.split(listOf(turn(0, 0.0, "oi"), turn(1, 3.0, long), turn(0, 9.0, "tchau")), emptyMap())
        assertTrue(chunks.all { it.text.length <= 60 }, chunks.toString())
        assertEquals("Pessoa A: oi", chunks.first().text)
        assertEquals("Pessoa A: tchau", chunks.last().text)
        assertEquals(long.length, chunks.drop(1).dropLast(1).sumOf { it.text.removePrefix("Pessoa B: ").length })
    }
}
