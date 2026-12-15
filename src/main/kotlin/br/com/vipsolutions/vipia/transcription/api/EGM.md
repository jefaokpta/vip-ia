# transcription/api

## Overview
API REST de consulta e reprocessamento de transcrições, usada pelo frontend. Toda operação é escopada pelo `companyId` do JWT autenticado.

## Interface
- `TranscriptionController` (`@RestController`, `@RequestMapping("/transcriptions")`)
  - `GET /transcriptions` → `PageResponse<TranscriptionSummary>`; query params opcionais `from`, `to`, `src`, `destination`, `peer`, `status`, `page` (padrão `0`), `size` (padrão `20`).
  - `GET /transcriptions/{id}` → `TranscriptionDetail`
  - `GET /transcriptions/by-cdr/{uniqueId}` → `List<TranscriptionDetail>` (ordenado por `recordName`)
  - `POST /transcriptions/statuses` com `{"cdrUniqueIds": [...]}` → `List<RecordStatus>` (`cdrUniqueId`, `recordName`, `status`), ordenado por `cdrUniqueId` e `recordName`. Para a tabela de chamadas do front saber o estado de várias chamadas num só pedido.
  - `POST /transcriptions/{id}/retry` → `204 No Content`
- `TranscriptionApiService` (usa `TurnService` para montar os turnos do detalhe): `search(filter)`, `detail(id, companyId)`, `byCdr(uniqueId, companyId)`, `statuses(cdrUniqueIds, companyId)`, `retry(id, companyId)`.
- `TranscriptionQueryRepository.search(filter: TranscriptionFilter): PageResponse<TranscriptionSummary>`: SQL dinâmico com `NamedParameterJdbcTemplate`.
- Subdiretório: [`dto`](./dto/EGM.md) - DTOs de filtro e resposta.

## Invariants
- `companyId` vem de `@AuthenticationPrincipal UserPrincipal`; transcrição de outra empresa é tratada como inexistente (`404`).
- `page` é forçado a `>= 0` e `size` a `1..100` no controller.
- Filtro de período: `call_start_time >= from` e `call_start_time < to` (intervalo semiaberto); demais filtros são igualdade exata. Ordenação `call_start_time DESC, id DESC`.
- `statuses` descarta ids vazios e repetidos e aceita até `MAX_STATUS_IDS` (2000) chamadas por pedido; acima disso responde `400`. Chamada sem nenhuma gravação na tabela simplesmente não aparece na resposta. Não lê `raw_response` nem monta turnos.
- `retry` só aceita transcrições `FAILED`; outro status responde `409 CONFLICT`. O reset (`resetFailedForRetry`) volta a tarefa para `PENDING` com `attempts = 0` e `last_error = NULL`.
- Todos os parâmetros entram no SQL como bind parameters nomeados; apenas os nomes de colunas fixos são concatenados no `WHERE`.

## Side Effects
- Leitura da tabela `transcription`, incluindo `raw_response` no detalhe (`GET /{id}` e `by-cdr`), de onde os turnos são montados a cada requisição.
- `POST /{id}/retry` faz `UPDATE` em `transcription` (devolve a tarefa à fila de processamento).

## Verification
- Run: `./tests.sh --tests 'br.com.vipsolutions.vipia.transcription.api.*'` (na raiz `vip-ia/`)
