package br.com.vipsolutions.vipia.agent.speaker

/** Estado da identificação dos locutores de uma transcrição; nulo no banco = ainda não tentada. */
enum class SpeakerStatus { PROCESSING, DONE, FAILED }
