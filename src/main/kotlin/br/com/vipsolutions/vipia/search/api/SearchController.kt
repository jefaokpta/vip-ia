package br.com.vipsolutions.vipia.search.api

import br.com.vipsolutions.vipia.agent.api.AGENT_READER
import br.com.vipsolutions.vipia.auth.UserPrincipal
import br.com.vipsolutions.vipia.search.SearchOutcome
import br.com.vipsolutions.vipia.search.SearchService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

/** Período em datas de Brasília, inclusivo. */
data class SearchRequest(val query: String, val from: LocalDate, val to: LocalDate, val limit: Int? = null)

data class SearchStatus(val enabled: Boolean)

/** Busca semântica nas conversas das chamadas da empresa do token. */
@RestController
@RequestMapping("/search")
class SearchController(private val service: SearchService) {

    @PostMapping
    @PreAuthorize(AGENT_READER)
    fun search(@AuthenticationPrincipal user: UserPrincipal, @RequestBody request: SearchRequest): SearchOutcome =
        service.search(user.companyId, request.query, request.from, request.to, request.limit)

    @GetMapping("/status")
    @PreAuthorize(AGENT_READER)
    fun status(): SearchStatus = SearchStatus(service.isEnabled())
}
