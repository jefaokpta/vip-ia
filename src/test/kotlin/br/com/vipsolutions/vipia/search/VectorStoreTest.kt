package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.agent.proactive.PROACTIVE_ZONE
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class VectorStoreTest {

    private val now = Instant.parse("2026-12-22T15:00:00Z")
    private val today = LocalDate.ofInstant(now, PROACTIVE_ZONE)
    private val yesterday = today.minusDays(1)
    private val repository = mockk<CallChunkRepository>()
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    /** Trechos por (empresa, dia): id, cdr e vetor. */
    private val rows = mutableMapOf<Pair<String, LocalDate>, List<Triple<Long, String, FloatArray>>>()

    init {
        every { repository.forEachVector(any(), any(), any(), any(), any(), any()) } answers {
            val company = firstArg<String>()
            val day = LocalDate.ofInstant(arg<Instant>(3), PROACTIVE_ZONE)
            val consumer = lastArg<(Long, String, Instant, ByteArray, Float) -> Unit>()
            rows[company to day].orEmpty().forEach { (id, cdr, v) ->
                val encoded = VectorCodec.encode(v)
                consumer(id, cdr, day.atStartOfDay(PROACTIVE_ZONE).toInstant().plusSeconds(3600), encoded.bytes, encoded.scale)
            }
        }
    }

    private fun store(maxBytes: Long = 1_000_000) = VectorStore(repository, SearchProperties(cacheMaxBytes = maxBytes), clock)

    private val query = VectorCodec.normalize(floatArrayOf(1f, 0f, 0f, 0f))
    private val far = now.plusSeconds(60)

    @Test
    fun `devolve os K melhores acima da nota minima, do mais para o menos parecido`() {
        rows["A" to yesterday] = listOf(
            Triple(1L, "c1", floatArrayOf(1f, 0f, 0f, 0f)),
            Triple(2L, "c2", floatArrayOf(0.5f, 0.87f, 0f, 0f)),
            Triple(3L, "c3", floatArrayOf(0f, 1f, 0f, 0f)),
            Triple(4L, "c4", floatArrayOf(0.8f, 0.6f, 0f, 0f)),
        )
        val result = store().topK("A", "m", 4, listOf(yesterday), query, 2, 0.35, far)
        assertEquals(listOf(1L, 4L), result.hits.map { it.id })
        assertTrue(result.hits[0].score > 0.98)
        assertFalse(result.truncated)
        assertEquals(3, store().topK("A", "m", 4, listOf(yesterday), query, 10, 0.35, far).hits.size)
    }

    @Test
    fun `nao mistura empresas no cache`() {
        rows["A" to yesterday] = listOf(Triple(1L, "a", floatArrayOf(1f, 0f, 0f, 0f)))
        rows["B" to yesterday] = listOf(Triple(2L, "b", floatArrayOf(1f, 0f, 0f, 0f)))
        val store = store()
        assertEquals(listOf(1L), store.topK("A", "m", 4, listOf(yesterday), query, 10, 0.35, far).hits.map { it.id })
        assertEquals(listOf(2L), store.topK("B", "m", 4, listOf(yesterday), query, 10, 0.35, far).hits.map { it.id })
        assertTrue(store.isCached("A", "m", 4, yesterday))
        assertFalse(store.isCached("A", "outro", 4, yesterday))
    }

    @Test
    fun `dia anterior fica em cache, hoje e lido a cada busca`() {
        rows["A" to yesterday] = listOf(Triple(1L, "a", floatArrayOf(1f, 0f, 0f, 0f)))
        rows["A" to today] = listOf(Triple(2L, "b", floatArrayOf(1f, 0f, 0f, 0f)))
        val store = store()
        repeat(2) { store.topK("A", "m", 4, listOf(yesterday, today), query, 10, 0.35, far) }
        assertTrue(store.isCached("A", "m", 4, yesterday))
        assertFalse(store.isCached("A", "m", 4, today))
        verify(exactly = 1) { repository.forEachVector("A", "m", 4, yesterday.atStartOfDay(PROACTIVE_ZONE).toInstant(), any(), any()) }
        verify(exactly = 2) { repository.forEachVector("A", "m", 4, today.atStartOfDay(PROACTIVE_ZONE).toInstant(), any(), any()) }
    }

    @Test
    fun `descarta o dia menos usado quando passa do teto`() {
        val d1 = yesterday.minusDays(1)
        rows["A" to d1] = listOf(Triple(1L, "a", floatArrayOf(1f, 0f, 0f, 0f)))
        rows["A" to yesterday] = listOf(Triple(2L, "b", floatArrayOf(1f, 0f, 0f, 0f)))
        val store = store(maxBytes = 100)
        store.topK("A", "m", 4, listOf(d1), query, 10, 0.35, far)
        store.topK("A", "m", 4, listOf(yesterday), query, 10, 0.35, far)
        assertFalse(store.isCached("A", "m", 4, d1))
        assertTrue(store.isCached("A", "m", 4, yesterday))
    }

    @Test
    fun `prazo vencido devolve o parcial com truncated`() {
        rows["A" to yesterday] = listOf(Triple(1L, "a", floatArrayOf(1f, 0f, 0f, 0f)))
        val result = store().topK("A", "m", 4, listOf(yesterday), query, 10, 0.35, now.minusSeconds(1))
        assertTrue(result.truncated)
        assertTrue(result.hits.isEmpty())
    }
}
