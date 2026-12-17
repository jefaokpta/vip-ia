package br.com.vipsolutions.vipia.agent.speaker

import tools.jackson.databind.json.JsonMapper

/** Lê a resposta do LLM de identificação: o primeiro objeto JSON {"0": "Nome", "1": null}. */
object SpeakerNamesParser {

    private const val MAX_NAME = 60
    private val json = JsonMapper.builder().build()

    /** Mapa locutor -> nome só com locutores existentes e nomes válidos; `null` quando não há JSON de objeto. */
    fun parse(text: String, speakers: Set<Int>): Map<Int, String>? {
        val start = text.indexOf('{')
        if (start < 0) return null
        val end = matchingBrace(text, start) ?: return null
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

    /** Índice do `}` que fecha o objeto aberto em `start`, ignorando chaves dentro de strings. */
    private fun matchingBrace(text: String, start: Int): Int? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '{' -> depth++
                c == '}' -> if (--depth == 0) return i
            }
        }
        return null
    }
}
