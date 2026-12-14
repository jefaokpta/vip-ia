package br.com.vipsolutions.vipia.support

import br.com.vipsolutions.vipia.support.Fixtures.elevenLabsJson
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionProvider
import br.com.vipsolutions.vipia.transcription.provider.TranscriptionResult

class FakeTranscriptionProvider : TranscriptionProvider {

    var result: TranscriptionResult = sampleResult()
    var error: Throwable? = null
    var calls = 0

    override fun transcribe(audio: ByteArray): TranscriptionResult {
        calls++
        error?.let { throw it }
        return result
    }

    companion object {
        fun sampleResult() = TranscriptionResult(
            transcript = "Olá, bom dia. Bom dia. (risos) Pode falar.",
            audioSeconds = 42.5,
            language = "por",
            model = "scribe_v3",
            providerTranscriptionId = "tr-fake",
            rawResponse = elevenLabsJson("response-two-speakers.json"),
        )
    }
}
