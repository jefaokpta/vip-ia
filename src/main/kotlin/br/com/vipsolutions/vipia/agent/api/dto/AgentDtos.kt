package br.com.vipsolutions.vipia.agent.api.dto

/** Modelo do OpenRouter na ordem de tentativa (`priority` 1 primeiro). */
data class LlmModelResponse(val model: String, val priority: Int, val active: Boolean)

/** Item da lista que substitui os modelos da plataforma; a posição na lista define a prioridade. */
data class LlmModelRequest(val model: String)
