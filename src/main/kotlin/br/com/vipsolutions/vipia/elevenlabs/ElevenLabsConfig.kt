package br.com.vipsolutions.vipia.elevenlabs

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

@Configuration
class ElevenLabsConfig(private val properties: ElevenLabsProperties) {

    /**
     * Builder já configurado para a ElevenLabs (baseUrl, header `xi-api-key` e read timeout).
     *
     * Atenção: o `RestClient.Builder` automático do Spring Boot é `@ConditionalOnMissingBean`,
     * então este bean o substitui em todo o contexto. Hoje ninguém mais o injeta, mas na v2
     * o Spring AI/OpenRouter receberia este builder já com o header da ElevenLabs (vazando a
     * chave para outro provedor). Por isso o provider deve injetá-lo com
     * `@Qualifier("elevenLabsRestClientBuilder")`.
     */
    @Bean
    fun elevenLabsRestClientBuilder(): RestClient.Builder {
        val requestFactory = JdkClientHttpRequestFactory(HttpClient.newHttpClient())
            .apply { setReadTimeout(Duration.ofSeconds(properties.timeoutSeconds.toLong())) }
        return RestClient.builder()
            .baseUrl(properties.baseUrl)
            .defaultHeader("xi-api-key", properties.apiKey)
            .requestFactory(requestFactory)
    }
}
