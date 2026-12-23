package br.com.vipsolutions.vipia.alert

import org.springframework.boot.context.properties.ConfigurationProperties

/** Alertas via bot do Telegram. Sem [botToken] ou [chatId] o envio é desligado (só log). */
@ConfigurationProperties(prefix = "telegram")
data class TelegramProperties(
    val botToken: String = "",
    val chatId: String = "",
    val baseUrl: String = "https://api.telegram.org",
) {
    val enabled: Boolean get() = botToken.isNotBlank() && chatId.isNotBlank()
}
