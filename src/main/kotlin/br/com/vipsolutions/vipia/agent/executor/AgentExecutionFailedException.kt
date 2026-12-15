package br.com.vipsolutions.vipia.agent.executor

class AgentExecutionFailedException(message: String, val retryable: Boolean) : RuntimeException(message)
