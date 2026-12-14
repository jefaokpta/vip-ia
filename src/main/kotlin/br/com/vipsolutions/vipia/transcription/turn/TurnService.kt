package br.com.vipsolutions.vipia.transcription.turn

import br.com.vipsolutions.vipia.elevenlabs.ElevenLabsWords
import br.com.vipsolutions.vipia.transcription.TranscriptionRepository
import org.springframework.stereotype.Service

/** Monta os turnos de fala na leitura, a partir do JSON bruto gravado na conclusão. */
@Service
class TurnService(
    private val repository: TranscriptionRepository,
    private val words: ElevenLabsWords,
) {

    /** Sem `raw_response` (ainda não concluída) devolve lista vazia; JSON inválido lança IllegalStateException. */
    fun turnsOf(transcriptionId: Long): List<Turn> {
        val raw = repository.findRawResponse(transcriptionId) ?: return emptyList()
        return TurnBuilder.build(words.parse(raw))
    }
}
