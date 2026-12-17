package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.PlatformPromptRepository
import br.com.vipsolutions.vipia.agent.api.dto.PlatformPromptDto
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Instant

/** System prompt global que antecede a transcrição em todos os agentes. Invisível para as empresas. */
@RestController
@RequestMapping("/internal/platform-prompt")
@PreAuthorize("hasAnyAuthority('ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')")
class PlatformPromptController(
    private val repository: PlatformPromptRepository,
    private val clock: Clock,
) {

    @GetMapping
    fun get(): PlatformPromptDto = PlatformPromptDto(repository.current())

    @PutMapping
    fun replace(@RequestBody request: PlatformPromptDto): PlatformPromptDto = save(request, PlatformPromptRepository.PER_CALL)

    /** System prompt dos agentes proativos (recebem respostas de outro agente, não transcrição). */
    @GetMapping("/proactive")
    fun getProactive(): PlatformPromptDto = PlatformPromptDto(repository.current(PlatformPromptRepository.PROACTIVE))

    @PutMapping("/proactive")
    fun replaceProactive(@RequestBody request: PlatformPromptDto): PlatformPromptDto =
        save(request, PlatformPromptRepository.PROACTIVE)

    /** Prompt de identificação dos nomes dos locutores (roda antes dos agentes por chamada). */
    @GetMapping("/speakers")
    fun getSpeakers(): PlatformPromptDto = PlatformPromptDto(repository.current(PlatformPromptRepository.SPEAKERS))

    @PutMapping("/speakers")
    fun replaceSpeakers(@RequestBody request: PlatformPromptDto): PlatformPromptDto =
        save(request, PlatformPromptRepository.SPEAKERS)

    private fun save(request: PlatformPromptDto, id: Int): PlatformPromptDto {
        val content = request.content.trim()
        if (content.length > MAX_LENGTH) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "content excede $MAX_LENGTH caracteres")
        }
        repository.save(content, Instant.now(clock), id)
        return PlatformPromptDto(content)
    }

    private companion object {
        const val MAX_LENGTH = 10_000
    }
}
