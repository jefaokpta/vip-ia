package br.com.vipsolutions.vipia.alert

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

/** Envia alertas operacionais para um chat do Telegram (`sendMessage`). Nunca lança: falha vira log. */
@Component
class TelegramNotifier internal constructor(
    private val properties: TelegramProperties,
    builder: RestClient.Builder,
) {
    /** O contexto tem vários RestClient.Builder com chaves de outros provedores: este usa um próprio. */
    @Autowired
    constructor(properties: TelegramProperties) : this(properties, defaultBuilder())

    private val log = LoggerFactory.getLogger(javaClass)
    private val client = builder.clone().baseUrl(properties.baseUrl).build()

    /** true quando o Telegram aceitou a mensagem; false quando desligado ou em falha. */
    fun send(text: String): Boolean {
        if (!properties.enabled) return false
        return try {
            client.post()
                .uri("/bot${properties.botToken}/sendMessage") // ":" do token não pode virar %3A
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("chat_id" to properties.chatId, "text" to text))
                .retrieve()
                .toBodilessEntity()
            true
        } catch (e: Exception) {
            // a mensagem de erro pode conter a URL com o token: não logar e.message
            log.warn("Falha ao enviar alerta para o Telegram: {}", e.javaClass.simpleName)
            false
        }
    }

    private companion object {
        fun defaultBuilder(): RestClient.Builder {
            val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
            return RestClient.builder()
                .requestFactory(JdkClientHttpRequestFactory(http).apply { setReadTimeout(Duration.ofSeconds(10)) })
        }
    }
}
