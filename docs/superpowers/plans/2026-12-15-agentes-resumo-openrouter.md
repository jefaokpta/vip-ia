# Agentes de IA + agente "Resumo da chamada" (OpenRouter) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ao concluir uma transcrição, executar os agentes automáticos da empresa (o primeiro é "Resumo da chamada") via OpenRouter, com fallback entre modelos globais da plataforma, gravando resultado e custo e exibindo-os no detalhe da chamada.

**Architecture:** Novo pacote `br.com.vipsolutions.vipia.agent`. A conclusão da transcrição enfileira `agent_run` PENDING (só INSERT); um `AgentRunProcessor` agendado (mesmo desenho de `TranscriptionProcessor`) chama `AgentExecutor`, que itera os `llm_model` ativos por prioridade usando Spring AI `OpenAiChatModel` com `base-url` do OpenRouter. API REST `/agents`, `/internal/llm-models`; `agentRuns` no detalhe da transcrição; painel recolhível no Angular.

**Tech Stack:** Kotlin 2.3.21, Spring Boot 4.1.1, Spring AI 2.x (`spring-ai-starter-model-openai`), Spring Data JDBC, MySQL/H2, MockK; Angular 19.

**Spec:** `docs/superpowers/specs/2026-12-15-agentes-resumo-openrouter-design.md`

## Global Constraints

- Branch `feat/agentes-resumo`. Testes com `./tests.sh` (teste único: `./gradlew test --tests '<Classe>'`).
- Context7 antes de qualquer API do Spring AI 2 (`/websites/spring_io_spring-ai_reference`).
- Comentários, logs e mensagens em pt-BR, no estilo do código existente (logs `"${cdrUniqueId} >> ..."`).
- Migrations: scripts manuais em `src/main/resources/db/migration/`, registrados em `docs/db-migrations-log.md`; espelhar em `src/test/resources/schema.sql` (H2 modo MySQL).
- Modelos LLM são **globais da plataforma**; alteração só por `ROLE_SAAS_SUPPORT` ou `ROLE_SAAS_ADMIN`; **modelo e custo nunca aparecem** em respostas de `/agents` ou `/transcriptions`.
- Agente de plataforma (`owner_company_id` NULL): editar só `ROLE_SAAS_ADMIN`. Agente de empresa: `ROLE_COMPANY_ADMIN` da própria empresa (ou `ROLE_SAAS_SUPPORT`/`ROLE_SAAS_ADMIN`).
- `version` do agente incrementa só quando `prompt`, `output_type`, `output_labels` ou `output_schema` mudam.
- Falha de LLM nunca altera a transcrição; nenhuma chamada de rede dentro da transação de conclusão.
- `cost` em USD, nullable; ausência de custo não falha o run.
- Só `output_type = TEXT` é executado; outros tipos → run `FAILED` com `last_error = "output_type nao suportado: X"`.

## Review Focus

1. **Lista de modelos vazia ou todos inativos** → run vai a `RETRY` com `last_error = "Nenhum modelo LLM ativo"` (não FAILED, pois o suporte pode corrigir a quente). Teste em Task 5.
2. **Transcrição sem falas (silêncio)** → não chamar o LLM; run `FAILED` com `last_error = "Transcricao sem falas"` e sem `usage_record`. Teste em Task 6.
3. **Agente desativado ou vínculo removido entre enqueue e execução** → `FAILED` com `last_error = "Agente inativo ou desvinculado"`, sem chamar LLM. Teste em Task 6.
4. **Empresa B tenta ler/editar agente PRIVATE da empresa A ou ligar o auto nele** → 404. Teste em Task 3.
5. **Resposta do LLM vazia/blank** → tratada como erro retentável e passa ao próximo modelo. Teste em Task 5.

---

## Estrutura de arquivos

