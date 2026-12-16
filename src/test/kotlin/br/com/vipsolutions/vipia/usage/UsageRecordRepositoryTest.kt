package br.com.vipsolutions.vipia.usage

import br.com.vipsolutions.vipia.support.Fixtures.NOW
import br.com.vipsolutions.vipia.support.IntegrationTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal

class UsageRecordRepositoryTest : IntegrationTest() {

    @Autowired
    lateinit var repository: UsageRecordRepository

    @Test
    fun `guarda custo com 10 casas sem truncar`() {
        val id = repository.save(
            UsageRecordEntity(
                companyId = "100023",
                usageType = UsageType.AGENT_RUN,
                referenceId = 1,
                provider = UsageProvider.OPENROUTER,
                model = "modelo/x",
                inputTokens = 225,
                outputTokens = 212,
                cost = BigDecimal("0.0000801234"),
                createdAt = NOW,
            )
        ).id!!

        assertEquals(0, BigDecimal("0.0000801234").compareTo(repository.findById(id).get().cost))
    }
}
