package br.com.vipsolutions.vipia.usage

import org.springframework.stereotype.Service
import java.time.Instant

@Service
class UsageService(private val repository: UsageRecordRepository) {

    /** Controle interno de consumo; não é base de faturamento (a IA é vendida por assinatura). `cost` fica NULL. */
    fun recordTranscription(companyId: String, transcriptionId: Long, audioSeconds: Double, model: String, now: Instant) {
        repository.save(
            UsageRecordEntity(
                companyId = companyId,
                usageType = UsageType.TRANSCRIPTION,
                referenceId = transcriptionId,
                provider = UsageProvider.ELEVENLABS,
                model = model,
                audioSeconds = audioSeconds,
                createdAt = now,
            )
        )
    }
}
