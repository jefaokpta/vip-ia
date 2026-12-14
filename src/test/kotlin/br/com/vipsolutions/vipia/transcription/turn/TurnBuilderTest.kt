package br.com.vipsolutions.vipia.transcription.turn

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TurnBuilderTest {

    private fun w(sp: Int?, s: Double, e: Double, t: String) = Word(sp, s, e, t, WordType.WORD)
    private fun sp(t: String = " ") = Word(null, null, null, t, WordType.SPACING)

    @Test
    fun `troca de falante abre turno`() {
        val turns = TurnBuilder.build(
            listOf(w(0, 0.5, 0.9, "Olá,"), sp(), w(0, 1.0, 1.2, "bom"), sp(), w(1, 1.4, 1.8, "Oi."))
        )
        assertEquals(listOf(Turn(0, 0.5, 1.2, "Olá, bom"), Turn(1, 1.4, 1.8, "Oi.")), turns)
    }

    @Test
    fun `pausa maior que 1,5 s abre turno`() {
        val turns = TurnBuilder.build(listOf(w(0, 0.0, 1.0, "a"), w(0, 2.6, 3.0, "b")))
        assertEquals(2, turns.size)
    }

    @Test
    fun `pausa de exatamente 1,5 s nao abre turno`() {
        val turns = TurnBuilder.build(listOf(w(0, 0.0, 1.0, "a"), sp(), w(0, 2.5, 3.0, "b")))
        assertEquals(1, turns.size)
        assertEquals("a b", turns[0].content)
    }

    @Test
    fun `audio_event e ignorado`() {
        val turns = TurnBuilder.build(
            listOf(
                w(0, 0.0, 0.5, "a"), sp(),
                Word(1, 1.0, 1.5, "(risos)", WordType.AUDIO_EVENT), sp(),
                w(0, 1.6, 2.0, "b"),
            )
        )
        assertEquals(1, turns.size)
        assertEquals("a b", turns[0].content)
    }

    @Test
    fun `spacing nas pontas nao entra`() {
        val turns = TurnBuilder.build(listOf(sp(), w(0, 0.0, 0.5, "oi"), sp()))
        assertEquals("oi", turns.single().content)
    }

    @Test
    fun `pontuacao grudada e preservada`() {
        val turns = TurnBuilder.build(listOf(w(0, 0.0, 0.5, "bom"), sp(), w(0, 0.6, 1.0, "dia.")))
        assertEquals("bom dia.", turns.single().content)
    }

    @Test
    fun `tres falantes`() {
        val turns = TurnBuilder.build(listOf(w(0, 0.0, 0.5, "a"), w(1, 0.6, 1.0, "b"), w(2, 1.1, 1.5, "c")))
        assertEquals(listOf(0, 1, 2), turns.map { it.speaker })
    }

    @Test
    fun `falante nulo vira 0`() {
        val turns = TurnBuilder.build(listOf(w(null, 0.0, 0.5, "x")))
        assertEquals(Turn(0, 0.0, 0.5, "x"), turns.single())
    }

    @Test
    fun `palavra sem tempo e ignorada`() {
        val turns = TurnBuilder.build(listOf(Word(0, null, 0.5, "x", WordType.WORD)))
        assertEquals(emptyList<Turn>(), turns)
    }

    @Test
    fun `lista vazia`() {
        assertEquals(emptyList<Turn>(), TurnBuilder.build(emptyList()))
    }
}