`src/main/kotlin/br/com/vipsolutions/vipia/agent/`
- `AgentEntity.kt`, `AgentRepository.kt`, `OutputType.kt`, `AgentVisibility.kt`
- `LlmModelEntity.kt`, `LlmModelRepository.kt`
- `CompanyAgentAutoRepository.kt` (JdbcTemplate — PK composta)
- `AgentRunEntity.kt`, `AgentRunRepository.kt`, `AgentRunStatus.kt` (= reusar `TranscriptionStatus`), `AgentRunTrigger.kt`
- `AgentRunService.kt` (enqueue), `AgentRunProcessor.kt`, `AgentRunScheduler.kt`, `AgentRunCompletionService.kt`, `AgentProperties.kt`
- `executor/AgentExecutor.kt`, `executor/AgentExecutionResult.kt`, `executor/AgentExecutionFailedException.kt`, `executor/OpenRouterCost.kt`
- `api/AgentController.kt`, `api/AgentApiService.kt`, `api/LlmModelController.kt`, `api/dto/AgentDtos.kt`

---

### Task 1: Esquema, entidades e repositórios

**Files:**
- Create: `src/main/resources/db/migration/create_agent.sql` (as 4 tabelas), `src/main/resources/db/migration/seed_agent_resumo.sql`
- Modify: `src/test/resources/schema.sql`, `docs/db-migrations-log.md`, `src/test/kotlin/.../support/IntegrationTest.kt` (limpar `agent_run`, `company_agent_auto`, `llm_model`, `agent` antes de `transcription`)
- Create: entidades/repositórios listados acima (exceto services)
- Test: `src/test/kotlin/br/com/vipsolutions/vipia/agent/AgentRunRepositoryTest.kt`

**Interfaces — Produces:**
- Tabelas exatamente como spec §7.1, com `agent_run.prompt_snapshot TEXT NULL`, `model_used VARCHAR(100) NULL`, `cost DECIMAL(15,6) NULL`, `UNIQUE(transcription_id, agent_id, agent_version)`, índice `(status, next_attempt_at)`; `llm_model` com `UNIQUE(priority)`, `UNIQUE(model)`.
- `enum class OutputType { TEXT, CLASSIFICATION, JSON }`, `enum class AgentVisibility { PRIVATE, PUBLIC }`, `enum class AgentRunTrigger { AUTO, ON_DEMAND }`; status do run usa `TranscriptionStatus`.
- `AgentRepository`: `findVisibleTo(companyId): List<AgentEntity>` (owner NULL, owner = companyId, ou PUBLIC; só `active`), `findByIdVisibleTo(id, companyId): AgentEntity?`.
- `LlmModelRepository.findActiveOrdered(): List<LlmModelEntity>` (`active = true ORDER BY priority`).
- `CompanyAgentAutoRepository`: `link(companyId, agentId, now)` (idempotente, `INSERT IGNORE`/`MERGE`-compatível — usar `NOT EXISTS`), `unlink(companyId, agentId)`, `exists(companyId, agentId): Boolean`, `activeAgentIdsFor(companyId): List<Long>` (join com `agent.active`).
- `AgentRunRepository` espelhando `TranscriptionRepository`: `findDue(now, limit)`, `claim(id, now): Int`, `markRetry(id, attempts, next, error, now)`, `markFailed(id, attempts, error, now)`, `markDone(id, resultText, modelUsed, promptSnapshot, inputTokens: Int?, outputTokens: Int?, cost: BigDecimal?, now)`, `resetStale(before, now): Int`, `findByTranscriptionIds(ids: Collection<Long>): List<AgentRunEntity>`.
- Seed: agente plataforma `name='Resumo da chamada'`, TEXT, PRIVATE, version 1, active; prompt pt-BR pedindo resumo objetivo com motivo do contato, pontos principais e encaminhamentos; `llm_model` prioridade 1 e 2 com ids `<ID_MUSE_EMBER_1_1>` e `<ID_GLM_5_3>` — **placeholders que o usuário confirma antes de rodar** (registrar isso no log de migrations).

