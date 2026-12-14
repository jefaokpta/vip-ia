# transcription/turn

## Overview
Agrupamento de palavras em turnos de fala, neutro em relação ao provedor e sem cache. Os turnos não são persistidos: são montados a cada leitura a partir do `raw_response` gravado na conclusão da transcrição.

## Interface
- `Word(speaker: Int?, start: Double?, end: Double?, text: String, type: WordType)` e `WordType { WORD, SPACING, AUDIO_EVENT }`.
- `Turn(speaker: Int, startSeconds: Double, endSeconds: Double, content: String)`.
- O `speaker` não tem limite: a API pode devolver 3 ou mais falantes mesmo com `num_speakers=2`. Nada aqui junta ou renumera falantes.
- `TurnBuilder.build(words: List<Word>): List<Turn>` (`object`, função pura); `MAX_GAP_SECONDS = 1.5`.
- `TurnService.turnsOf(transcriptionId: Long): List<Turn>`: lê `TranscriptionRepository.findRawResponse`, converte com `ElevenLabsWords.parse` e chama `TurnBuilder`.

## Invariants
- Novo turno quando o falante muda ou quando a pausa até a palavra seguinte é maior que 1,5 s.
- `AUDIO_EVENT` fica de fora; o `content` junta `WORD` e `SPACING` e é aparado.
- Palavra sem tempo de início ou fim é descartada; falante nulo vira 0 e gera um `warn` por chamada de `build`.
- Sem `raw_response` (transcrição ainda não concluída) `turnsOf` devolve lista vazia; JSON inválido lança `IllegalStateException`.
- Sem cache: cada GET de detalhe refaz a leitura e o agrupamento.

## Side Effects
- `TurnService` lê a tabela `transcription` (coluna `raw_response`). `TurnBuilder` não tem efeitos, exceto o log de aviso.

## Verification
- Run: `./tests.sh --tests 'br.com.vipsolutions.vipia.transcription.turn.*'` (na raiz `vip-ia/`)
