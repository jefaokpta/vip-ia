package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.LlmModelEntity
import br.com.vipsolutions.vipia.agent.LlmModelRepository
import br.com.vipsolutions.vipia.agent.api.dto.LlmModelRequest
import br.com.vipsolutions.vipia.agent.api.dto.LlmModelResponse
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Instant

/** Modelos do OpenRouter globais da plataforma, usados em fallback pelos agentes. */
@RestController
@RequestMapping("/internal/llm-models")
@PreAuthorize("hasAnyAuthority('ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')")
class LlmModelController(
    private val repository: LlmModelRepository,
    private val clock: Clock,
) {

    @GetMapping
    fun list(): List<LlmModelResponse> = repository.findActiveOrdered().map { it.toResponse() }

    /** Substitui a lista inteira: apaga e reinsere com priority 1..n, tudo na mesma transação. */
    @PutMapping
    @Transactional
    fun replace(@RequestBody request: List<LlmModelRequest>): List<LlmModelResponse> {
        val models = request.map { it.model.trim() }
        if (models.size !in 1..MAX_MODELS) badRequest("Informe de 1 a $MAX_MODELS modelos (recebido: ${models.size})")
        if (models.any { it.length > MAX_MODEL_LENGTH }) badRequest("Nome de modelo excede $MAX_MODEL_LENGTH caracteres")
        if (models.any { it.isBlank() }) badRequest("Nome de modelo nao pode ser vazio")
        if (models.toSet().size != models.size) badRequest("Modelos duplicados na lista")

        repository.deleteAll()
        val now = Instant.now(clock)
        return repository.saveAll(
            models.mapIndexed { index, model -> LlmModelEntity(model = model, priority = index + 1, updatedAt = now) }
        ).map { it.toResponse() }
    }

    private fun badRequest(message: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)

    private fun LlmModelEntity.toResponse() = LlmModelResponse(model, priority, active)

    private companion object {
        const val MAX_MODELS = 3
        const val MAX_MODEL_LENGTH = 100
    }
}
