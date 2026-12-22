package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.agent.proactive.PROACTIVE_ZONE
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.PriorityQueue

/** Um trecho que passou da nota mínima. */
data class ChunkHit(val id: Long, val cdrUniqueId: String, val callStartTime: Instant, val score: Double)

/** Melhores trechos, do mais para o menos parecido; `truncated` quando o tempo máximo acabou antes do último dia. */
data class TopKResult(val hits: List<ChunkHit>, val truncated: Boolean)

/** Vetores de um dia de uma empresa, contíguos em memória: o trecho `i` ocupa `vectors[i*dims, (i+1)*dims)`. */
class DayBlock(
    val ids: LongArray,
    val cdrUniqueIds: Array<String>,
    val startMillis: LongArray,
    val vectors: ByteArray,
    val scales: FloatArray,
    val dims: Int,
) {
    val size: Int get() = ids.size

    /** Estimativa de memória: vetores, arrays e ~64 bytes por string de cdr. */
    val bytes: Long get() = vectors.size + size * (8L + 8L + 4L + 64L)

    /** Põe no coletor os trechos com nota ≥ mínima; `query` já normalizada. */
    fun scan(query: FloatArray, collector: TopKCollector) {
        var offset = 0
        for (i in 0 until size) {
            var sum = 0f
            for (d in 0 until dims) sum += vectors[offset + d] * query[d]
            offset += dims
            collector.offer(i, this, (sum * scales[i]).toDouble())
        }
    }
}

/** Mantém os K melhores trechos num heap mínimo; descarta abaixo da nota mínima sem alocar. */
class TopKCollector(private val k: Int, private val minScore: Double) {
    private val heap = PriorityQueue<ChunkHit>(compareBy { it.score })

    fun offer(index: Int, block: DayBlock, score: Double) {
        if (score < minScore) return
        if (heap.size >= k && score <= heap.peek().score) return
        heap.add(ChunkHit(block.ids[index], block.cdrUniqueIds[index], Instant.ofEpochMilli(block.startMillis[index]), score))
        if (heap.size > k) heap.poll()
    }

    fun result(): List<ChunkHit> = heap.sortedByDescending { it.score }
}

/**
 * A única peça que sabe onde os vetores estão. Varre dia a dia (dias de Brasília), com cache em memória por
 * (empresa, modelo, dimensões, dia). O dia de hoje nunca é cacheado, porque recebe trechos novos o tempo todo.
 * Cada dia sai do cache por idade ([SearchProperties.cacheIdleTtl]) ou quando o total passa do teto
 * ([SearchProperties.cacheMaxBytes]), o menos usado primeiro.
 */
@Component
class VectorStore(
    private val repository: CallChunkRepository,
    private val properties: SearchProperties,
    private val clock: Clock,
) {
    private data class Key(val companyId: String, val model: String, val dims: Int, val day: LocalDate)
    private class Entry(val block: DayBlock, var lastUsed: Instant)

    private val cache = LinkedHashMap<Key, Entry>(64, 0.75f, true)
    private var cachedBytes = 0L

    fun topK(
        companyId: String,
        model: String,
        dims: Int,
        days: List<LocalDate>,
        query: FloatArray,
        k: Int,
        minScore: Double,
        deadline: Instant,
    ): TopKResult {
        val collector = TopKCollector(k, minScore)
        for (day in days) {
            if (clock.instant() > deadline) return TopKResult(collector.result(), truncated = true)
            dayBlock(companyId, model, dims, day).scan(query, collector)
        }
        return TopKResult(collector.result(), truncated = false)
    }

    /** Bytes em cache, para testes e diagnóstico. */
    @Synchronized
    fun cachedBytes(): Long = cachedBytes

    @Synchronized
    fun isCached(companyId: String, model: String, dims: Int, day: LocalDate): Boolean =
        cache.containsKey(Key(companyId, model, dims, day))

    private fun dayBlock(companyId: String, model: String, dims: Int, day: LocalDate): DayBlock {
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, PROACTIVE_ZONE)
        val key = Key(companyId, model, dims, day)
        if (day < today) cached(key, now)?.let { return it }
        val block = load(key)
        if (day < today) store(key, block, now)
        return block
    }

    @Synchronized
    private fun cached(key: Key, now: Instant): DayBlock? {
        evictIdle(now)
        return cache[key]?.also { it.lastUsed = now }?.block
    }

    @Synchronized
    private fun store(key: Key, block: DayBlock, now: Instant) {
        cache.put(key, Entry(block, now))?.let { cachedBytes -= it.block.bytes }
        cachedBytes += block.bytes
        val iterator = cache.entries.iterator()
        while (cachedBytes > properties.cacheMaxBytes && iterator.hasNext()) {
            val oldest = iterator.next()
            if (oldest.key == key) continue
            cachedBytes -= oldest.value.block.bytes
            iterator.remove()
        }
    }

    private fun evictIdle(now: Instant) {
        val limit = now.minus(properties.cacheIdleTtl)
        val iterator = cache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            if (entry.lastUsed < limit) {
                cachedBytes -= entry.block.bytes
                iterator.remove()
            }
        }
    }

    private fun load(key: Key): DayBlock {
        val from = key.day.atStartOfDay(PROACTIVE_ZONE).toInstant()
        val to = key.day.plusDays(1).atStartOfDay(PROACTIVE_ZONE).toInstant()
        val ids = ArrayList<Long>()
        val cdrs = ArrayList<String>()
        val starts = ArrayList<Long>()
        val scales = ArrayList<Float>()
        val vectors = ByteArrayOutputStream()
        repository.forEachVector(key.companyId, key.model, key.dims, from, to) { id, cdr, start, vector, scale ->
            if (vector.size != key.dims) return@forEachVector
            ids += id
            cdrs += cdr
            starts += start.toEpochMilli()
            scales += scale
            vectors.write(vector)
        }
        return DayBlock(
            ids.toLongArray(), cdrs.toTypedArray(), starts.toLongArray(), vectors.toByteArray(), scales.toFloatArray(),
            key.dims,
        )
    }
}
