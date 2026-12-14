package br.com.vipsolutions.vipia.transcription.turn

/** Turno de fala: trecho contíguo de um mesmo falante. */
data class Turn(
    val speaker: Int,
    val startSeconds: Double,
    val endSeconds: Double,
    val content: String,
)
