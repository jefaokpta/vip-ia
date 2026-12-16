package br.com.vipsolutions.vipia.agent.api.dto

import br.com.vipsolutions.vipia.agent.AgentVisibility
import br.com.vipsolutions.vipia.agent.CallDirection
import br.com.vipsolutions.vipia.agent.OutputType

/** Modelo do OpenRouter na ordem de tentativa (`priority` 1 primeiro). */
data class LlmModelResponse(val model: String, val priority: Int, val active: Boolean)

/** Item da lista que substitui os modelos da plataforma; a posição na lista define a prioridade. */
data class LlmModelRequest(val model: String)

/** Criação/edição de agente. Não há modelo nem custo: os modelos são globais da plataforma. */
data class AgentRequest(
    val name: String,
    val description: String? = null,
    val prompt: String,
    val outputType: OutputType = OutputType.TEXT,
    val outputLabels: String? = null,
    val outputSchema: String? = null,
    val visibility: AgentVisibility = AgentVisibility.PRIVATE,
    val active: Boolean = true,
)

/** `platform`: agente da plataforma; `editable`: o usuário pode editar/excluir; `autoEnabled`: ligado no automático da empresa;
 * `autoDirection`: em quais chamadas o automático roda (null quando desligado). */
data class AgentResponse(
    val id: Long,
    val name: String,
    val description: String?,
    val prompt: String,
    val outputType: OutputType,
    val outputLabels: String?,
    val outputSchema: String?,
    val visibility: AgentVisibility,
    val version: Int,
    val active: Boolean,
    val platform: Boolean,
    val editable: Boolean,
    val autoEnabled: Boolean,
    val autoDirection: CallDirection?,
)

/** System prompt da plataforma (só SAAS_SUPPORT+). Em branco desliga o prefixo. */
data class PlatformPromptDto(val content: String)

/** Preço máximo por provedor no OpenRouter (US$ por milhão de tokens); `null` remove o limite daquele lado. */
data class LlmPriceLimitDto(val maxPromptPrice: java.math.BigDecimal?, val maxCompletionPrice: java.math.BigDecimal?)

/** Corpo opcional de `PUT /agents/{id}/auto`; sem corpo vale BOTH. */
data class AutoRequest(val direction: CallDirection = CallDirection.BOTH)
