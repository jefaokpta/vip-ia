package br.com.vipsolutions.vipia.elevenlabs

import br.com.vipsolutions.vipia.transcription.turn.Word
import br.com.vipsolutions.vipia.transcription.turn.WordType
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@JsonIgnoreProperties(ignoreUnknown = true)
data class ElevenLabsResponse(
    @param:JsonProperty("language_code") val languageCode: String,
    val text: String,
    val words: List<ElevenLabsWord>,
    @param:JsonProperty("transcription_id") val transcriptionId: String? = null,
    @param:JsonProperty("audio_duration_secs") val audioDurationSecs: Double? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ElevenLabsWord(
    val text: String,
    val type: String,
    val start: Double? = null,
    val end: Double? = null,
    @param:JsonProperty("speaker_id") val speakerId: String? = null,
)

/** Lê o JSON do Scribe (ElevenLabs) e o converte em [Word] neutras. */
@Component
class ElevenLabsWords(private val mapper: ObjectMapper) {

    fun readResponse(json: String): ElevenLabsResponse =
        try {
            mapper.readValue(json, ElevenLabsResponse::class.java)
        } catch (e: Exception) {
            throw IllegalStateException("raw_response invalido: ${e.message}", e)
        }

    fun parse(json: String): List<Word> = readResponse(json).words.map { it.toWord() }

    private fun ElevenLabsWord.toWord() = Word(
        speaker = speakerId?.let { SPEAKER_REGEX.matchEntire(it)?.groupValues?.get(1)?.toInt() },
        start = start,
        end = end,
        text = text,
        type = when (type.uppercase()) {
            "WORD" -> WordType.WORD
            "SPACING" -> WordType.SPACING
            else -> WordType.AUDIO_EVENT // tipo desconhecido é ignorado na montagem dos turnos
        },
    )

    private companion object {
        val SPEAKER_REGEX = Regex("""speaker_(\d+)""")
    }
}
