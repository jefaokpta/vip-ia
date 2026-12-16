package br.com.vipsolutions.vipia.agent

/** Em quais chamadas o automático de um agente roda, comparado com o `userfield` da chamada. */
enum class CallDirection {
    INBOUND,
    OUTBOUND,
    BOTH,
}
