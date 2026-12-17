package br.com.vipsolutions.vipia.agent.speaker

import tools.jackson.databind.json.JsonMapper

/** Lê a resposta do LLM de identificação: o primeiro objeto JSON {"0": "Nome", "1": null}. */
object SpeakerNamesParser {

    private const val MAX_NAME = 60
    private val json = JsonMapper.builder().build()

    /** Mapa locutor -> nome só com locutores existentes e nomes válidos; `null` quando não há JSON de objeto. */
    fun parse(text: String, speakers: Set<Int>): Map<Int, String>? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val node = try {
            json.readTree(text.substring(start, end + 1))
        } catch (_: Exception) {
            return null
        }
        if (!node.isObject) return null
        val names = mutableMapOf<Int, String>()
        for ((key, value) in node.properties()) {
            val speaker = key.trim().toIntOrNull() ?: continue
            if (speaker !in speakers || !value.isString) continue
            val name = value.asString().trim()
            if (name.isNotEmpty() && name.length <= MAX_NAME) names[speaker] = name
        }
        return names
    }
}
