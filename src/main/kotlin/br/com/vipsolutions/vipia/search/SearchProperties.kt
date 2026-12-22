package br.com.vipsolutions.vipia.search

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** Busca semântica: fila de embeddings e divisão das conversas em trechos. */
@ConfigurationProperties(prefix = "vip-ia.search")
data class SearchProperties(
    /** Intervalo entre varreduras da fila de embeddings. */
    val pollInterval: Duration = Duration.ofSeconds(10),
    /** Máximo de itens buscados por varredura. */
    val batchSize: Int = 20,
    /** Máximo de chamadas simultâneas ao OpenRouter. */
    val maxConcurrency: Int = 4,
    /** Tentativas antes de FAILED. Com base de 5 min: esperas de 5, 10, 20 e 40 min (~75 min no total). */
    val maxAttempts: Int = 5,
    /** Base do backoff exponencial: base * 2^(tentativas-1). */
    val retryBaseDelay: Duration = Duration.ofMinutes(5),
    /** Item em PROCESSING sem atualização há mais que isso volta para RETRY. */
    val stuckTimeout: Duration = Duration.ofMinutes(5),
    /** Timeout HTTP da chamada de embeddings. */
    val httpTimeout: Duration = Duration.ofSeconds(10),
    /** Tamanho alvo de um trecho, em caracteres (falas inteiras). */
    val chunkTargetChars: Int = 1200,
    /** Tamanho máximo de um trecho; uma fala maior que isso é cortada. */
    val chunkMaxChars: Int = 2000,
    /** Teto de memória do cache de vetores por (empresa, modelo, dia). */
    val cacheMaxBytes: Long = 1_073_741_824,
    /** Dia sem uso há mais que isso sai do cache. */
    val cacheIdleTtl: Duration = Duration.ofMinutes(30),
    /** Buscas simultâneas por instância. */
    val maxConcurrentSearches: Int = 2,
    /** Espera por uma vaga de busca antes de responder 429. */
    val searchQueueWait: Duration = Duration.ofSeconds(2),
    /** Tempo máximo de varredura; passou disso, devolve o que achou com `truncated`. */
    val searchTimeout: Duration = Duration.ofSeconds(15),
    /** Trechos mantidos no heap durante a varredura. */
    val topKChunks: Int = 2000,
    /** Validade do embedding da consulta em memória (o texto não é gravado em lugar nenhum). */
    val queryCacheTtl: Duration = Duration.ofMinutes(10),
    /**
     * Instrução posta antes do texto buscado (`Instruct: ...\nQuery:...`), como o Qwen3-Embedding recomenda para
     * consultas; os trechos vão sem instrução. Vazia, envia só o texto.
     */
    val queryInstruction: String = "Given a search query about a phone call, retrieve the conversation excerpts that match it",
)
