package br.com.vipsolutions.vipia.usage.api

import br.com.vipsolutions.vipia.usage.UsageType
import br.com.vipsolutions.vipia.usage.api.dto.UsageReport
import br.com.vipsolutions.vipia.usage.credits.ProviderCredits
import br.com.vipsolutions.vipia.usage.credits.ProviderCreditsService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Total (US$) do período e custo de cada tipo de uso, com todos os tipos presentes (zero quando não houve uso). */
data class UsageTotals(
    val from: Instant,
    val to: Instant,
    val total: BigDecimal,
    val byType: List<UsageTypeTotal>,
    /** Empresas com consumo no período, da que mais gastou para a que menos gastou. */
    val byCompany: List<CompanyUsage>,
)

/** Consumo de uma empresa: total e custo de cada tipo (todos os tipos presentes, zero quando não usou). */
data class CompanyUsage(val companyId: String, val total: BigDecimal, val byType: Map<UsageType, BigDecimal>)

/** Consumido pelo relatório financeiro (manager). Roles são cumulativas: SAAS_ADMIN também tem SAAS_FINANCE. */
@RestController
@RequestMapping("/internal/usage")
class UsageController(
    private val repository: UsageReportRepository,
    private val clock: Clock,
    private val credits: ProviderCreditsService,
) {

    @GetMapping
    @PreAuthorize("hasAuthority('ROLE_SAAS_FINANCE')")
    fun report(
        @RequestParam companyId: String,
        @RequestParam from: Instant,
        @RequestParam to: Instant,
    ): UsageReport = UsageReport(companyId, from, to, repository.summarize(companyId, from, to))

    /** Painel de consumo de IA da plataforma: custo por tipo nos últimos [days] dias (todas as empresas, todos os tipos). */
    @GetMapping("/totals")
    @PreAuthorize("hasAuthority('ROLE_SAAS_FINANCE')")
    fun totals(@RequestParam(defaultValue = "30") days: Long): UsageTotals {
        val to = clock.instant()
        val from = to.minus(Duration.ofDays(days.coerceIn(1, 366)))
        val found = repository.totalsByType(from, to).associateBy { it.usageType }
        val byType = UsageType.entries.map { found[it] ?: UsageTypeTotal(it, 0, BigDecimal.ZERO) }
        val byCompany = repository.costsByCompany(from, to).groupBy { it.companyId }.map { (companyId, costs) ->
            val costByType = costs.associate { it.usageType to it.cost }
            CompanyUsage(
                companyId,
                costs.fold(BigDecimal.ZERO) { sum, c -> sum + c.cost },
                UsageType.entries.associateWith { costByType[it] ?: BigDecimal.ZERO },
            )
        }.sortedByDescending { it.total }
        return UsageTotals(from, to, byType.fold(BigDecimal.ZERO) { sum, t -> sum + t.cost }, byType, byCompany)
    }

    /** Créditos restantes na OpenRouter e na ElevenLabs (cache de até 15 min), com o indicador de saldo baixo. */
    @GetMapping("/credits")
    @PreAuthorize("hasAuthority('ROLE_SAAS_FINANCE')")
    fun credits(): List<ProviderCredits> = credits.current()
}