- [ ] **Step 1:** Escrever `AgentRunRepositoryTest` (extends `IntegrationTest`): `findDue retorna PENDING e RETRY vencidos em ordem`, `claim só funciona uma vez` (1 depois 0), `markDone grava texto, modelo, snapshot, tokens e custo`, `unique impede run duplicado para mesma transcricao, agente e versao` (espera `DuplicateKeyException`), `activeAgentIdsFor ignora agente inativo`.
- [ ] **Step 2:** `./gradlew test --tests 'br.com.vipsolutions.vipia.agent.AgentRunRepositoryTest'` → FAIL (classes inexistentes).
- [ ] **Step 3:** Criar SQLs, entidades e repositórios.
- [ ] **Step 4:** Rodar o teste → PASS; `./tests.sh` sem regressões.
- [ ] **Step 5:** Commit `feat(agent): esquema e repositorios de agentes, modelos e execucoes`.

### Task 2: Modelos LLM da plataforma (`/internal/llm-models`)

**Files:**
- Create: `agent/api/LlmModelController.kt`, DTOs em `agent/api/dto/AgentDtos.kt`
- Test: `src/test/kotlin/.../agent/api/LlmModelControllerTest.kt`

**Interfaces:**
- Consumes: `LlmModelRepository`.
- Produces: `GET /internal/llm-models` → `List<LlmModelResponse(model: String, priority: Int, active: Boolean)>`; `PUT /internal/llm-models` body `List<LlmModelRequest(model: String)>` em ordem → substitui a lista inteira (apaga e insere com priority 1..n, `active = true`) numa transação. Ambos `@PreAuthorize("hasAnyAuthority('ROLE_SAAS_SUPPORT','ROLE_SAAS_ADMIN')")`.
- Validação: 1 a 3 itens, `model` não blank, sem duplicados → 400.

- [ ] **Step 1:** Testes: `SAAS_SUPPORT substitui lista e GET devolve em ordem`, `COMPANY_ADMIN recebe 403`, `lista com 4 modelos retorna 400`, `lista vazia retorna 400`, `modelos duplicados retornam 400`.
- [ ] **Step 2:** Rodar → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Rodar → PASS.
- [ ] **Step 5:** Commit `feat(agent): gestao dos modelos LLM da plataforma`.

### Task 3: API de agentes (`/agents`) com versionamento e automático

**Files:**
- Create: `agent/api/AgentController.kt`, `agent/api/AgentApiService.kt`, DTOs em `agent/api/dto/AgentDtos.kt`
- Modify: `auth/SecurityConfig.kt` (CORS também para `/agents/**`)
- Test: `src/test/kotlin/.../agent/api/AgentControllerTest.kt`

**Interfaces:**
- Produces:
  - `AgentRequest(name: String, description: String?, prompt: String, outputType: OutputType = TEXT, outputLabels: String?, outputSchema: String?, visibility: AgentVisibility = PRIVATE, active: Boolean = true)`
  - `AgentResponse(id, name, description, prompt, outputType, outputLabels, outputSchema, visibility, version, active, platform: Boolean, editable: Boolean, autoEnabled: Boolean)` — **sem modelos**.
  - `GET /agents`, `GET /agents/{id}` (qualquer usuário autenticado; visibilidade via `findVisibleTo`), `POST /agents` (cria com `owner_company_id = user.companyId`, version 1; `ROLE_COMPANY_ADMIN`/SAAS), `PUT /agents/{id}`, `DELETE /agents/{id}` (soft: `active=false`), `PUT|DELETE /agents/{id}/auto` (204; `ROLE_COMPANY_ADMIN` ou SAAS; agente precisa ser visível à empresa, senão 404).
  - Criar agente de plataforma: `POST /agents?platform=true` só `ROLE_SAAS_ADMIN` (owner NULL).
- Regras: editar agente de plataforma → só `ROLE_SAAS_ADMIN`, senão 403; editar agente de outra empresa → 404; `name`/`prompt` blank → 400.

