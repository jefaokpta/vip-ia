# vip-ia Blueprint

## System Overview
`vip-ia` é o serviço de IA da plataforma PABX (Kotlin 2.3 / Spring Boot 4.1 / JDK 25 com virtual threads, porta `8083`). Hoje implementa a transcrição de chamadas: consome as CDRs que o vip-pabx-manager republica num tópico Kafka dedicado (só empresas com o módulo de IA), cria uma tarefa por gravação no MySQL próprio, baixa o áudio do S3 (subido pelo vip-worker), transcreve com a ElevenLabs (Scribe v3) e registra o resultado, o JSON bruto e o consumo. Visão e escopo completos em `MANIFESTO.md`; regras de trabalho em `AGENTS.md`.

```text
Kafka (KAFKA_MANAGER_IA_CDR_TOPIC)
  └─ IaCdrListener ─► TranscriptionTaskService.enqueue ─► MySQL transcription (PENDING)
TranscriptionScheduler (poll-interval) ─► TranscriptionProcessor.processDueTasks
  ├─ claim (PROCESSING)
  ├─ RecordingStorage.download ─► S3 recordings/{companyId}/{recordName}.mp3
  ├─ TranscriptionProvider.transcribe ─► ElevenLabs (scribe_v3)
  └─ TranscriptionCompletionService.complete (1 transação)
       ─► transcription (DONE, com raw_response) + usage_record
HTTP (JWT do manager)
  ├─ /transcriptions/**   (frontend, escopado pelo companyId do token)
  └─ /internal/usage      (consumo interno, ROLE_SAAS_FINANCE)
```

## Subdirectories & System Boundaries
- src: [`./src/main/EGM.md`](./src/main/EGM.md) - fontes de produção.
  - Pacote principal: [`./src/main/kotlin/br/com/vipsolutions/vipia/EGM.md`](./src/main/kotlin/br/com/vipsolutions/vipia/EGM.md) - `VipIaApplication` e índice dos módulos.
  - [`auth`](./src/main/kotlin/br/com/vipsolutions/vipia/auth/EGM.md) - valida o JWT HMAC512 emitido pelo manager; sessão stateless; `UserPrincipal.companyId` isola os dados.
  - [`kafka`](./src/main/kotlin/br/com/vipsolutions/vipia/kafka/EGM.md) - consumidor SASL/SCRAM das CDRs de IA; descarta mensagens inválidas; retry infinito com backoff quando o banco cai.
  - [`transcription`](./src/main/kotlin/br/com/vipsolutions/vipia/transcription/EGM.md) - fila persistente `PENDING → PROCESSING → DONE | RETRY | FAILED`, processador concorrente, `RetryPolicy`, API `/transcriptions` e [`turn`](./src/main/kotlin/br/com/vipsolutions/vipia/transcription/turn/EGM.md) (turnos de fala montados na leitura).
  - [`elevenlabs`](./src/main/kotlin/br/com/vipsolutions/vipia/elevenlabs/EGM.md) - implementação de `TranscriptionProvider` sobre a API REST do Scribe; única parte que conhece o JSON da ElevenLabs.
  - [`recording`](./src/main/kotlin/br/com/vipsolutions/vipia/recording/EGM.md) - leitura das gravações no S3.
  - `search` - busca semântica: `embedding_config` (modelo único; sem modelo = desligada), fila `embedding_job`, `ChunkSplitter`, `VectorCodec` (int8), `OpenRouterEmbeddingClient`, `call_chunk`, `VectorStore` (cache em memória por empresa/modelo/dia) e `SearchService` (`POST /search`, `GET /search/status`). Design em [`docs/designs/busca-semantica.md`](./docs/designs/busca-semantica.md).
  - [`usage`](./src/main/kotlin/br/com/vipsolutions/vipia/usage/EGM.md) - registro de consumo de provedores e API `/internal/usage`.
  - [`config`](./src/main/kotlin/br/com/vipsolutions/vipia/config/EGM.md) / [`common`](./src/main/kotlin/br/com/vipsolutions/vipia/common/EGM.md) - `Clock` UTC, agendamento condicional, `PageResponse`.
  - [`resources`](./src/main/resources/EGM.md) - `application.yml` e [`db/migration`](./src/main/resources/db/migration/EGM.md) (DDL).

## Global Invariants
- Isolamento por empresa: toda leitura de `/transcriptions` usa o `companyId` do JWT; recurso de outra empresa responde `404`.
- Idempotência de ingestão: chave única `(company_id, cdr_unique_id, record_name)` na tabela `transcription`; reentregas do Kafka não duplicam trabalho nem custo.
- Estado das tarefas só muda por `UPDATE`s explícitos e condicionais do `TranscriptionRepository` (reivindicação atômica via `claim`), nunca por `save()` da entidade inteira.
- Retry é feito pela aplicação (`RetryPolicy`: base `retry-base-delay` × 2^(tentativas−1), até `max-attempts`); a chamada à ElevenLabs não tem retry próprio.
- Resultado, JSON bruto (`raw_response`) e consumo são gravados numa única transação (`TranscriptionCompletionService.complete`). Os turnos de fala não são persistidos: `TurnService` os monta na leitura.
- O `usage_record` é controle interno de consumo; a IA é vendida por assinatura e a tarifação de chamadas é do manager.
- Uma única instância do vip-ia por banco (`StuckTranscriptionRecovery` devolve todo `PROCESSING` para `RETRY` no boot).
- Horários sempre pelo bean `Clock` (UTC).
- Schema sem Flyway: migrations em `src/main/resources/db/migration` não são editadas, só acrescentadas (depois de aplicadas em produção, são integradas aos `create_*.sql`; ver `docs/db-migrations-log.md`), e devem ser espelhadas em `src/test/resources/schema.sql`.
- O contrato `IaCdrMessage` é espelhado no manager (golden file `src/test/resources/kafka-contracts/ia-cdr-message.json`).

## Global Side Effects
- Kafka: consumo do tópico `KAFKA_MANAGER_IA_CDR_TOPIC` (grupo `KAFKA_GROUP_ID`).
- MySQL 8 próprio: tabelas `transcription` e `usage_record`.
- AWS S3: leitura do bucket `AWS_S3_RECORDINGS_BUCKET`.
- ElevenLabs: chamadas HTTP pagas de speech-to-text (`POST /v1/speech-to-text`, modelo `scribe_v3`, idioma `pt`, 2 falantes).
- HTTP: `/transcriptions/**`, `/internal/usage`, `/actuator/health`, `/actuator/prometheus`.

## System Verification
- Run: `./tests.sh` (carrega o `.env` e executa `./gradlew test`; o `AGENTS.md` pede para não rodar `./gradlew test` puro, exceto para teste único)
- Teste único/pacote: `./tests.sh --tests 'br.com.vipsolutions.vipia.<pacote>.*'`
