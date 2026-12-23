package br.com.vipsolutions.vipia.usage.api

import br.com.vipsolutions.vipia.usage.UsageProvider
import br.com.vipsolutions.vipia.usage.UsageType
import br.com.vipsolutions.vipia.usage.api.dto.UsageSummary
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

@Repository
class UsageReportRepository(private val jdbc: NamedParameterJdbcTemplate) {

    fun summarize(companyId: String, from: Instant, to: Instant): List<UsageSummary> = jdbc.query(
        """SELECT provider, usage_type, model,
                  COUNT(*) AS records,
                  COALESCE(SUM(audio_seconds), 0) AS audio_seconds,
                  COALESCE(SUM(input_tokens), 0) AS input_tokens,
                  COALESCE(SUM(output_tokens), 0) AS output_tokens,
                  SUM(cost) AS cost
           FROM usage_record
           WHERE company_id = :companyId AND created_at >= :from AND created_at < :to
           GROUP BY provider, usage_type, model
           ORDER BY provider, usage_type, model""",
        MapSqlParameterSource()
            .addValue("companyId", companyId)
            .addValue("from", Timestamp.from(from))
            .addValue("to", Timestamp.from(to)),
    ) { rs, _ ->
        UsageSummary(
            provider = UsageProvider.valueOf(rs.getString("provider")),
            usageType = UsageType.valueOf(rs.getString("usage_type")),
            model = rs.getString("model"),
            records = rs.getLong("records"),
            audioSeconds = rs.getDouble("audio_seconds"),
            inputTokens = rs.getLong("input_tokens"),
            outputTokens = rs.getLong("output_tokens"),
            cost = rs.getBigDecimal("cost"),
        )
    }

    /** Custo por empresa e tipo de uso no período (todas as empresas). */
    fun costsByCompany(from: Instant, to: Instant): List<CompanyTypeCost> = jdbc.query(
        """SELECT company_id, usage_type, COALESCE(SUM(cost), 0) AS cost
           FROM usage_record
           WHERE created_at >= :from AND created_at < :to
           GROUP BY company_id, usage_type""",
        MapSqlParameterSource().addValue("from", Timestamp.from(from)).addValue("to", Timestamp.from(to)),
    ) { rs, _ -> CompanyTypeCost(rs.getString("company_id"), UsageType.valueOf(rs.getString("usage_type")), rs.getBigDecimal("cost")) }

    /** Custo de toda a plataforma (todas as empresas) por tipo de uso no período. */
    fun totalsByType(from: Instant, to: Instant): List<UsageTypeTotal> = jdbc.query(
        """SELECT usage_type, COUNT(*) AS records, COALESCE(SUM(cost), 0) AS cost
           FROM usage_record
           WHERE created_at >= :from AND created_at < :to
           GROUP BY usage_type""",
        MapSqlParameterSource().addValue("from", Timestamp.from(from)).addValue("to", Timestamp.from(to)),
    ) { rs, _ -> UsageTypeTotal(UsageType.valueOf(rs.getString("usage_type")), rs.getLong("records"), rs.getBigDecimal("cost")) }
}

/** Custo (US$) de uma empresa num tipo de uso. */
data class CompanyTypeCost(val companyId: String, val usageType: UsageType, val cost: java.math.BigDecimal)

/** Custo (US$) e quantidade de registros de um tipo de uso. */
data class UsageTypeTotal(val usageType: UsageType, val records: Long, val cost: java.math.BigDecimal)
