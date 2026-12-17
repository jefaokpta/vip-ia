package br.com.vipsolutions.vipia.agent.executor

import com.openai.errors.OpenAIIoException
import com.openai.errors.OpenAIServiceException
import org.slf4j.LoggerFactory
import org.springframework.ai.chat.messages.SystemMessage
import org.springframework.ai.chat.messages.UserMessage
import org.springframework.ai.chat.model.ChatModel
import br.com.vipsolutions.vipia.agent.LlmPriceLimit
import org.springframework.ai.chat.prompt.Prompt
import org.springframework.ai.openai.OpenAiChatOptions
import org.springframework.stereotype.Component
import java.io.IOException
import java.util.concurrent.TimeoutException

/**
 * Executa um agente no OpenRouter tentando os modelos na ordem da lista (fallback).
 *
 * Ordem das mensagens: system prompt da plataforma, transcrição, prompt do agente. O prefixo (plataforma + transcrição)
 * é igual para todos os agentes da mesma chamada, o que permite ao OpenRouter reaproveitar o prompt cache.
 */
@Component
class AgentExecutor(private val chatModel: ChatModel) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun execute(priceLimit: LlmPriceLimit, platformPrompt: String, transcript: String, agentPrompt: String?, models: List<String>): AgentExecutionResult {
        if (models.isEmpty()) throw AgentExecutionFailedException("Nenhum modelo LLM ativo", retryable = true)
        val extraBody = providerExtraBody(priceLimit)
        val messages = listOfNotNull(
            platformPrompt.takeIf { it.isNotBlank() }?.let { SystemMessage(it) },
            UserMessage(transcript),
            agentPrompt?.let { UserMessage(it) },
        )

        val errors = mutableListOf<String>()
        var anyRetryable = false
        for (model in models) {
            try {
                val response = chatModel.call(
                    Prompt(
                        messages,
                        OpenAiChatOptions.builder().model(model).apply { if (extraBody != null) extraBody(extraBody) }.build(),
                    )
                )
                val text = response.result?.output?.text
                if (text.isNullOrBlank()) {
                    anyRetryable = true
                    errors += "$model: resposta vazia"
                    log.warn("Modelo {} devolveu resposta vazia", model)
                    continue
                }
                val usage = response.metadata.usage
                return AgentExecutionResult(
                    text = text,
                    model = model,
                    inputTokens = usage.promptTokens,
                    outputTokens = usage.completionTokens,
                    cost = OpenRouterCost.from(response),
                )
            } catch (e: Exception) {
                val retryable = isRetryable(e)
                anyRetryable = anyRetryable || retryable
                errors += "$model: ${e.message ?: e.javaClass.simpleName}"
                log.warn("Falha no modelo {} (retentavel={}): {}", model, retryable, e.message)
            }
        }
        throw AgentExecutionFailedException(errors.joinToString("; "), anyRetryable)
    }

    /**
     * `provider.max_price` do OpenRouter: só aceita provedores até esse preço (US$/milhão de tokens). Sem provedor
     * dentro do limite o OpenRouter recusa o pedido e o fallback passa para o próximo modelo.
     */
    private fun providerExtraBody(limit: LlmPriceLimit): Map<String, Any>? {
        val maxPrice = buildMap {
            limit.maxPromptPrice?.let { put("prompt", it) }
            limit.maxCompletionPrice?.let { put("completion", it) }
        }
        return if (maxPrice.isEmpty()) null else mapOf("provider" to mapOf("max_price" to maxPrice))
    }

    private fun isRetryable(e: Throwable): Boolean {
        generateSequence(e) { it.cause }.forEach {
            when (it) {
                is OpenAIServiceException -> return it.statusCode() == 429 || it.statusCode() >= 500
                is OpenAIIoException, is IOException, is TimeoutException -> return true
            }
        }
        return true // erro desconhecido (sem status HTTP): tratamos como transitório
    }
}
