package br.com.vipsolutions.vipia.auth

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig(private val filterToken: FilterToken) {

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain = http
        .csrf { it.disable() }
        .cors { }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests {
            it.requestMatchers("/actuator/health", "/actuator/prometheus", "/error").permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .anyRequest().authenticated()
        }
        .exceptionHandling { it.authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)) }
        .addFilterBefore(filterToken, UsernamePasswordAuthenticationFilter::class.java)
        .build()

    /** CORS só para a API usada pelo frontend (inclui as telas SAAS de IA em /internal); actuator fica de fora. */
    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val config = CorsConfiguration().apply {
            allowedOrigins = listOf("*")
            allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "OPTIONS")
            allowedHeaders = listOf("*")
        }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/transcriptions/**", config)
            registerCorsConfiguration("/agents/**", config)
            registerCorsConfiguration("/internal/platform-prompt", config)
            registerCorsConfiguration("/internal/platform-prompt/proactive", config)
            registerCorsConfiguration("/internal/platform-prompt/speakers", config)
            registerCorsConfiguration("/proactive-runs/latest", config)
            registerCorsConfiguration("/proactive-runs/daily", config)
            registerCorsConfiguration("/internal/llm-models", config)
            registerCorsConfiguration("/internal/llm-price-limit", config)
            registerCorsConfiguration("/internal/embedding-config", config)
            registerCorsConfiguration("/search", config)
            registerCorsConfiguration("/internal/usage/totals", config)
            registerCorsConfiguration("/internal/usage/credits", config)
            registerCorsConfiguration("/search/status", config)
        }
    }
}
