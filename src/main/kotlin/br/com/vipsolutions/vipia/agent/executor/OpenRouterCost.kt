package br.com.vipsolutions.vipia.agent.executor

import com.openai.models.completions.CompletionUsage
import org.springframework.ai.chat.model.ChatResponse
import java.math.BigDecimal

/** Lê o `usage.cost` (USD) que o OpenRouter devolve como campo extra do uso nativo do SDK OpenAI. */
object OpenRouterCost {
    fun from(response: ChatResponse): BigDecimal? {
        val usage = response.metadata.usage.nativeUsage as? CompletionUsage ?: return null
        val value = usage._additionalProperties()["cost"] ?: return null
        value.asNumber().orElse(null)?.let { return BigDecimal(it.toString()) }
        return value.asString().orElse(null)?.toBigDecimalOrNull()
    }
}