- [ ] **Step 1:** Testes: `GET lista plataforma, proprios e PUBLIC de outras mas nao PRIVATE de outras`, `resposta nao contem campo model nem cost` (JSON path não existe), `PUT mudando prompt incrementa version`, `PUT mudando so nome mantem version`, `COMPANY_ADMIN nao edita agente de plataforma (403)`, `empresa B recebe 404 ao editar ou ligar auto em agente PRIVATE da A`, `COMPANY_ADMIN liga e desliga auto do agente de plataforma` (verifica `autoEnabled`), `COMPANY_USER recebe 403 no POST`.
- [ ] **Step 2:** Rodar → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Rodar → PASS.
- [ ] **Step 5:** Commit `feat(agent): API de agentes com versionamento e automatico`.

### Task 4: Enfileirar execuções ao concluir a transcrição

**Files:**
- Create: `agent/AgentRunService.kt`
- Modify: `transcription/TranscriptionCompletionService.kt`
- Test: `src/test/kotlin/.../agent/AgentRunServiceTest.kt`, ajustar teste de processor/conclusão se existir verificação de efeitos

**Interfaces:**
- Produces: `AgentRunService.enqueueAutoRuns(companyId: String, transcriptionId: Long, now: Instant): Int` — para cada `activeAgentIdsFor(companyId)` insere `agent_run` PENDING, `trigger=AUTO`, `agent_version` atual, `attempts=0`, `next_attempt_at=now`. Chamado em `complete` após `recordTranscription`, dentro da mesma `@Transactional`.

- [ ] **Step 1:** Testes: `cria um run por agente vinculado e ativo`, `empresa sem vinculo nao cria run`, `agente inativo nao gera run`, `conclusao da transcricao cria agent_run PENDING` (integração via `TranscriptionCompletionService.complete`).
- [ ] **Step 2:** Rodar → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Rodar → PASS.
- [ ] **Step 5:** Commit `feat(agent): enfileira agentes automaticos ao concluir transcricao`.

### Task 5: Spring AI + `AgentExecutor` com fallback

**Files:**
- Modify: `build.gradle.kts` (BOM `org.springframework.ai:spring-ai-bom` 2.x compatível com Boot 4.1 — confirmar versão no Context7; `implementation("org.springframework.ai:spring-ai-starter-model-openai")`), `src/main/resources/application.yml`, `src/test/resources/application.yml`, `IntegrationTest` (property `spring.ai.openai.api-key=test-openrouter-key`)
- Create: `agent/executor/*`
- Test: `src/test/kotlin/.../agent/executor/AgentExecutorTest.kt`

**Config (`application.yml`):**
```yaml
spring:
  ai:
    openai:
      api-key: ${OPENROUTER_API_KEY}
      base-url: https://openrouter.ai/api
```
(confirmar no Context7 o nome exato das propriedades e do timeout no Spring AI 2; timeout = `vip-ia.agent.llm-timeout`, padrão `PT60S`.)

**Interfaces:**
- Consumes: `ChatModel` (bean do Spring AI; nos testes, MockK).
- Produces:
  - `data class AgentExecutionResult(text: String, model: String, inputTokens: Int?, outputTokens: Int?, cost: BigDecimal?)`
  - `class AgentExecutionFailedException(message: String, val retryable: Boolean) : RuntimeException(message)`
  - `AgentExecutor.execute(prompt: String, transcript: String, models: List<String>): AgentExecutionResult` — system = `prompt`, user = `transcript`, `OpenAiChatOptions.model(m)` por tentativa; ordem = ordem da lista.
  - `OpenRouterCost.from(response: ChatResponse): BigDecimal?` — lê `usage.cost` do uso nativo (campos adicionais do SDK OpenAI); `null` se ausente. Se o Spring AI não expuser, deixar `null` e anotar no PR (plano B `/generation` fica fora).
