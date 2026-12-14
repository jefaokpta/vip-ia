package br.com.vipsolutions.vipia.transcription.turn

import org.slf4j.LoggerFactory

/** Agrupa palavras neutras em turnos de fala. */
object TurnBuilder {

    /** Pausa máxima (em segundos) entre palavras do mesmo falante dentro de um turno. */
    const val MAX_GAP_SECONDS = 1.5

    private val logger = LoggerFactory.getLogger(TurnBuilder::class.java)

    private class Acumulador(val speaker: Int, val start: Double, var end: Double, val content: StringBuilder)

    fun build(words: List<Word>): List<Turn> {
        val turns = mutableListOf<Turn>()
        var atual: Acumulador? = null
        var pendente: String? = null
        var teveFalanteNulo = false

        fun fechar() {
            atual?.let { turns += Turn(it.speaker, it.start, it.end, it.content.toString().trim()) }
            atual = null
        }

        for (word in words) {
            when (word.type) {
                WordType.AUDIO_EVENT -> continue
                WordType.SPACING -> pendente = word.text
                WordType.WORD -> {
                    val start = word.start ?: continue
                    val end = word.end ?: continue
                    if (word.speaker == null) teveFalanteNulo = true
                    val speaker = word.speaker ?: 0
                    val corrente = atual
                    if (corrente == null || speaker != corrente.speaker || start - corrente.end > MAX_GAP_SECONDS) {
                        fechar()
                        atual = Acumulador(speaker, start, end, StringBuilder(word.text))
                    } else {
                        corrente.content.append(pendente ?: "").append(word.text)
                        corrente.end = end
                    }
                    pendente = null
                }
            }
        }
        fechar()

        if (teveFalanteNulo) logger.warn("palavra sem speaker_id; atribuida ao falante 0")
        return turns
    }
}
