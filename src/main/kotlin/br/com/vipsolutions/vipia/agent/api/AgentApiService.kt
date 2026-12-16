package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.AgentEntity
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.CallDirection
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.api.dto.AgentRequest
import br.com.vipsolutions.vipia.agent.api.dto.AgentResponse
import br.com.vipsolutions.vipia.auth.UserPrincipal
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant

/**
 * Regras da API de agentes. Visibilidade: plataforma, própria empresa ou PUBLIC. Edição: só o dono; agente da
 * plataforma só por `ROLE_SAAS_ADMIN`. Agente de outra empresa (mesmo PUBLIC) responde 404 na edição.
 */
@Service
class AgentApiService(
    private val repository: AgentRepository,
    private val autoRepository: CompanyAgentAutoRepository,
    private val clock: Clock,
) {

    fun list(user: UserPrincipal): List<AgentResponse> {
        val directions = autoRepository.findByCompany(user.companyId).associate { it.agentId to it.callDirection }
        return repository.findVisibleTo(user.companyId).map { it.toResponse(user, directions[it.id]) }
    }

    fun get(user: UserPrincipal, id: Long): AgentResponse {
        val agent = visibleOrNotFound(user, id)
        return agent.toResponse(user, autoRepository.directionOf(user.companyId, id))
    }

    @Transactional
    fun create(user: UserPrincipal, request: AgentRequest, platform: Boolean): AgentResponse {
        if (platform && !user.isSaasAdmin()) forbidden("Somente SAAS_ADMIN cria agente de plataforma")
        validate(request)
        val now = Instant.now(clock)
        val saved = repository.save(
            AgentEntity(
                ownerCompanyId = if (platform) null else user.companyId,
                name = request.name.trim(),
                description = request.description?.trim()?.ifBlank { null },
                prompt = request.prompt,
                outputType = request.outputType,
                outputLabels = request.outputLabels?.ifBlank { null },
                outputSchema = request.outputSchema?.ifBlank { null },
                visibility = request.visibility,
                active = request.active,
                createdAt = now,
                updatedAt = now,
            )
        )
        return saved.toResponse(user, autoDirection = null)
    }

    /** `version` só sobe quando muda o que afeta o resultado: prompt, tipo, labels ou schema. */
    @Transactional
    fun update(user: UserPrincipal, id: Long, request: AgentRequest): AgentResponse {
        val current = editableOrFail(user, id)
        validate(request)
        val outputLabels = request.outputLabels?.ifBlank { null }
        val outputSchema = request.outputSchema?.ifBlank { null }
        val changedOutput = request.prompt != current.prompt || request.outputType != current.outputType ||
            outputLabels != current.outputLabels || outputSchema != current.outputSchema
        val saved = repository.save(
            current.copy(
                name = request.name.trim(),
                description = request.description?.trim()?.ifBlank { null },
                prompt = request.prompt,
                outputType = request.outputType,
                outputLabels = outputLabels,
                outputSchema = outputSchema,
                visibility = request.visibility,
                active = request.active,
                version = if (changedOutput) current.version + 1 else current.version,
                updatedAt = Instant.now(clock),
            )
        )
        return saved.toResponse(user, autoRepository.directionOf(user.companyId, id))
    }

    /** Exclusão lógica: `active = false`. */
    @Transactional
    fun deactivate(user: UserPrincipal, id: Long) {
        val current = editableOrFail(user, id)
        repository.save(current.copy(active = false, updatedAt = Instant.now(clock)))
    }

    @Transactional
    fun enableAuto(user: UserPrincipal, id: Long, direction: CallDirection) {
        visibleOrNotFound(user, id)
        if (autoRepository.updateDirection(user.companyId, id, direction) == 0) {
            autoRepository.link(user.companyId, id, direction, Instant.now(clock))
        }
    }

    @Transactional
    fun disableAuto(user: UserPrincipal, id: Long) {
        // Sem checar visibilidade: o agente pode ter virado PRIVATE/inativo e a empresa ainda precisa desligar o vínculo.
        autoRepository.unlink(user.companyId, id)
    }

    private fun visibleOrNotFound(user: UserPrincipal, id: Long): AgentEntity =
        repository.findByIdVisibleTo(id, user.companyId) ?: notFound()

    /** Inclui agentes inativos do próprio dono (para reativar); `findByIdVisibleTo` só devolve ativos. */
    private fun editableOrFail(user: UserPrincipal, id: Long): AgentEntity {
        val agent = repository.findById(id).orElse(null) ?: notFound()
        return when (agent.ownerCompanyId) {
            null -> if (user.isSaasAdmin()) agent else forbidden("Agente de plataforma so pode ser alterado por SAAS_ADMIN")
            user.companyId -> agent
            else -> notFound()
        }
    }

    private fun validate(request: AgentRequest) {
        if (request.name.isBlank()) badRequest("name nao pode ser vazio")
        if (request.name.trim().length > MAX_NAME) badRequest("name excede $MAX_NAME caracteres")
        if (request.prompt.isBlank()) badRequest("prompt nao pode ser vazio")
        if ((request.description?.trim()?.length ?: 0) > MAX_DESCRIPTION) badRequest("description excede $MAX_DESCRIPTION caracteres")
        // As colunas são JSON no MySQL: texto inválido viraria erro 500 no insert.
        requireJson("outputLabels", request.outputLabels)
        requireJson("outputSchema", request.outputSchema)
    }

    private fun requireJson(field: String, value: String?) {
        if (value.isNullOrBlank()) return
        try {
            JSON.readTree(value)
        } catch (_: Exception) {
            badRequest("$field deve ser um JSON valido")
        }
    }

    private fun AgentEntity.toResponse(user: UserPrincipal, autoDirection: CallDirection?) = AgentResponse(
        id = id!!,
        name = name,
        description = description,
        prompt = prompt,
        outputType = outputType,
        outputLabels = outputLabels,
        outputSchema = outputSchema,
        visibility = visibility,
        version = version,
        active = active,
        platform = ownerCompanyId == null,
        editable = if (ownerCompanyId == null) user.isSaasAdmin() else ownerCompanyId == user.companyId,
        autoEnabled = autoDirection != null,
        autoDirection = autoDirection,
    )

    private fun UserPrincipal.isSaasAdmin() = "ROLE_SAAS_ADMIN" in roles

    private fun notFound(): Nothing = throw ResponseStatusException(HttpStatus.NOT_FOUND, "Agente nao encontrado")
    private fun forbidden(message: String): Nothing = throw ResponseStatusException(HttpStatus.FORBIDDEN, message)
    private fun badRequest(message: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)

    private companion object {
        const val MAX_NAME = 255
        const val MAX_DESCRIPTION = 1000
        val JSON = JsonMapper.builder().build()
    }
}
