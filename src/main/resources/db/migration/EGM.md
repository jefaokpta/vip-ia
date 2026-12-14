# db/migration

## Overview
Registro versionado do schema MySQL 8 do vip-ia (banco próprio, não compartilhado com o manager). Não há Flyway nas dependências e `spring.sql.init.mode` é `never` em produção: os scripts são aplicados manualmente.

## Interface
- `create_transcription.sql` → tabela `transcription` (inclui `provider_transcription_id` e `raw_response LONGTEXT`): `UNIQUE KEY uk_transcription_cdr_record (company_id, cdr_unique_id, record_name)`, `INDEX idx_transcription_company_start (company_id, call_start_time)`, `INDEX idx_transcription_due (status, next_attempt_at)`.
- `create_usage_record.sql` → tabela `usage_record`: `INDEX idx_usage_company_created (company_id, created_at)`, `INDEX idx_usage_reference (reference_id, usage_type)`.

## Invariants
- Em regra, nunca altere um `.sql` existente: toda mudança de schema é um arquivo novo (`create_<tabela>.sql` / `update_<descricao>.sql`).
- Toda migration nova precisa ser espelhada à mão em `src/test/resources/schema.sql` (H2 em modo MySQL), ou os testes quebram.
- Exceção única: na troca de provedor de transcrição (2026-12-14) `create_transcription.sql` foi editado e `create_transcription_utterance.sql` apagado, pois o vip-ia está fora de produção; os comandos para um banco existente estão em `docs/db-migrations-log.md`.
- A chave única `uk_transcription_cdr_record` sustenta a idempotência de `TranscriptionTaskService.enqueue`; `idx_transcription_due` atende `TranscriptionRepository.findDue`.
- Colunas `DATETIME(3)` guardam instantes UTC (bean `Clock.systemUTC()`); `status` armazena o nome do enum `TranscriptionStatus`, `usage_type`/`provider` os nomes de `UsageType`/`UsageProvider`.
- Não existe tabela de falas: os turnos saem de `transcription.raw_response` na leitura.

## Side Effects
- Nenhum em tempo de execução da aplicação; executados manualmente contra o MySQL de produção.

## Verification
- Run: `./tests.sh` (na raiz `vip-ia/`; usa o espelho `src/test/resources/schema.sql`)
