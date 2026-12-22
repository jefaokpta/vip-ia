package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.agent.proactive.PROACTIVE_ZONE
import br.com.vipsolutions.vipia.usage.UsageService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

enum class SimilarityBand { HIGH, MEDIUM, LOW }

data class SearchHit(
    val cdrUniqueId: String,
    val callStartTime: Instant,
    val band: SimilarityBand,
    val score: Double,
    val excerpt: String,
    val startSecond: Double,
    /** Outros trechos da mesma chamada que também passaram da nota mínima. */
    val moreMatches: Int,
)

/** Chamadas com embedding do modelo atual (`indexed`) entre as transcrições concluídas do período (`total`). */
data class SearchCoverage(val indexed: Int, val total: Int)

/** Chamada mais parecida fora do período, para oferecer aumentar o período. */
data class ClosestOutside(val cdrUniqueId: String, val date: LocalDate, val band: SimilarityBand)

data class SearchOutcome(
    val results: List<SearchHit>,
    val coverage: SearchCoverage,
    val closestOutside: ClosestOutside?,
    val truncated: Boolean,
)

/**
 * Busca semântica nas conversas de uma empresa. O texto buscado não é gravado nem logado; só o consumo vai para
 * `usage_record` (tipo EMBEDDING, `reference_id` = 0).
 */
