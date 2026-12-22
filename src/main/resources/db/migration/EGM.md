# db/migration

## Overview
Registro versionado do schema MySQL 8 do vip-ia (banco próprio, não compartilhado com o manager). Não há Flyway nas dependências e `spring.sql.init.mode` é `never` em produção: os scripts são aplicados manualmente.

## Interface
- `create_transcription.sql` → tabela `transcription` (inclui `provider_transcription_id` e `raw_response LONGTEXT`): `UNIQUE KEY uk_transcription_cdr_record (company_id, cdr_unique_id, record_name)`, `INDEX idx_transcription_company_start (company_id, call_start_time)`, `INDEX idx_transcription_due (status, next_attempt_at)`.
- `create_agent.sql` → tabelas `agent` (`kind`, `source_agent_id`, `schedule_hours`, `schedule_days`), `llm_model`, `company_agent_auto` (`call_direction`), `company_agent_defaults` e `agent_run` (`agent_name`, `INDEX idx_agent_run_agent (agent_id)`).
- `create_proactive_run.sql` → tabela `proactive_run`: `UNIQUE KEY uk_proactive_run (company_id, agent_id, run_date, run_hour)`.
- `create_platform_prompt.sql` → tabela `platform_prompt` e os textos iniciais das linhas 1 a 3.
- `create_llm_price_limit.sql` → tabela `llm_price_limit` (linha única).
- `seed_agents.sql` → agentes fixos da plataforma (ids 1 e 2) e modelos LLM (ids de modelo são placeholders).
- `create_call_chunk.sql` → tabelas `embedding_config` (linha única; `model` NULL = busca desligada), `embedding_job` (`UNIQUE (transcription_id, model)`) e `call_chunk` (vetor int8 em BLOB; `INDEX (company_id, model, call_start_time)`).
- `create_usage_record.sql` → tabela `usage_record`: `INDEX idx_usage_company_created (company_id, created_at)`, `INDEX idx_usage_reference (reference_id, usage_type)`.

## Invariants
- Em regra, nunca altere um `.sql` existente: toda mudança de schema é um arquivo novo (`create_<tabela>.sql` / `update_<descricao>.sql`). Depois de aplicado em produção, o script de alteração é integrado ao `create_*.sql` e removido, e isso fica anotado em `docs/db-migrations-log.md`.
- O `docker-compose.yml` roda esta pasta em ordem alfabética no primeiro start do banco local: ela precisa criar um banco novo completo.
- Toda migration nova precisa ser espelhada à mão em `src/test/resources/schema.sql` (H2 em modo MySQL), ou os testes quebram.
- A chave única `uk_transcription_cdr_record` sustenta a idempotência de `TranscriptionTaskService.enqueue`; `idx_transcription_due` atende `TranscriptionRepository.findDue`.
- Colunas `DATETIME(3)` guardam instantes UTC (bean `Clock.systemUTC()`); `status` armazena o nome do enum `TranscriptionStatus`, `usage_type`/`provider` os nomes de `UsageType`/`UsageProvider`.
- Não existe tabela de falas: os turnos saem de `transcription.raw_response` na leitura.

## Side Effects
- Nenhum em tempo de execução da aplicação; executados manualmente contra o MySQL de produção.

## Verification
- Run: `./tests.sh` (na raiz `vip-ia/`; usa o espelho `src/test/resources/schema.sql`)
