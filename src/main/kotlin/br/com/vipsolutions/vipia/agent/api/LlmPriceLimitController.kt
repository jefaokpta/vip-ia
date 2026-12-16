package br.com.vipsolutions.vipia.agent.api

import br.com.vipsolutions.vipia.agent.LlmPriceLimit
import br.com.vipsolutions.vipia.agent.LlmPriceLimitRepository
import br.com.vipsolutions.vipia.agent.api.dto.LlmPriceLimitDto
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant

/** Teto de preço por provedor enviado ao OpenRouter (`provider.max_price`) em todas as execuções de agentes. */
@RestController
@RequestMapping("/internal/llm-price-limit")
@PreAuthorize("hasAnyAuthority('ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')")
class LlmPriceLimitController(
    private val repository: LlmPriceLimitRepository,
    private val clock: Clock,
) {

    @GetMapping
    fun get(): LlmPriceLimitDto = repository.current().toDto()

    @PutMapping
    fun replace(@RequestBody request: LlmPriceLimitDto): LlmPriceLimitDto {
        validate("maxPromptPrice", request.maxPromptPrice)
        validate("maxCompletionPrice", request.maxCompletionPrice)
        val limit = LlmPriceLimit(request.maxPromptPrice, request.maxCompletionPrice)
        repository.save(limit, Instant.now(clock))
        return limit.toDto()
    }

    private fun validate(field: String, value: BigDecimal?) {
        if (value == null) return
        if (value.signum() < 0) badRequest("$field nao pode ser negativo")
        if (value.stripTrailingZeros().scale() > MAX_SCALE) badRequest("$field aceita no maximo $MAX_SCALE casas decimais")
        if (value >= MAX_VALUE) badRequest("$field deve ser menor que $MAX_VALUE")
    }

    private fun badRequest(message: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)

    private fun LlmPriceLimit.toDto() = LlmPriceLimitDto(maxPromptPrice, maxCompletionPrice)

    private companion object {
        const val MAX_SCALE = 4
        /** Cabe em DECIMAL(10,4). */
        val MAX_VALUE = BigDecimal("1000000")
    }
}