@Service
class SearchService(
    private val configRepository: EmbeddingConfigRepository,
    private val embeddingClient: EmbeddingClient,
    private val vectorStore: VectorStore,
    private val chunkRepository: CallChunkRepository,
    private val usageService: UsageService,
    private val properties: SearchProperties,
    private val clock: Clock,
) {
    private data class QueryKey(val model: String, val dims: Int, val text: String)
    private class CachedQuery(val vector: FloatArray, val expiresAt: Instant)

    private val permits = Semaphore(properties.maxConcurrentSearches)
    private val queryCache = ConcurrentHashMap<QueryKey, CachedQuery>()

    fun isEnabled(): Boolean = configRepository.current().model != null

    fun search(companyId: String, rawQuery: String, from: LocalDate, to: LocalDate, limit: Int?): SearchOutcome {
        val query = rawQuery.trim()
        if (query.isEmpty() || query.length > MAX_QUERY_CHARS) fail(HttpStatus.BAD_REQUEST, "Busca deve ter de 1 a $MAX_QUERY_CHARS caracteres")
        if (to < from || ChronoUnit.DAYS.between(from, to) > MAX_DAYS) fail(HttpStatus.BAD_REQUEST, "Periodo invalido (maximo de $MAX_DAYS dias)")
        val config = configRepository.current()
        val model = config.model ?: fail(HttpStatus.CONFLICT, "Busca nao configurada")
        val maxResults = (limit ?: MAX_RESULTS).coerceIn(1, MAX_RESULTS)

        if (!permits.tryAcquire(properties.searchQueueWait.toMillis(), TimeUnit.MILLISECONDS)) {
            fail(HttpStatus.TOO_MANY_REQUESTS, "Busca ocupada, tente de novo em instantes")
        }
        try {
            val deadline = clock.instant().plus(properties.searchTimeout)
            val vector = queryVector(companyId, model, config.dims, query)
            val minScore = config.bandLow.toDouble()
            val today = LocalDate.ofInstant(clock.instant(), PROACTIVE_ZONE)
            val days = daysBetween(from, minOf(to, today))
            val top = vectorStore.topK(companyId, model, config.dims, days, vector, properties.topKChunks, minScore, deadline)
            val results = toCalls(companyId, top.hits, config, maxResults)
            val (indexed, total) = chunkRepository.coverage(companyId, model, startOf(from), startOf(to.plusDays(1)))
            val closest = if (results.isEmpty() && !top.truncated) {
                closestOutside(companyId, model, config, from, to, today, vector, deadline)
            } else null
            return SearchOutcome(results, SearchCoverage(indexed, total), closest, top.truncated)
        } finally {
            permits.release()
        }
    }

    /** Agrupa os trechos por chamada (melhor trecho de cada uma) e lê o texto só dos vencedores. */
    private fun toCalls(companyId: String, hits: List<ChunkHit>, config: EmbeddingConfig, maxResults: Int): List<SearchHit> {
        val byCall = hits.groupBy { it.cdrUniqueId }
        val best = byCall.values.map { it.first() }.sortedByDescending { it.score }.take(maxResults)
        val texts = chunkRepository.findTexts(companyId, best.map { it.id })
        return best.mapNotNull { hit ->
            val text = texts[hit.id] ?: return@mapNotNull null
            SearchHit(
                hit.cdrUniqueId, hit.callStartTime, band(hit.score, config), round(hit.score), text.text, text.startSecond,
                byCall.getValue(hit.cdrUniqueId).size - 1,
            )
        }
    }

    /** Até 2 meses antes do início do período e, se o período é antigo, de depois dele até hoje (máximo 2 meses). */
    private fun closestOutside(
        companyId: String, model: String, config: EmbeddingConfig, from: LocalDate, to: LocalDate, today: LocalDate,
        vector: FloatArray, deadline: Instant,
    ): ClosestOutside? {
        val before = daysBetween(from.minusDays(OUTSIDE_DAYS), from.minusDays(1))
        val after = daysBetween(to.plusDays(1), minOf(today, to.plusDays(OUTSIDE_DAYS)))
        val hit = vectorStore.topK(companyId, model, config.dims, after + before, vector, 1, config.bandLow.toDouble(), deadline)
            .hits.firstOrNull() ?: return null
        return ClosestOutside(hit.cdrUniqueId, LocalDate.ofInstant(hit.callStartTime, PROACTIVE_ZONE), band(hit.score, config))
    }

    private fun queryVector(companyId: String, model: String, dims: Int, query: String): FloatArray {
        val now = clock.instant()
        val key = QueryKey(model, dims, query)
        queryCache[key]?.takeIf { it.expiresAt > now }?.let { return it.vector }
        if (queryCache.size > QUERY_CACHE_MAX) queryCache.entries.removeIf { it.value.expiresAt <= now }
        if (queryCache.size > QUERY_CACHE_MAX) queryCache.clear()

        val instruction = properties.queryInstruction.trim()
        val input = if (instruction.isEmpty()) query else "Instruct: $instruction\nQuery:$query"
        val result = try {
            embeddingClient.embed(listOf(input), model, dims)
        } catch (e: EmbeddingFailedException) {
            fail(HttpStatus.BAD_GATEWAY, "Nao foi possivel gerar o embedding da busca")
        }
        usageService.recordEmbedding(companyId, 0, model, result.inputTokens, result.cost, now)
        val vector = VectorCodec.normalize(result.vectors.single())
        queryCache[key] = CachedQuery(vector, now.plus(properties.queryCacheTtl))
        return vector
    }

    private fun band(score: Double, config: EmbeddingConfig): SimilarityBand = when {
        score >= config.bandHigh.toDouble() -> SimilarityBand.HIGH
        score >= config.bandMedium.toDouble() -> SimilarityBand.MEDIUM
        else -> SimilarityBand.LOW
    }

    private fun round(score: Double): Double = BigDecimal(score).setScale(3, RoundingMode.HALF_UP).toDouble()

    private fun startOf(day: LocalDate): Instant = day.atStartOfDay(PROACTIVE_ZONE).toInstant()

    private fun daysBetween(from: LocalDate, to: LocalDate): List<LocalDate> =
        if (to < from) emptyList() else from.datesUntil(to.plusDays(1)).toList()

    private fun fail(status: HttpStatus, message: String): Nothing = throw ResponseStatusException(status, message)

    private companion object {
        /** O relatório permite até 2 meses; mesma folga de `/proactive-runs/daily`. */
        const val MAX_DAYS = 100L
        const val OUTSIDE_DAYS = 61L
        const val MAX_RESULTS = 200
        const val MAX_QUERY_CHARS = 500
        const val QUERY_CACHE_MAX = 1000
    }
}
