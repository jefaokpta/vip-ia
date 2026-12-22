package br.com.vipsolutions.vipia.search

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(prefix = "vip-ia.scheduling", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class EmbeddingJobScheduler(private val processor: EmbeddingJobProcessor) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(fixedDelayString = "\${vip-ia.search.poll-interval:PT10S}")
    fun run() {
        try {
            processor.processDueTasks()
        } catch (e: Exception) {
            logger.error("Erro na varredura da fila de embeddings", e)
        }
    }
}
