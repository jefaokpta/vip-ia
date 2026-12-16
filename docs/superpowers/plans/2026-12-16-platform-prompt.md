# System prompt da plataforma — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prefixar todo agente com o system prompt da plataforma, na ordem plataforma → transcrição → prompt do agente.

**Architecture:** Tabela de linha única `platform_prompt` lida a cada execução; `AgentExecutor` monta 3 mensagens; API interna para SAAS_SUPPORT+.

**Tech Stack:** Kotlin, Spring Boot 4, Spring Data JDBC, Spring AI 2.1 (OpenAI client → OpenRouter), MockK, H2 (testes).

**Spec:** `docs/superpowers/specs/2026-12-16-platform-prompt-design.md`

## Global Constraints
- Texto inicial exato: `Você receberá a transcrição de uma chamada telefônica, com as falas separadas por locutor. Responda sempre em português do Brasil.`
- Ordem das mensagens: `SystemMessage(platform)`, `UserMessage(transcript)`, `UserMessage(agentPrompt)`.
- API sob `/internal/platform-prompt`, `@PreAuthorize("hasAnyAuthority('ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')")`.
- Testes: `./tests.sh` (após `./gradlew cleanTest`).

## Review Focus
- Platform prompt em branco: request só com transcrição + prompt do agente, sem SystemMessage vazia (teste Task 2).
- Linha `platform_prompt` ausente no banco: execução segue sem prefixo, não falha (teste Task 1).
- `PUT` com conteúdo > 10000 caracteres: 400 (teste Task 1).
- Agente sem permissão SAAS: 403 no `GET`/`PUT` (teste Task 1).
- `prompt_snapshot` reflete exatamente o que foi enviado (teste Task 2).

---

### Task 1: Tabela, repositório e API

**Files:** Create `src/main/resources/db/migration/create_platform_prompt.sql`, `agent/PlatformPromptRepository.kt`, `agent/api/PlatformPromptController.kt`, tests `agent/PlatformPromptRepositoryTest.kt`, `agent/api/PlatformPromptControllerTest.kt`; Modify `src/test/resources/schema.sql`, `agent/api/dto/AgentDtos.kt`, `docs/db-migrations-log.md`.

**Interfaces — Produces:** `PlatformPromptRepository.current(): String` (conteúdo da linha `id=1`, `""` se ausente) e `save(content: String, now: Instant)` (upsert da linha 1). DTO `PlatformPromptDto(val content: String)`.

- [ ] Testes: repo `current` vazio sem linha; `save`+`current` devolve o texto; controller `GET` 200 SAAS_SUPPORT, 403 COMPANY_ADMIN, 401 sem token; `PUT` grava e devolve; `PUT` >10000 chars → 400.
- [ ] RED → implementar (JdbcTemplate; MySQL `INSERT ... ON DUPLICATE KEY UPDATE`, H2 em modo MySQL aceita) → GREEN → commit `feat(agent): system prompt da plataforma no banco`.

### Task 2: Ordem das mensagens e snapshot

**Files:** Modify `agent/executor/AgentExecutor.kt`, `agent/AgentRunProcessor.kt`, `src/main/resources/db/migration/seed_agent_resumo.sql`, tests `AgentExecutorTest.kt`, `AgentRunProcessorTest.kt`.

**Interfaces — Consumes:** `PlatformPromptRepository.current()`. **Produces:** `AgentExecutor.execute(platformPrompt: String, transcript: String, agentPrompt: String, models: List<String>)`.

- [ ] Testes: executor envia `[System(platform), User(transcript), User(agentPrompt)]` nessa ordem; platform em branco → `[User(transcript), User(agentPrompt)]`; processor grava `prompt_snapshot = platform + "\n\n" + agentPrompt` (só `agentPrompt` quando platform em branco).
- [ ] RED → implementar → GREEN; seed do "Resumo da chamada" sem a frase de abertura; `./tests.sh` completo → commit `feat(agent): request na ordem plataforma, transcrição, prompt do agente`.
- [ ] Banco local: rodar `create_platform_prompt.sql` e atualizar o prompt do agente 1 removendo a frase de abertura.
