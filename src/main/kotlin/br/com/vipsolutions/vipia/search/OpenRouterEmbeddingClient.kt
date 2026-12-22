package br.com.vipsolutions.vipia.search

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import tools.jackson.databind.ObjectMapper
import java.math.BigDecimal

@JsonIgnoreProperties(ignoreUnknown = true)
private data class EmbeddingsResponse(val data: List<EmbeddingItem> = emptyList(), val usage: EmbeddingUsage? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class EmbeddingItem(val index: Int = 0, val embedding: List<Float> = emptyList())

@JsonIgnoreProperties(ignoreUnknown = true)
private data class EmbeddingUsage(@JsonProperty("prompt_tokens") val promptTokens: Int? = null, val cost: BigDecimal? = null)

/** `POST /embeddings` do OpenRouter (formato da API da OpenAI), com a mesma chave e base-url dos agentes. */
@Component
class OpenRouterEmbeddingClient(
    @Qualifier("openRouterEmbeddingRestClientBuilder") builder: RestClient.Builder,
    private val mapper: ObjectMapper,
) : EmbeddingClient {

    private val client: RestClient = builder.build()

    override fun embed(texts: List<String>, model: String, dims: Int): EmbeddingResult {
        val body = try {
            client.post()
                .uri("/embeddings")
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("model" to model, "input" to texts, "dimensions" to dims, "encoding_format" to "float"))
                .retrieve()
                .body(String::class.java)
        } catch (e: RestClientResponseException) {
            val status = e.statusCode.value()
            throw EmbeddingFailedException(
                "OpenRouter embeddings HTTP $status: ${e.responseBodyAsString.take(300)}",
                retryable = status == 429 || status == 408 || status >= 500, cause = e,
            )
        } catch (e: ResourceAccessException) {
            throw EmbeddingFailedException("Falha de comunicacao com o OpenRouter: ${e.message}", true, e)
        } ?: throw EmbeddingFailedException("OpenRouter respondeu sem corpo", true)

        val response = try {
            mapper.readValue(body, EmbeddingsResponse::class.java)
        } catch (e: Exception) {
            throw EmbeddingFailedException("Resposta de embeddings invalida: ${e.message}", false, e)
        }
        val vectors = response.data.sortedBy { it.index }.map { it.embedding.toFloatArray() }
        if (vectors.size != texts.size) {
            throw EmbeddingFailedException("Esperados ${texts.size} vetores, vieram ${vectors.size}", false)
        }
        vectors.firstOrNull { it.size != dims }?.let {
            throw EmbeddingFailedException("Modelo $model devolveu ${it.size} dimensoes, configurado $dims", false)
        }
        return EmbeddingResult(vectors, response.usage?.promptTokens, response.usage?.cost)
    }
}