- Classificação de erro: 429, 5xx, timeout/IO, resposta blank → retentável; outros 4xx → não retentável; ambos passam ao próximo modelo. Exceção final: `retryable = qualquer tentativa retentável`; mensagem concatena `"<modelo>: <erro>"` de cada tentativa (truncar 1000 no processor). Lista vazia → `AgentExecutionFailedException("Nenhum modelo LLM ativo", retryable = true)`.

- [ ] **Step 1:** Testes com `ChatModel` mockado: `primeiro modelo responde e nao chama o segundo`, `primeiro falha com 503 e segundo responde` (`result.model == segundo`), `resposta vazia passa ao proximo modelo`, `todos falham com 400 gera excecao nao retentavel`, `todos falham com mistura 400 e 429 gera excecao retentavel`, `lista vazia gera excecao retentavel "Nenhum modelo LLM ativo"`, `OpenRouterCost le usage.cost e devolve null quando ausente`.
- [ ] **Step 2:** Rodar → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Rodar → PASS; `./tests.sh` (contexto sobe com o starter).
- [ ] **Step 5:** Commit `feat(agent): executor OpenRouter com fallback entre modelos da plataforma`.

### Task 6: Processador, agendador, conclusão e consumo

**Files:**
- Create: `agent/AgentProperties.kt`, `agent/AgentRunProcessor.kt`, `agent/AgentRunScheduler.kt`, `agent/AgentRunCompletionService.kt`
- Modify: `usage/UsageService.kt` (+ `recordAgentRun`), `application.yml` (`vip-ia.agent.*`), registro de `@ConfigurationProperties` onde os demais são registrados
- Test: `src/test/kotlin/.../agent/AgentRunProcessorTest.kt`, `usage/UsageServiceTest.kt`

**Interfaces:**
- `@ConfigurationProperties("vip-ia.agent") data class AgentProperties(pollInterval: Duration = PT10S, batchSize: Int = 20, maxConcurrency: Int = 4, maxAttempts: Int = 6, retryBaseDelay: Duration = PT1M, stuckTimeout: Duration = PT5M, llmTimeout: Duration = PT60S)`. Backoff: mesma fórmula de `RetryPolicy` (extrair `RetryPolicy` para receber `(baseDelay, maxAttempts)` ou criar instância própria — decisão do implementador, sem mudar o comportamento da transcrição).
- `UsageService.recordAgentRun(companyId: String, agentRunId: Long, model: String, inputTokens: Int?, outputTokens: Int?, cost: BigDecimal?, now: Instant)` → `usage_record` `AGENT_RUN`/`OPENROUTER`.
- `AgentRunCompletionService.complete(run: AgentRunEntity, promptSnapshot: String, result: AgentExecutionResult)` `@Transactional`: `markDone` + `recordAgentRun`.
- `AgentRunProcessor.processDueTasks(): Int` e `processOne(run)`: `resetStale`, `findDue`, claim, virtual threads + `Semaphore`; em `processOne`: agente inativo ou sem vínculo `company_agent_auto` (para `AUTO`) → `FAILED "Agente inativo ou desvinculado"`; `output_type != TEXT` → FAILED; transcrição sem turnos → `FAILED "Transcricao sem falas"`; senão formata turnos como `"Falante N: texto"` por linha (`TurnService.turnsOf`), lê `findActiveOrdered()` **a cada run**, chama executor; erros → RETRY/FAILED como `TranscriptionProcessor.registerFailure`.
- `AgentRunScheduler`: `@Scheduled(fixedDelayString = "\${vip-ia.agent.poll-interval}")`, condicionado a `vip-ia.scheduling.enabled`.

