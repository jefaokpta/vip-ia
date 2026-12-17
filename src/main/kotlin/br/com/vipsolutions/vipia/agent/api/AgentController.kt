package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.api.dto.AgentRequest
import br.com.vipsolutions.vipia.agent.api.dto.AutoRequest
import br.com.vipsolutions.vipia.agent.api.dto.AgentResponse
import br.com.vipsolutions.vipia.auth.UserPrincipal
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

internal const val ADMIN = "hasAnyAuthority('ROLE_COMPANY_ADMIN','ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')"

/** Leitura: administradores, ou supervisor (papéis são cumulativos) com o módulo IA. */
internal const val AGENT_READER = "$ADMIN or (hasAuthority('ROLE_COMPANY_SUPERVISOR') and principal.modules.contains('IA'))"

@RestController
@RequestMapping("/agents")
class AgentController(private val service: AgentApiService) {

    @GetMapping
    @PreAuthorize(AGENT_READER)
    fun list(@AuthenticationPrincipal user: UserPrincipal): List<AgentResponse> = service.list(user)

    @GetMapping("/{id}")
    @PreAuthorize(AGENT_READER)
    fun get(@AuthenticationPrincipal user: UserPrincipal, @PathVariable id: Long): AgentResponse = service.get(user, id)

    @PostMapping
    @PreAuthorize(ADMIN)
    fun create(
        @AuthenticationPrincipal user: UserPrincipal,
        @RequestParam(defaultValue = "false") platform: Boolean,
        @RequestBody request: AgentRequest,
    ): AgentResponse = service.create(user, request, platform)

    @PutMapping("/{id}")
    @PreAuthorize(ADMIN)
    fun update(
        @AuthenticationPrincipal user: UserPrincipal,
        @PathVariable id: Long,
        @RequestBody request: AgentRequest,
    ): AgentResponse = service.update(user, id, request)

    @DeleteMapping("/{id}")
    @PreAuthorize(ADMIN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@AuthenticationPrincipal user: UserPrincipal, @PathVariable id: Long) = service.deactivate(user, id)

    @PutMapping("/{id}/auto")
    @PreAuthorize(ADMIN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun enableAuto(
        @AuthenticationPrincipal user: UserPrincipal,
        @PathVariable id: Long,
        @RequestBody(required = false) request: AutoRequest?,
    ) = service.enableAuto(user, id, (request ?: AutoRequest()).direction)

    @DeleteMapping("/{id}/auto")
    @PreAuthorize(ADMIN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun disableAuto(@AuthenticationPrincipal user: UserPrincipal, @PathVariable id: Long) = service.disableAuto(user, id)
}
