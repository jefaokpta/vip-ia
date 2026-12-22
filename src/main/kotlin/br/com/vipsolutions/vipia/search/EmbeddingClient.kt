package br.com.vipsolutions.vipia.search

import java.math.BigDecimal

/** Vetores na mesma ordem dos textos enviados; tokens e custo (USD) como o provedor informar. */
class EmbeddingResult(val vectors: List<FloatArray>, val inputTokens: Int?, val cost: BigDecimal?)

class EmbeddingFailedException(message: String, val retryable: Boolean, cause: Throwable? = null) :
    RuntimeException(message, cause)

/** Gera embeddings com o modelo e o número de dimensões pedidos. */
interface EmbeddingClient {
    fun embed(texts: List<String>, model: String, dims: Int): EmbeddingResult
}
