package br.com.vipsolutions.vipia.agent.executor

import java.math.BigDecimal

data class AgentExecutionResult(
    val text: String,
    val model: String,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val cost: BigDecimal?,
)
