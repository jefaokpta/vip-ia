# vipia

## Overview
Pacote raiz do serviço vip-ia (`br.com.vipsolutions.vipia`): ponto de entrada Spring Boot e agrupamento dos módulos de autenticação, ingestão Kafka, armazenamento de gravações, transcrição (ElevenLabs) e consumo.

Fluxo principal: Kafka (`IaCdrListener`) → `TranscriptionTaskService.enqueue` (tabela `transcription`, `PENDING`) → `TranscriptionScheduler`/`TranscriptionProcessor` → `RecordingStorage.download` (S3) → `TranscriptionProvider.transcribe` (ElevenLabs) → `TranscriptionCompletionService.complete` (`transcription` com `raw_response`, `usage_record`) → leitura via `/transcriptions` e `/internal/usage`.

## Interface
- `VipIaApplication` (`@SpringBootApplication`, `@ConfigurationPropertiesScan`) e `main(args)`.
- Subdiretórios:
  - [`auth`](./auth/EGM.md) - validação do JWT do manager, `SecurityConfig`, `UserPrincipal`.
  - [`common`](./common/EGM.md) - `PageResponse<T>`.
  - [`config`](./config/EGM.md) - bean `Clock` (UTC) e `SchedulingConfig` condicional.
  - [`elevenlabs`](./elevenlabs/EGM.md) - `ElevenLabsTranscriptionProvider` (implementa `TranscriptionProvider`), `ElevenLabsWords` e configuração do cliente HTTP.
  - [`kafka`](./kafka/EGM.md) - consumidor `IaCdrListener`, parser e configuração SASL/SCRAM.
  - [`recording`](./recording/EGM.md) - `RecordingStorage` / `S3RecordingStorage`.
  - [`transcription`](./transcription/EGM.md) - fila de tarefas, processador, retry, API `/transcriptions` e turnos de fala.
  - [`usage`](./usage/EGM.md) - registro de consumo e API `/internal/usage`.

## Invariants
- `@ConfigurationPropertiesScan` registra `ElevenLabsProperties` e `TranscriptionProperties` sem `@EnableConfigurationProperties` explícito.
- Dependências de infraestrutura entram por portas (`RecordingStorage`, `TranscriptionProvider`) para os testes trocarem por fakes.

## Side Effects
- Sobe o contexto Spring: servidor HTTP, consumidor Kafka, agendamento e conexões com MySQL, S3 e ElevenLabs (detalhes nos subpacotes).

## Verification
- Run: `./tests.sh` (na raiz `vip-ia/`)