- [ ] **Step 1:** Testes (executor mockado): `run concluido grava resultado, modelo, prompt_snapshot e usage_record AGENT_RUN`, `falha retentavel vai para RETRY com next_attempt_at`, `falha nao retentavel vai para FAILED`, `esgotadas as tentativas vai para FAILED`, `agente desativado apos enqueue vira FAILED sem chamar executor`, `transcricao sem falas vira FAILED sem chamar executor`, `troca de modelos no banco vale no proximo run sem restart`, `run preso em PROCESSING volta para RETRY`; `UsageServiceTest`: `recordAgentRun grava tokens, modelo e custo nulo`.
- [ ] **Step 2:** Rodar → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Rodar → PASS; `./tests.sh` completo.
- [ ] **Step 5:** Commit `feat(agent): processador de execucoes de agentes com retry e consumo`.

### Task 7: `agentRuns` no detalhe da transcrição

**Files:**
- Modify: `transcription/api/dto/TranscriptionDtos.kt`, `transcription/api/TranscriptionApiService.kt`
- Test: `transcription/api/TranscriptionControllerTest.kt`

**Interfaces:**
- `data class AgentRunResponse(id: Long, agentId: Long, agentName: String, agentVersion: Int, status: TranscriptionStatus, resultText: String?, createdAt: Instant)`; `TranscriptionDetail` ganha `agentRuns: List<AgentRunResponse>` (ordenado por `agentName`, só runs da `companyId` do usuário). Uma consulta por detalhe/lote (`findByTranscriptionIds`), sem N+1.

- [ ] **Step 1:** Testes: `detail inclui agentRuns com nome do agente e texto`, `by-cdr inclui agentRuns de cada gravacao`, `agentRuns nao expoe modelUsed nem cost`, `run de outra empresa na mesma transcricao nao aparece`.
- [ ] **Step 2:** Rodar → FAIL. **Step 3:** Implementar. **Step 4:** Rodar → PASS.
- [ ] **Step 5:** Commit `feat(transcription): expoe execucoes de agentes no detalhe`.

### Task 8: Frontend — painel recolhível por agente

**Files (em `/home/jefaokpta/Workspaces/vip-workspace/frontend`):**
- Modify: `src/app/types/transcription.ts` (+ `AgentRun`, `agentRuns: AgentRun[]` em `Transcription`), `src/app/pabx/report/report-detail.page.ts` (abaixo do `app-transcription-timeline` de cada gravação)
- Create: `src/app/pabx/report/agent-runs.component.ts` (+ `agent-runs.component.spec.ts`)

**Interfaces:**
- `AgentRunsComponent` input `agentRuns: AgentRun[]`: um painel recolhível (fechado por padrão, usar o componente de painel/accordion da biblioteca de UI já usada no projeto) por run; `DONE` → título `agentName`, corpo `resultText` com `white-space: pre-line`; `PENDING|PROCESSING|RETRY` → título `agentName` + "Em processamento", sem corpo; `FAILED` → não renderiza; lista vazia → nada.

- [ ] **Step 1:** Spec: `renderiza um painel por run DONE com o nome do agente`, `run em processamento mostra "Em processamento"`, `run FAILED nao aparece`, `paineis iniciam recolhidos`.
- [ ] **Step 2:** Rodar os testes do frontend (comando do `package.json`) → FAIL. **Step 3:** Implementar. **Step 4:** → PASS; build do Angular ok.
- [ ] **Step 5:** Commit no repositório do frontend (branch `feat/agentes-resumo` a partir da branch atual dele) `feat(report): exibe resultados dos agentes no detalhe da chamada`.

### Task 9: Documentação

**Files:** `MANIFESTO.md` (agent sem `model`; `llm_model` global gerida por `ROLE_SAAS_SUPPORT`+; `prompt_snapshot`, `model_used`, tokens e `cost` em `agent_run`; `/internal/llm-models`), `AGENTS.md` (variável `OPENROUTER_API_KEY`), `docs/db-migrations-log.md` (já feito na Task 1 — conferir), `.env` de exemplo se houver.

- [ ] **Step 1:** Atualizar. **Step 2:** `./tests.sh` verde. **Step 3:** Commit `docs: agentes e modelos LLM da plataforma`.
