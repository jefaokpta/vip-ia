package br.com.vipsolutions.vipia.search

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Vetor normalizado gravado em int8: um byte por dimensão e um fator de escala (valor = byte × escala). */
class EncodedVector(val bytes: ByteArray, val scale: Float)

/**
 * Embeddings guardados em int8 (4 vezes menor que float32). A semelhança é o cosseno: com os dois vetores normalizados,
 * é o produto escalar.
 */
object VectorCodec {

    fun normalize(vector: FloatArray): FloatArray {
        val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
        return if (norm == 0f) vector.copyOf() else FloatArray(vector.size) { vector[it] / norm }
    }

    fun encode(vector: FloatArray): EncodedVector {
        val normalized = normalize(vector)
        val maxAbs = normalized.maxOfOrNull { abs(it) } ?: 0f
        if (maxAbs == 0f) return EncodedVector(ByteArray(vector.size), 0f)
        val scale = maxAbs / 127f
        return EncodedVector(ByteArray(normalized.size) { (normalized[it] / scale).roundToInt().coerceIn(-127, 127).toByte() }, scale)
    }

    /** Cosseno entre o vetor gravado e uma consulta já normalizada. */
    fun similarity(bytes: ByteArray, scale: Float, normalizedQuery: FloatArray): Double {
        var sum = 0.0
        for (i in bytes.indices) sum += bytes[i] * normalizedQuery[i]
        return sum * scale
    }
}
