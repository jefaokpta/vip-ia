package br.com.vipsolutions.vipia.search

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class VectorCodecTest {

    private fun random(dims: Int, seed: Int) = Random(seed).let { r -> FloatArray(dims) { r.nextFloat() * 2 - 1 } }

    @Test
    fun `codifica em um byte por dimensao`() {
        val encoded = VectorCodec.encode(random(768, 1))
        assertEquals(768, encoded.bytes.size)
        assertTrue(encoded.scale > 0)
    }

    @Test
    fun `vetor comparado com ele mesmo da quase 1, mesmo sem estar normalizado`() {
        val v = random(768, 2).map { it * 7 }.toFloatArray()
        val e = VectorCodec.encode(v)
        assertEquals(1.0, VectorCodec.similarity(e.bytes, e.scale, VectorCodec.normalize(v)), 0.01)
    }

    @Test
    fun `semelhanca quantizada fica perto da semelhanca exata`() {
        val a = random(768, 3)
        val b = random(768, 4).mapIndexed { i, x -> x + a[i] }.toFloatArray()
        val na = VectorCodec.normalize(a)
        val nb = VectorCodec.normalize(b)
        val exact = na.indices.sumOf { (na[it] * nb[it]).toDouble() }
        val e = VectorCodec.encode(a)
        assertTrue(abs(exact - VectorCodec.similarity(e.bytes, e.scale, nb)) < 0.01)
    }

    @Test
    fun `vetor zerado nao quebra e tem semelhanca zero`() {
        val e = VectorCodec.encode(FloatArray(4))
        assertEquals(0.0, VectorCodec.similarity(e.bytes, e.scale, floatArrayOf(1f, 0f, 0f, 0f)))
    }
}
