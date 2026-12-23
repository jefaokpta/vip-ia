package br.com.vipsolutions.vipia.usage.api

import br.com.vipsolutions.vipia.support.IntegrationTest
import br.com.vipsolutions.vipia.support.TestTokens
import br.com.vipsolutions.vipia.usage.UsageProvider
import br.com.vipsolutions.vipia.usage.UsageRecordEntity
import br.com.vipsolutions.vipia.usage.UsageRecordRepository
import br.com.vipsolutions.vipia.usage.UsageType
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

class UsageControllerTest : IntegrationTest() {

    @Autowired lateinit var usageRepository: UsageRecordRepository

    private fun usage(companyId: String, seconds: Double, at: String) = usageRepository.save(
        UsageRecordEntity(
            companyId = companyId,
            usageType = UsageType.TRANSCRIPTION,
            referenceId = 1,
            provider = UsageProvider.ELEVENLABS,
            model = "nova-3",
            audioSeconds = seconds,
            createdAt = Instant.parse(at),
        )
    )

    private fun request() = get("/internal/usage")
        .param("companyId", "100023")
        .param("from", "2026-10-01T00:00:00Z")
        .param("to", "2026-11-01T00:00:00Z")

    @Test
    fun `financeiro da plataforma ve o consumo agregado do periodo`() {
        usage("100023", 60.0, "2026-10-05T10:00:00Z")
        usage("100023", 30.5, "2026-10-20T10:00:00Z")
        usage("100023", 99.0, "2026-11-01T00:00:00Z") // fora: to é exclusivo
        usage("999999", 10.0, "2026-10-05T10:00:00Z") // outra empresa

        mockMvc.perform(request().header("Authorization", TestTokens.bearer(roles = listOf("ROLE_SAAS_FINANCE"))))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.companyId").value("100023"))
            .andExpect(jsonPath("$.items", hasSize<Any>(1)))
            .andExpect(jsonPath("$.items[0].provider").value("ELEVENLABS"))
            .andExpect(jsonPath("$.items[0].usageType").value("TRANSCRIPTION"))
            .andExpect(jsonPath("$.items[0].model").value("nova-3"))
            .andExpect(jsonPath("$.items[0].records").value(2))
            .andExpect(jsonPath("$.items[0].audioSeconds").value(90.5))
    }

    @Test
    fun `usuario de empresa nao acessa o relatorio`() {
        mockMvc.perform(request().header("Authorization", TestTokens.bearer(roles = listOf("ROLE_COMPANY_ADMIN"))))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `sem token retorna 401`() {
        mockMvc.perform(request()).andExpect(status().isUnauthorized)
    }

    @Test
    fun `painel de consumo soma o custo de todas as empresas por tipo nos ultimos 30 dias`() {
        val now = Instant.now()
        fun record(company: String, type: UsageType, cost: String, daysAgo: Long) = usageRepository.save(
            UsageRecordEntity(
                companyId = company, usageType = type, referenceId = 1, provider = UsageProvider.OPENROUTER,
                model = "m", cost = java.math.BigDecimal(cost), createdAt = now.minus(java.time.Duration.ofDays(daysAgo)),
            )
        )
        record("100023", UsageType.TRANSCRIPTION, "1.50", 1)
        record("200000", UsageType.TRANSCRIPTION, "2.00", 10)
        record("100023", UsageType.AGENT_RUN, "0.25", 2)
        record("100023", UsageType.AGENT_RUN, "9.00", 40)

        mockMvc.perform(get("/internal/usage/totals").header("Authorization", TestTokens.bearer(roles = listOf("ROLE_SAAS_FINANCE"))))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.total").value(3.75))
            .andExpect(jsonPath("$.byType", hasSize<Any>(UsageType.entries.size)))
            .andExpect(jsonPath("$.byType[?(@.usageType == 'TRANSCRIPTION')].cost").value(3.5))
            .andExpect(jsonPath("$.byType[?(@.usageType == 'AGENT_RUN')].records").value(1))
            .andExpect(jsonPath("$.byType[?(@.usageType == 'EMBEDDING')].cost").value(0))
            .andExpect(jsonPath("$.byCompany", hasSize<Any>(2)))
            .andExpect(jsonPath("$.byCompany[0].companyId").value("200000"))
            .andExpect(jsonPath("$.byCompany[0].total").value(2.0))
            .andExpect(jsonPath("$.byCompany[1].companyId").value("100023"))
            .andExpect(jsonPath("$.byCompany[1].total").value(1.75))
            .andExpect(jsonPath("$.byCompany[1].byType.TRANSCRIPTION").value(1.5))
            .andExpect(jsonPath("$.byCompany[1].byType.AGENT_RUN").value(0.25))
            .andExpect(jsonPath("$.byCompany[1].byType.EMBEDDING").value(0))
    }

    @Test
    fun `painel de consumo so para o financeiro da plataforma`() {
        mockMvc.perform(get("/internal/usage/totals").header("Authorization", TestTokens.bearer(roles = listOf("ROLE_SAAS_SUPPORT"))))
            .andExpect(status().isForbidden)
        mockMvc.perform(get("/internal/usage/totals")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `creditos dos provedores so para o financeiro e cada um com seu estado`() {
        mockMvc.perform(get("/internal/usage/credits").header("Authorization", TestTokens.bearer(roles = listOf("ROLE_SAAS_SUPPORT"))))
            .andExpect(status().isForbidden)
        mockMvc.perform(get("/internal/usage/credits").header("Authorization", TestTokens.bearer(roles = listOf("ROLE_SAAS_FINANCE"))))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))
            .andExpect(jsonPath("$[0].provider").value("OPENROUTER"))
            .andExpect(jsonPath("$[1].provider").value("ELEVENLABS"))
            // no teste as APIs apontam para localhost:0: a falha vira "indisponível", não erro 500
            .andExpect(jsonPath("$[0].available").value(false))
    }
}
