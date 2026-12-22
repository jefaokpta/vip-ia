package br.com.vipsolutions.vipia.search

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import kotlin.random.Random

/**
 * Medição da varredura em memória no pior caso previsto: empresa grande, 2 meses (~420 mil trechos, 768 dimensões,
 * ~320 MB). Não roda na suíte normal: `SEARCH_BENCHMARK=1 ./tests.sh --tests '*VectorScanBenchmarkTest*'`.
 */
@EnabledIfEnvironmentVariable(named = "SEARCH_BENCHMARK", matches = "1")
class VectorScanBenchmarkTest {

    @Test
    fun `varredura de 420 mil trechos`() {
        val dims = 768
        val days = 61
        val perDay = 6_900
        val random = Random(42)
        val blocks = List(days) { d ->
            val vectors = ByteArray(perDay * dims)
            for (i in 0 until perDay) {
                val encoded = VectorCodec.encode(FloatArray(dims) { random.nextFloat() * 2 - 1 })
                encoded.bytes.copyInto(vectors, i * dims)
            }
            DayBlock(
                LongArray(perDay) { d * perDay + it.toLong() }, Array(perDay) { "cdr-$d-${it / 7}" },
                LongArray(perDay) { 0L }, vectors, FloatArray(perDay) { 1f / 127f / 27f }, dims,
            )
        }
        val query = VectorCodec.normalize(FloatArray(dims) { random.nextFloat() * 2 - 1 })
        repeat(3) { run ->
            val collector = TopKCollector(2000, -1.0)
            val started = System.nanoTime()
            blocks.forEach { it.scan(query, collector) }
            val ms = (System.nanoTime() - started) / 1_000_000
            println("BENCHMARK rodada ${run + 1}: ${blocks.sumOf { it.size }} trechos em $ms ms, top=${collector.result().size}")
        }
    }
}
