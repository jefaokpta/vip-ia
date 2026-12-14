package br.com.vipsolutions.vipia.transcription.turn

/** Tipo de um item devolvido pelo provedor de transcrição. */
enum class WordType { WORD, SPACING, AUDIO_EVENT }

/** Palavra neutra (independente de provedor); tempos em segundos. */
data class Word(
    val speaker: Int?,
    val start: Double?,
    val end: Double?,
    val text: String,
    val type: WordType,
)
