package br.com.vipsolutions.vipia.search.api

import br.com.vipsolutions.vipia.search.EmbeddingConfig
import br.com.vipsolutions.vipia.search.EmbeddingConfigRepository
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

data class EmbeddingConfigDto(
    val model: String?,
    val dims: Int,
    val bandHigh: BigDecimal,
    val bandMedium: BigDecimal,
    val bandLow: BigDecimal,
    /** Obrigatório para trocar modelo ou dimensões: os trechos já gravados deixam de ser buscados. */
    val confirmModelChange: Boolean = false,
)

/** Modelo de embedding da plataforma (um só, sem reserva) e cortes das faixas da busca. Sem modelo, a busca fica desligada. */
@RestController
@RequestMapping("/internal/embedding-config")
@PreAuthorize("hasAnyAuthority('ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')")
class EmbeddingConfigController(
    private val repository: EmbeddingConfigRepository,
    private val clock: Clock,
) {

    @GetMapping
    fun get(): EmbeddingConfigDto = repository.current().toDto()

    @PutMapping
    fun replace(@RequestBody request: EmbeddingConfigDto): EmbeddingConfigDto {
        val model = request.model?.trim()?.takeIf { it.isNotEmpty() }
        if (model != null && model.length > 100) badRequest("model aceita no maximo 100 caracteres")
        if (request.dims !in 256..1536) badRequest("dims deve estar entre 256 e 1536")
        val bands = listOf(request.bandLow, request.bandMedium, request.bandHigh)
        if (bands.any { it <= BigDecimal.ZERO || it > BigDecimal.ONE }) badRequest("Faixas devem estar entre 0 e 1")
        if (!(request.bandLow < request.bandMedium && request.bandMedium < request.bandHigh)) {
            badRequest("Faixas devem crescer de bandLow para bandHigh")
        }
        val current = repository.current()
        val changesVectors = current.model != null && model != null && (model != current.model || request.dims != current.dims)
        if (changesVectors && !request.confirmModelChange) {
            throw ResponseStatusException(
                HttpStatus.CONFLICT,
                "Trocar modelo ou dimensoes tira da busca as chamadas ja processadas; confirme com confirmModelChange",
            )
        }
        val config = EmbeddingConfig(model, request.dims, request.bandHigh, request.bandMedium, request.bandLow)
        repository.save(config, clock.instant())
        return config.toDto()
    }

    private fun badRequest(message: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)

    private fun EmbeddingConfig.toDto() = EmbeddingConfigDto(model, dims, bandHigh, bandMedium, bandLow)
}
