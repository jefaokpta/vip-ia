package br.com.vipsolutions.vipia.agent.proactive

import java.time.ZoneId

/** Horários dos agentes proativos são sempre de Brasília, para todas as empresas. */
val PROACTIVE_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

/** CSV "8,10,12" -> [8, 10, 12]; vazio/nulo -> vazio. */
fun csvInts(csv: String?): List<Int> = csv.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
