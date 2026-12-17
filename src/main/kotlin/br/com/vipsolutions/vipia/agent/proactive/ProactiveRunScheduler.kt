package br.com.vipsolutions.vipia.agent.proactive

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** A cada minuto cria as execuções da hora; a fila é varrida no mesmo intervalo dos agentes por chamada. */
@Component
@ConditionalOnProperty(prefix = "vip-ia.scheduling", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class ProactiveRunScheduler(
    private val enqueuer: ProactiveRunEnqueuer,
    private val processor: ProactiveRunProcessor,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(fixedDelayString = "PT1M")
    fun enqueue() {
        try {
            enqueuer.enqueueDue()
        } catch (e: Exception) {
            logger.error("Erro ao criar execucoes proativas", e)
        }
    }

    @Scheduled(fixedDelayString = "\${vip-ia.agent.poll-interval:PT10S}")
    fun process() {
        try {
            processor.processDueTasks()
        } catch (e: Exception) {
            logger.error("Erro na varredura da fila de execucoes proativas", e)
        }
    }
}
