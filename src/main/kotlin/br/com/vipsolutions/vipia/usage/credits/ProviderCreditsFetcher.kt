package br.com.vipsolutions.vipia.usage.credits

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import tools.jackson.databind.ObjectMapper
import java.math.BigDecimal
import java.time.Instant

class CreditsUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Saldo da conta OpenRouter (comprado − gasto) e, se a chave tiver limite próprio, quanto resta dele. */
data class OpenRouterCredits(
    val totalCredits: BigDecimal,
    val balance: BigDecimal,
    val keyRemaining: BigDecimal?,
    val keyLimit: BigDecimal?,
)

/** Créditos restantes do ciclo da assinatura ElevenLabs. */
data class ElevenLabsCredits(val remaining: BigDecimal, val limit: BigDecimal, val resetsAt: Instant?)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class OrCreditsResponse(val data: OrCreditsData? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class OrCreditsData(
    @JsonProperty("total_credits") val totalCredits: BigDecimal? = null,
    @JsonProperty("total_usage") val totalUsage: BigDecimal? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class OrKeyResponse(val data: OrKeyData? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class OrKeyData(
    val limit: BigDecimal? = null,
    @JsonProperty("limit_remaining") val limitRemaining: BigDecimal? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class ElSubscription(
    @JsonProperty("character_count") val characterCount: Long? = null,
    @JsonProperty("character_limit") val characterLimit: Long? = null,
    @JsonProperty("next_character_count_reset_unix") val resetUnix: Long? = null,
)

/**
 * Consulta os créditos nas APIs dos provedores, com as mesmas chaves usadas no processamento.
 * OpenRouter: `GET /credits` (conta) e `GET /key` (limite da chave). ElevenLabs: `GET /v1/user/subscription`,
 * que exige a permissão `user_read` na chave.
 */
@Component
class ProviderCreditsFetcher(
    @Qualifier("openRouterEmbeddingRestClientBuilder") openRouterBuilder: RestClient.Builder,
    @Qualifier("elevenLabsRestClientBuilder") elevenLabsBuilder: RestClient.Builder,
    private val mapper: ObjectMapper,
) {
    private val openRouter = openRouterBuilder.build()
    private val elevenLabs = elevenLabsBuilder.build()

    fun openRouter(): OpenRouterCredits {
        val credits = get(openRouter, "/credits", OrCreditsResponse::class.java).data
            ?: throw CreditsUnavailableException("Resposta de créditos sem dados")
        val total = credits.totalCredits ?: BigDecimal.ZERO
        val key = get(openRouter, "/key", OrKeyResponse::class.java).data
        return OpenRouterCredits(total, total - (credits.totalUsage ?: BigDecimal.ZERO), key?.limitRemaining, key?.limit)
    }

    fun elevenLabs(): ElevenLabsCredits {
        val sub = get(elevenLabs, "/v1/user/subscription", ElSubscription::class.java)
        val limit = sub.characterLimit ?: throw CreditsUnavailableException("Assinatura sem limite de créditos")
        return ElevenLabsCredits(
            BigDecimal(limit - (sub.characterCount ?: 0)),
            BigDecimal(limit),
            sub.resetUnix?.let(Instant::ofEpochSecond),
        )
    }

    private fun <T : Any> get(client: RestClient, uri: String, type: Class<T>): T {
        val body = try {
            client.get().uri(uri).retrieve().body(String::class.java)
        } catch (e: RestClientResponseException) {
            throw CreditsUnavailableException("HTTP ${e.statusCode.value()}: ${errorMessage(e.responseBodyAsString)}", e)
        } catch (e: RestClientException) {
            throw CreditsUnavailableException("Falha de comunicação: ${e.message}", e)
        } ?: throw CreditsUnavailableException("Resposta sem corpo")
        return try {
            mapper.readValue(body, type)
        } catch (e: Exception) {
            throw CreditsUnavailableException("Resposta inválida: ${e.message}", e)
        }
    }

    /** Mensagem legível do erro: `detail.message` (ElevenLabs), `error.message` (OpenRouter) ou o corpo cortado. */
    private fun errorMessage(body: String): String = try {
        val node = mapper.readTree(body)
        listOf(node.path("detail").path("message"), node.path("error").path("message"))
            .firstOrNull { it.isString }?.asString() ?: body.take(200)
    } catch (_: Exception) {
        body.take(200)
    }
}
