package br.com.vipsolutions.vipia.search

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant

/**
 * Modelo de embedding da plataforma e cortes das faixas de semelhança (Alta ≥ [bandHigh], Média ≥ [bandMedium],
 * Baixa ≥ [bandLow]; abaixo de [bandLow] a chamada não entra no resultado). Sem [model], a busca está desligada.
 */
data class EmbeddingConfig(
    val model: String?,
    val dims: Int,
    val bandHigh: BigDecimal,
    val bandMedium: BigDecimal,
    val bandLow: BigDecimal,
)

/** Linha única `id = 1`, lida a cada uso para valer sem reiniciar o serviço. */
@Repository
class EmbeddingConfigRepository(private val jdbcTemplate: JdbcTemplate) {

    fun current(): EmbeddingConfig =
        jdbcTemplate.query(
            "SELECT model, dims, band_high, band_medium, band_low FROM embedding_config WHERE id = $ID",
        ) { rs, _ ->
            EmbeddingConfig(rs.getString(1), rs.getInt(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5))
        }.firstOrNull() ?: DEFAULT

    fun save(config: EmbeddingConfig, now: Instant) {
        jdbcTemplate.update(
            """INSERT INTO embedding_config (id, model, dims, band_high, band_medium, band_low, updated_at)
               VALUES ($ID, ?, ?, ?, ?, ?, ?)
               ON DUPLICATE KEY UPDATE model = VALUES(model), dims = VALUES(dims), band_high = VALUES(band_high),
                   band_medium = VALUES(band_medium), band_low = VALUES(band_low), updated_at = VALUES(updated_at)""",
            config.model, config.dims, config.bandHigh, config.bandMedium, config.bandLow, Timestamp.from(now),
        )
    }

    companion object {
        private const val ID = 1
        /** Mesmos valores do script de criação: desligada, 768 dimensões e faixas iniciais a recalibrar por modelo. */
        val DEFAULT = EmbeddingConfig(null, 768, BigDecimal("0.600"), BigDecimal("0.450"), BigDecimal("0.350"))
    }
}
