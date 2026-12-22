package br.com.vipsolutions.vipia.search

import br.com.vipsolutions.vipia.agent.speaker.speakerLabel
import br.com.vipsolutions.vipia.transcription.turn.Turn

/** Trecho da conversa que recebe um embedding: falas seguidas no formato "Locutor: texto", uma por linha. */
data class Chunk(val index: Int, val startSecond: Double, val text: String)

/**
 * Divide a conversa em trechos de falas inteiras até [targetChars]. A última fala de um trecho se repete no início do
 * seguinte quando é curta (menos da metade do alvo), para uma frase na fronteira não perder o contexto. Uma fala maior
 * que [maxChars] vira trechos sozinha, cortada no máximo.
 */
class ChunkSplitter(private val targetChars: Int, private val maxChars: Int) {

    private data class Line(val startSecond: Double, val text: String)

    fun split(turns: List<Turn>, names: Map<Int, String>): List<Chunk> {
        val lines = turns.flatMap { turn ->
            val prefix = "${names[turn.speaker] ?: speakerLabel(turn.speaker)}: "
            val line = prefix + turn.content.trim()
            if (line.length <= maxChars) listOf(Line(turn.startSeconds, line))
            else turn.content.trim().chunked(maxChars - prefix.length).map { Line(turn.startSeconds, prefix + it) }
        }
        val chunks = mutableListOf<Chunk>()
        var current = mutableListOf<Line>()
        var hasNew = false
        fun emit() {
            if (hasNew) chunks += Chunk(chunks.size, current.first().startSecond, current.joinToString("\n") { it.text })
            val last = current.lastOrNull()
            current = if (last != null && last.text.length < targetChars / 2) mutableListOf(last) else mutableListOf()
            hasNew = false
        }
        for (line in lines) {
            if (current.isNotEmpty() && length(current) + 1 + line.text.length > maxChars) emit()
            // a fala repetida do trecho anterior não pode estourar o máximo
            if (current.isNotEmpty() && length(current) + 1 + line.text.length > maxChars) current.clear()
            current += line
            hasNew = true
            if (length(current) >= targetChars) emit()
        }
        emit()
        return chunks
    }

    private fun length(lines: List<Line>) = lines.sumOf { it.text.length } + (lines.size - 1).coerceAtLeast(0)
}
