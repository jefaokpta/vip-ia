package br.com.vipsolutions.vipia.agent.speaker

/** Mesmo rótulo do frontend (`speakerLabel`): 0..25 -> "Pessoa A".."Pessoa Z"; depois "Pessoa N". */
fun speakerLabel(speaker: Int): String = if (speaker in 0..25) "Pessoa ${'A' + speaker}" else "Pessoa ${speaker + 1}"
