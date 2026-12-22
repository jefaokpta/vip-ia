package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.agent.proactive.PROACTIVE_ZONE
import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.usage.UsageRecordRepository
import br.com.vipsolutions.vipia.usage.UsageService
import br.com.vipsolutions.vipia.usage.UsageType
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class SearchServiceTest : IntegrationTest() {

    @Autowired lateinit var configRepository: EmbeddingConfigRepository
    @Autowired lateinit var chunkRepository: CallChunkRepository
    @Autowired lateinit var usageService: UsageService
    @Autowired lateinit var usageRepository: UsageRecordRepository

    private val now = Instant.parse("2026-12-22T15:00:00Z")
    private val today = LocalDate.ofInstant(now, PROACTIVE_ZONE)
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val client = mockk<EmbeddingClient>()
    private val properties = SearchProperties()
    private lateinit var service: SearchService

    private val cancel = floatArrayOf(1f, 0f, 0f, 0f)
    private val invoice = floatArrayOf(0f, 1f, 0f, 0f)
    private val half = floatArrayOf(0.5f, 0.87f, 0f, 0f)

    @BeforeEach
    fun setUp() {
        service = SearchService(
            configRepository, client, VectorStore(chunkRepository, properties, clock), chunkRepository, usageService,
            properties, clock,
        )
        every { client.embed(any(), any(), any()) } returns EmbeddingResult(listOf(cancel), 7, BigDecimal("0.0000001"))
        configRepository.save(EmbeddingConfig("m/emb", 4, BigDecimal("0.6"), BigDecimal("0.45"), BigDecimal("0.35")), now)
    }

    private var nextTranscription = 1L

    /** Uma transcrição concluída, com job DONE e trechos com os vetores dados. */
    private fun call(company: String, cdr: String, day: LocalDate, vararg vectors: FloatArray, embedded: Boolean = true) {
        val start = day.atStartOfDay(PROACTIVE_ZONE).toInstant().plus(10, ChronoUnit.HOURS)
        val id = nextTranscription++
        jdbcTemplate.update(
            """INSERT INTO transcription (id, company_id, cdr_unique_id, record_name, status, next_attempt_at, call_start_time,
                   src, destination, peer, disposition, userfield, call_duration, created_at, updated_at)
               VALUES (?, ?, ?, 'r.mp3', 'DONE', ?, ?, '1', '2', 'p', 'ANSWERED', 'OUTBOUND', 60, ?, ?)""",
            id, company, cdr, Timestamp.from(now), Timestamp.from(start), Timestamp.from(now), Timestamp.from(now),
        )
        if (!embedded) return
        jdbcTemplate.update(
            """INSERT INTO embedding_job (company_id, transcription_id, model, status, attempts, next_attempt_at, created_at, updated_at)
               VALUES (?, ?, 'm/emb', 'DONE', 1, ?, ?, ?)""",
            company, id, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now),
        )
        chunkRepository.replace(id, "m/emb", vectors.mapIndexed { i, v ->
            val e = VectorCodec.encode(v)
            CallChunk(company, cdr, id, start, i, i * 30.0, "$cdr trecho $i", "m/emb", 4, e.bytes, e.scale)
        }, now)
    }

    @Test
    fun `agrupa por chamada, aplica faixas e ignora abaixo da nota minima`() {
        call("A", "c-high", today.minusDays(1), invoice, cancel, cancel)
        call("A", "c-medium", today.minusDays(2), half)
        call("A", "c-none", today.minusDays(2), invoice)

        val outcome = service.search("A", "quero cancelar", today.minusDays(5), today, null)

        assertEquals(listOf("c-high", "c-medium"), outcome.results.map { it.cdrUniqueId })
        val high = outcome.results[0]
        assertEquals(SimilarityBand.HIGH, high.band)
        assertEquals("c-high trecho 1", high.excerpt)
        assertEquals(30.0, high.startSecond)
        assertEquals(1, high.moreMatches)
        assertEquals(SimilarityBand.MEDIUM, outcome.results[1].band)
        assertEquals(SearchCoverage(3, 3), outcome.coverage)
        assertNull(outcome.closestOutside)
    }

    @Test
    fun `nunca devolve chamadas de outra empresa`() {
        call("B", "c-outra", today.minusDays(1), cancel)
        val outcome = service.search("A", "quero cancelar", today.minusDays(5), today, null)
        assertTrue(outcome.results.isEmpty())
        assertNull(outcome.closestOutside)
        assertEquals(SearchCoverage(0, 0), outcome.coverage)
    }

    @Test
    fun `cobertura conta transcricoes sem embedding`() {
        call("A", "c1", today.minusDays(1), cancel)
        call("A", "c2", today.minusDays(1), embedded = false)
        assertEquals(SearchCoverage(1, 2), service.search("A", "cancelar", today.minusDays(1), today, null).coverage)
    }

    @Test
    fun `sem candidatas no periodo aponta a mais parecida fora dele`() {
        call("A", "c-antiga", today.minusDays(20), cancel)
        call("A", "c-hoje", today, invoice)
        val outcome = service.search("A", "cancelar", today.minusDays(3), today, null)
        assertTrue(outcome.results.isEmpty())
        assertEquals(ClosestOutside("c-antiga", today.minusDays(20), SimilarityBand.HIGH), outcome.closestOutside)
    }

    @Test
    fun `envia a instrucao da consulta, grava so o consumo e reaproveita o embedding da mesma busca`() {
        call("A", "c1", today.minusDays(1), cancel)
        service.search("A", "  quero cancelar ", today.minusDays(1), today, null)
        service.search("A", "quero cancelar", today.minusDays(1), today, null)

        verify(exactly = 1) {
            client.embed(listOf("Instruct: ${properties.queryInstruction}\nQuery:quero cancelar"), "m/emb", 4)
        }
        val usage = usageRepository.findAll().filter { it.usageType == UsageType.EMBEDDING && it.referenceId == 0L }
        assertEquals(1, usage.size)
        assertEquals("A", usage[0].companyId)
        assertEquals(7, usage[0].inputTokens)
    }

    @Test
    fun `valida periodo, texto, busca desligada e falha do provedor`() {
        fun status(block: () -> Unit) = assertThrows<ResponseStatusException> { block() }.statusCode.value()

        assertEquals(400, status { service.search("A", " ", today, today, null) })
        assertEquals(400, status { service.search("A", "x".repeat(501), today, today, null) })
        assertEquals(400, status { service.search("A", "x", today, today.minusDays(1), null) })
        assertEquals(400, status { service.search("A", "x", today.minusDays(101), today, null) })

        every { client.embed(any(), any(), any()) } throws EmbeddingFailedException("HTTP 503", retryable = true)
        assertEquals(HttpStatus.BAD_GATEWAY.value(), status { service.search("A", "outra", today, today, null) })

        configRepository.save(EmbeddingConfig(null, 4, BigDecimal("0.6"), BigDecimal("0.45"), BigDecimal("0.35")), now)
        assertEquals(409, status { service.search("A", "x", today, today, null) })
    }

    @Test
    fun `limite de resultados`() {
        (1..5).forEach { call("A", "c$it", today.minusDays(1), cancel) }
        assertEquals(2, service.search("A", "cancelar", today.minusDays(1), today, 2).results.size)
    }
}
