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
     * `cost` = `audioSeconds` × `elevenlabs.cost-per-hour` / 3600, em USD com 6 casas.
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

    fun transcriptionCost(audioSeconds: Double): BigDecimal =
        BigDecimal.valueOf(audioSeconds)
            .multiply(elevenLabsProperties.costPerHour)
            .divide(SECONDS_PER_HOUR, 6, RoundingMode.HALF_UP)

    private companion object {
        val SECONDS_PER_HOUR: BigDecimal = BigDecimal.valueOf(3600)
    }
}
