package br.com.vipsolutions.vipia.search

import org.springframework.stereotype.Service
import java.time.Instant

@Service
class EmbeddingJobService(
    private val repository: EmbeddingJobRepository,
    private val configRepository: EmbeddingConfigRepository,
) {

    /** Enfileira a transcrição com o modelo atual; sem modelo configurado (busca desligada) não faz nada. */
    fun enqueue(companyId: String, transcriptionId: Long, now: Instant) {
        val model = configRepository.current().model ?: return
        repository.enqueue(companyId, transcriptionId, model, now)
    }
}
