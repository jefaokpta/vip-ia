package br.com.vipsolutions.vipia.search

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient

@Configuration
class SearchConfig(private val properties: SearchProperties) {

    /** Builder próprio (com qualifier) para não vazar a chave do OpenRouter para outros clientes HTTP. */
    @Bean
    fun openRouterEmbeddingRestClientBuilder(
        @Value("\${spring.ai.openai.base-url}") baseUrl: String,
        @Value("\${spring.ai.openai.api-key}") apiKey: String,
    ): RestClient.Builder {
        val httpClient = HttpClient.newBuilder().connectTimeout(properties.httpTimeout).build()
        val requestFactory = JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(properties.httpTimeout) }
        return RestClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader("Authorization", "Bearer $apiKey")
            .requestFactory(requestFactory)
    }
}
