package br.com.vipsolutions.vipia.usage

import br.com.vipsolutions.vipia.elevenlabs.ElevenLabsProperties
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

@Service
class UsageService(
    private val repository: UsageRecordRepository,
    private val elevenLabsProperties: ElevenLabsProperties,
) {

    /**
     * Controle interno de consumo; não é base de faturamento (a IA é vendida por assinatura).
     * `cost` = `audioSeconds` × `elevenlabs.cost-per-hour` / 3600, em USD com 10 casas (mesma escala da coluna `cost`, DECIMAL(18,10)).
     */
    fun recordTranscription(companyId: String, transcriptionId: Long, audioSeconds: Double, model: String, now: Instant) {
        repository.save(
            UsageRecordEntity(
                companyId = companyId,
                usageType = UsageType.TRANSCRIPTION,
                referenceId = transcriptionId,
                provider = UsageProvider.ELEVENLABS,
                model = model,
                audioSeconds = audioSeconds,
                cost = transcriptionCost(audioSeconds),
                createdAt = now,
            )
        )
    }

    /** Consumo de uma execução de agente no OpenRouter; `cost` (USD) vem da resposta do provedor e pode ser nulo. */
    fun recordAgentRun(
        companyId: String, agentRunId: Long, model: String,
        inputTokens: Int?, outputTokens: Int?, cost: BigDecimal?, now: Instant,
    ) {
        repository.save(
            UsageRecordEntity(
                companyId = companyId,
                usageType = UsageType.AGENT_RUN,
                referenceId = agentRunId,
                provider = UsageProvider.OPENROUTER,
                model = model,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                cost = cost,
                createdAt = now,
            )
        )
    }

    fun recordProactiveRun(
        companyId: String, proactiveRunId: Long, model: String,
        inputTokens: Int?, outputTokens: Int?, cost: BigDecimal?, now: Instant,
    ) {
        repository.save(
            UsageRecordEntity(
                companyId = companyId,
                usageType = UsageType.PROACTIVE_RUN,
                referenceId = proactiveRunId,
                provider = UsageProvider.OPENROUTER,
                model = model,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                cost = cost,
                createdAt = now,
            )
        )
    }

    fun recordSpeakerIdentification(
        companyId: String, transcriptionId: Long, model: String,
        inputTokens: Int?, outputTokens: Int?, cost: BigDecimal?, now: Instant,
    ) {
        repository.save(
            UsageRecordEntity(
                companyId = companyId,
                usageType = UsageType.SPEAKER_ID,
                referenceId = transcriptionId,
                provider = UsageProvider.OPENROUTER,
                model = model,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                cost = cost,
                createdAt = now,
            )
        )
    }

    /**
     * Embeddings no OpenRouter: na criação dos trechos `referenceId` é a transcrição; na busca é 0 (a busca não tem
     * registro próprio e o texto buscado não é gravado).
     */
    fun recordEmbedding(companyId: String, referenceId: Long, model: String, inputTokens: Int?, cost: BigDecimal?, now: Instant) {
        repository.save(
            UsageRecordEntity(
                companyId = companyId,
                usageType = UsageType.EMBEDDING,
                referenceId = referenceId,
                provider = UsageProvider.OPENROUTER,
                model = model,
                inputTokens = inputTokens,
                cost = cost,
                createdAt = now,
            )
        )
    }

    fun transcriptionCost(audioSeconds: Double): BigDecimal =
        BigDecimal.valueOf(audioSeconds)
            .multiply(elevenLabsProperties.costPerHour)
            .divide(SECONDS_PER_HOUR, COST_SCALE, RoundingMode.HALF_UP)

    private companion object {
        val SECONDS_PER_HOUR: BigDecimal = BigDecimal.valueOf(3600)
        /** Casas decimais do custo; igual à escala de `usage_record.cost` para não truncar ao gravar. */
        const val COST_SCALE = 10
    }
}
