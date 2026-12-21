package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.AgentEntity
import br.com.vipsolutions.vipia.agent.AgentRepository
import br.com.vipsolutions.vipia.agent.AgentRunRepository
import br.com.vipsolutions.vipia.agent.BuiltInAgents
import br.com.vipsolutions.vipia.agent.CallDirection
import br.com.vipsolutions.vipia.agent.OutputType
import br.com.vipsolutions.vipia.agent.AgentVisibility
import br.com.vipsolutions.vipia.agent.AgentKind
import br.com.vipsolutions.vipia.agent.CompanyAgentAutoRepository
import br.com.vipsolutions.vipia.agent.DefaultAgentsService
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
 * plataforma só por `ROLE_SAAS_SUPPORT` ou `ROLE_SAAS_ADMIN`; os fixos (`BuiltInAgents`) nunca são excluídos. Agente de outra empresa (mesmo PUBLIC) responde 404 na edição.
 */
@Service
class AgentApiService(
    private val repository: AgentRepository,
    private val autoRepository: CompanyAgentAutoRepository,
    private val defaultAgentsService: DefaultAgentsService,
    private val runRepository: AgentRunRepository,
    private val clock: Clock,
) {

    fun list(user: UserPrincipal): List<AgentResponse> {
        // o módulo IA no token só existe se a empresa tem o serviço
        if (IA_MODULE in user.modules) defaultAgentsService.ensure(user.companyId)
        val directions = autoRepository.findByCompany(user.companyId).associate { it.agentId to it.callDirection }
        // inativos só para quem pode editá-los (e reativar)
        val inactive = if (user.isAdmin()) repository.findInactiveEditableBy(user.companyId, user.editsPlatform()) else emptyList()
        return (repository.findVisibleTo(user.companyId) + inactive)
            .sortedWith(compareBy({ it.name }, { it.id }))
            .map { it.toResponse(user, directions[it.id]) }
    }

    fun get(user: UserPrincipal, id: Long): AgentResponse {
        val agent = readableOrNotFound(user, id)
        return agent.toResponse(user, autoRepository.directionOf(user.companyId, id))
    }

    @Transactional
    fun create(user: UserPrincipal, request: AgentRequest, platform: Boolean): AgentResponse {
        if (platform && !user.isSaasAdmin()) forbidden("Somente SAAS_ADMIN cria agente de plataforma")
        if (platform && request.kind == AgentKind.PROACTIVE) badRequest("Agente proativo nao pode ser de plataforma")
        validate(request)
        val kind = kindFields(user, request, current = null)
        val now = Instant.now(clock)
        val saved = repository.save(
            AgentEntity(
                ownerCompanyId = if (platform) null else user.companyId,
                name = request.name.trim(),
                description = request.description?.trim()?.ifBlank { null },
                prompt = request.prompt,
                outputType = kind.outputType,
                outputLabels = kind.outputLabels,
                outputSchema = kind.outputSchema,
                visibility = kind.visibility,
                active = request.active,
                kind = request.kind,
                sourceAgentId = kind.sourceAgentId,
                scheduleHours = kind.scheduleHours,
                scheduleDays = kind.scheduleDays,
                createdAt = now,
                updatedAt = now,
            )
        )
        // Proativo já nasce ligado na empresa dona; por chamada continua sendo ligado na lista.
        val autoStart = request.kind == AgentKind.PROACTIVE && request.startAuto
        if (autoStart) autoRepository.link(user.companyId, saved.id!!, CallDirection.BOTH, now)
        return saved.toResponse(user, if (autoStart) CallDirection.BOTH else null)
    }

    /** O `kind` é fixo desde a criação. `version` só sobe quando muda o que afeta o resultado: prompt, saída, labels ou schema. */
    @Transactional
    fun update(user: UserPrincipal, id: Long, request: AgentRequest): AgentResponse {
        val current = editableOrFail(user, id)
        validate(request)
        if (request.kind != current.kind) badRequest("O tipo do agente nao pode mudar depois de criado")
        if (BuiltInAgents.contains(id) &&
            (!request.active || request.visibility != AgentVisibility.PUBLIC || request.outputType != OutputType.TEXT ||
                request.sourceAgentId != current.sourceAgentId)
        ) {
            badRequest("Agente fixo da plataforma: deve ficar ativo, publico, com saida em texto e a mesma origem")
        }
        val kind = kindFields(user, request, current)
        val outputLabels = kind.outputLabels
        val outputSchema = kind.outputSchema
        val changedOutput = request.prompt != current.prompt || kind.outputType != current.outputType ||
            outputLabels != current.outputLabels || outputSchema != current.outputSchema
        val saved = repository.save(
            current.copy(
                name = request.name.trim(),
                description = request.description?.trim()?.ifBlank { null },
                prompt = request.prompt,
                outputType = kind.outputType,
                outputLabels = outputLabels,
                outputSchema = outputSchema,
                visibility = kind.visibility,
                active = request.active,
                sourceAgentId = kind.sourceAgentId,
                scheduleHours = kind.scheduleHours,
                scheduleDays = kind.scheduleDays,
                version = if (changedOutput) current.version + 1 else current.version,
                updatedAt = Instant.now(clock),
            )
        )
        return saved.toResponse(user, autoRepository.directionOf(user.companyId, id))
    }

    /**
     * Exclusão definitiva (para só desativar, `update` com `active = false`). Os resultados já gerados ficam, com o
     * nome do agente gravado neles.
     */
    @Transactional
    fun delete(user: UserPrincipal, id: Long) {
        val current = editableOrFail(user, id)
        if (BuiltInAgents.contains(id)) forbidden("Agente fixo da plataforma nao pode ser excluido")
        if (current.ownerCompanyId == null && !user.isSaasAdmin()) forbidden("Agente de plataforma so pode ser excluido por SAAS_ADMIN")
        runRepository.keepAgentName(id, current.name)
        autoRepository.unlinkAll(id)
        repository.deleteById(id)
    }

    /** Proativo não tem direção (vem do agente de origem): grava sempre BOTH e exige origem disponível à empresa. */
    @Transactional
    fun enableAuto(user: UserPrincipal, id: Long, direction: CallDirection) {
        val agent = visibleOrNotFound(user, id)
        val proactive = agent.kind == AgentKind.PROACTIVE
        if (proactive && agent.sourceAgentId?.let { repository.findByIdVisibleTo(it, user.companyId) } == null) {
            badRequest("Agente de origem inativo ou indisponivel para a empresa")
        }
        autoRepository.link(user.companyId, id, if (proactive) CallDirection.BOTH else direction, Instant.now(clock))
    }

    @Transactional
    fun disableAuto(user: UserPrincipal, id: Long) {
        // Sem checar visibilidade: o agente pode ter virado PRIVATE/inativo e a empresa ainda precisa desligar o vínculo.
        autoRepository.unlink(user.companyId, id)
    }

    private fun visibleOrNotFound(user: UserPrincipal, id: Long): AgentEntity =
        repository.findByIdVisibleTo(id, user.companyId) ?: notFound()

    /** Detalhe: ativos visíveis ou, para quem edita, o inativo que pode reativar. */
    private fun readableOrNotFound(user: UserPrincipal, id: Long): AgentEntity =
        repository.findByIdVisibleTo(id, user.companyId)
            ?: repository.findById(id).orElse(null)
                ?.takeIf { !it.active && user.isAdmin() && (it.ownerCompanyId == user.companyId || (it.ownerCompanyId == null && user.editsPlatform())) }
            ?: notFound()

    /** Inclui agentes inativos do próprio dono (para reativar); `findByIdVisibleTo` só devolve ativos. */
    private fun editableOrFail(user: UserPrincipal, id: Long): AgentEntity {
        val agent = repository.findById(id).orElse(null) ?: notFound()
        return when (agent.ownerCompanyId) {
            null -> if (user.editsPlatform()) agent else forbidden("Agente de plataforma so pode ser alterado por SAAS_SUPPORT ou SAAS_ADMIN")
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

    private data class KindFields(
        val outputType: OutputType,
        val outputLabels: String?,
        val outputSchema: String?,
        val visibility: AgentVisibility,
        val sourceAgentId: Long?,
        val scheduleHours: String?,
        val scheduleDays: String?,
    )

    /** PER_CALL ignora os campos de agenda; PROACTIVE valida origem e agenda e força TEXT. */
    private fun kindFields(user: UserPrincipal, request: AgentRequest, current: AgentEntity?): KindFields {
        if (request.kind == AgentKind.PER_CALL) {
            return KindFields(
                request.outputType, request.outputLabels?.ifBlank { null }, request.outputSchema?.ifBlank { null },
                request.visibility, null, null, null,
            )
        }
        val sourceId = request.sourceAgentId ?: badRequest("Agente proativo exige agente de origem")
        if (sourceId == current?.id) badRequest("Agente proativo nao pode ser origem de si mesmo")
        // Desativar é sempre permitido, mesmo se a origem já não existir ou não for mais visível.
        if (request.active || sourceId != current?.sourceAgentId) validateSource(user, request, sourceId)
        val hours = request.scheduleHours.orEmpty().distinct().sorted()
        val days = request.scheduleDays.orEmpty().distinct().sorted()
        if (hours.isEmpty() || hours.any { it !in 1..23 }) badRequest("scheduleHours deve ter horas entre 1 e 23")
        if (days.isEmpty() || days.any { it !in 1..7 }) badRequest("scheduleDays deve ter dias entre 1 e 7")
        return KindFields(
            OutputType.TEXT, null, null, request.visibility, sourceId,
            hours.joinToString(","), days.joinToString(","),
        )
    }

    private fun validateSource(user: UserPrincipal, request: AgentRequest, sourceId: Long) {
        val source = repository.findByIdVisibleTo(sourceId, user.companyId) ?: badRequest("Agente de origem nao encontrado")
        if (source.kind != AgentKind.PER_CALL) badRequest("Agente de origem deve ser por chamada")
        if (request.visibility == AgentVisibility.PUBLIC && source.ownerCompanyId != null && source.visibility != AgentVisibility.PUBLIC) {
            badRequest("Agente proativo publico exige agente de origem publico ou da plataforma")
        }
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
        builtIn = BuiltInAgents.contains(id),
        editable = if (ownerCompanyId == null) user.editsPlatform() else ownerCompanyId == user.companyId,
        autoEnabled = autoDirection != null,
        autoDirection = autoDirection,
        kind = kind,
        sourceAgentId = sourceAgentId,
        scheduleHours = csvInts(scheduleHours),
        scheduleDays = csvInts(scheduleDays),
    )

    private fun csvInts(csv: String?): List<Int> =
        csv.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }

    private fun UserPrincipal.isSaasAdmin() = "ROLE_SAAS_ADMIN" in roles
    private fun UserPrincipal.editsPlatform() = isSaasAdmin() || "ROLE_SAAS_SUPPORT" in roles
    private fun UserPrincipal.isAdmin() = roles.any { it in ADMIN_ROLES }

    private fun notFound(): Nothing = throw ResponseStatusException(HttpStatus.NOT_FOUND, "Agente nao encontrado")
    private fun forbidden(message: String): Nothing = throw ResponseStatusException(HttpStatus.FORBIDDEN, message)
    private fun badRequest(message: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)

    private companion object {
        const val MAX_NAME = 255
        const val IA_MODULE = "IA"
        const val MAX_DESCRIPTION = 1000
        val JSON = JsonMapper.builder().build()
    }
}

private val ADMIN_ROLES = setOf("ROLE_COMPANY_ADMIN", "ROLE_SAAS_SUPPORT", "ROLE_SAAS_ADMIN")
