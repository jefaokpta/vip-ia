# Design — Agentes de IA (núcleo + gestão) com o agente "Resumo da chamada" via OpenRouter

Data: 2026-12-15 · Serviço: `vip-ia` (+ ajuste no `frontend`)

## 1. Intenção

Gerar um **resumo de cada chamada transcrita** usando LLMs via **OpenRouter**, como **primeiro passo da Fase 2
(agentes) do `MANIFESTO.md`**. O resumo é o primeiro **agente da plataforma**; tudo é construído no modelo
definitivo de agentes para não haver retrabalho quando vierem outros agentes.

Por quê:
- **Resiliência:** a plataforma define até 3 modelos em ordem de prioridade, usados por todos os agentes; se um falhar, tenta o próximo.
- **Troca a quente:** modelos, prioridades e prompt ficam no banco; mudar não exige reiniciar o serviço.
- **Custo visível:** custo e tokens de cada execução gravados (controle interno).
- **UI organizada por agente:** no detalhe da chamada, cada execução aparece como bloco recolhível com o nome do
  agente que a escreveu ("Resumo da chamada"), comportando vários agentes por chamada.

## 2. Objetivos

1. Tabelas `agent`, `llm_model` (lista global da plataforma), `company_agent_auto`, `agent_run` (MySQL do vip-ia).
2. Ao concluir uma transcrição, criar `agent_run` `PENDING` para cada agente ativo vinculado à empresa em
   `company_agent_auto` (a empresa já tem módulo de IA, senão nem haveria transcrição).
3. `AgentRunProcessor` agendado, fila no banco, claim atômico, retry com backoff, recuperação de presos —
   espelhando o padrão de `TranscriptionProcessor`.
4. `AgentExecutor` com **fallback no nosso código** entre os modelos da plataforma.
5. Custo e tokens no `agent_run` e no `usage_record` (`AGENT_RUN`, `OPENROUTER`).
6. API de gestão `/agents` (CRUD com versionamento, sem modelos), `PUT/DELETE /agents/{id}/auto` e
   `/internal/llm-models` (só `ROLE_SAAS_SUPPORT`+).
7. `GET /transcriptions/{id}` e `/transcriptions/by-cdr/{uniqueId}` passam a devolver os `agent_runs`.
8. Frontend: no detalhe da chamada, um painel recolhível por `agent_run` `DONE`, titulado com o nome do agente.
9. Seed do agente "Resumo da chamada" e da lista de modelos da plataforma: 1º muse ember 1.1, 2º glm 5.3, 3º a definir.

## 3. Não-objetivos (ficam para depois)

- Execução sob demanda (`POST /agents/{id}/runs`) e `GET /agent-runs` com filtros/dashboards.
- `output_type` `CLASSIFICATION` e `JSON` (as colunas existem; só `TEXT` é executado agora).
- Catálogo `PUBLIC` entre empresas na prática (coluna `visibility` existe; regra do manifesto respeitada na API).
- Tela de gestão de agentes no frontend (gestão via API/SQL nesta entrega).

## 4. Anti-objetivos

- Falha do LLM **nunca** pode afetar a transcrição: a transcrição conclui `DONE` independentemente.
- Não chamar o LLM dentro da transação de conclusão da transcrição nem no listener Kafka.
- Nenhum dado de uma empresa visível para outra (sempre filtrar por `companyId` do JWT).
- Não cachear modelos/prompt de forma que exija restart para refletir mudança.

## 5. Abordagens consideradas

| | Abordagem | Trade-off |
|---|---|---|
| **A (escolhida)** | Fallback no nosso código: executor itera os `llm_model` ativos por prioridade, uma requisição por modelo | Controle total sobre quais erros trocam de modelo, registra qual modelo respondeu, testável sem rede; custo extra de latência só quando há falha |
| B | Fallback nativo do OpenRouter (campo `models` na requisição) | Uma requisição só, mas depende de enviar campo extra pelo Spring AI e dá menos controle |

Escopo: escolhido o **recorte 2** (núcleo + API de gestão) entre: só núcleo / núcleo+gestão / atalho fora do
modelo de agentes (descartado por ir contra o objetivo de iniciar a Fase 2).

## 6. Decisões do usuário

- Resumo = primeiro agente da plataforma no modelo do manifesto.
- Recorte 2 (núcleo + CRUD `/agents`).
- Roda **ao fim da transcrição** só para empresas com vínculo em `company_agent_auto`.
- Fallback A (no nosso código), até 3 modelos **da plataforma** (globais, não por agente) com prioridade no banco.
- Modelos e prioridade só são alterados por `ROLE_SAAS_SUPPORT` e acima; **nunca são mostrados** a usuários de
  empresa. Empresas criam agentes (prompts), mas os modelos que executam são sempre os da plataforma.
- Prompt e modelos no banco, troca sem restart.
- Frontend: bloco recolhível por agente com o nome do agente, não um campo "resumo" fixo.
- Spring AI com cliente OpenAI apontando `base-url` para o OpenRouter.

## 7. Design

### 7.1 Dados (scripts manuais em `src/main/resources/db/migration/`, registrados em `docs/db-migrations-log.md`)

**`agent`** — conforme manifesto:
`id`, `owner_company_id` (NULL = plataforma), `name`, `description`, `prompt` (TEXT), `output_type`
(`TEXT`|`CLASSIFICATION`|`JSON`), `output_labels` (JSON NULL), `output_schema` (JSON NULL), `visibility`
(`PRIVATE`|`PUBLIC`), `version` INT, `active` BOOL, `created_at`, `updated_at`.
Diferença do manifesto: **sem coluna `model`** — modelos são globais, em `llm_model`.

**`llm_model`** (novo, global da plataforma):
`id`, `model` (id OpenRouter, VARCHAR(100)), `priority` INT (1 = primeiro), `active` BOOL, `updated_at`.
`UNIQUE(priority)`, `UNIQUE(model)`. No máximo 3 ativos (validado na API).

**`company_agent_auto`**: `company_id`, `agent_id`, `created_at`; PK `(company_id, agent_id)`.

**`agent_run`** — conforme manifesto + campos de modelo/custo:
`id`, `company_id`, `agent_id`, `agent_version`, `transcription_id`, `trigger` (`AUTO`|`ON_DEMAND`),
`status` (reusar os estados de `TranscriptionStatus`: PENDING/PROCESSING/RETRY/DONE/FAILED), `attempts`,
`next_attempt_at`, `last_error`, `result_text` (MEDIUMTEXT), `result_json`, `result_labels`,
`model_used` (modelo que respondeu), `prompt_snapshot` (TEXT — cópia do prompt usado, para auditoria), `input_tokens`, `output_tokens`, `cost` DECIMAL(15,6),
`created_at`, `updated_at`.
`UNIQUE(transcription_id, agent_id, agent_version)` (idempotência), índice `(status, next_attempt_at)`,
índice `(transcription_id)`.

**Seed** (script separado `seed_agent_resumo.sql`): agente plataforma "Resumo da chamada", `TEXT`, `PRIVATE`,
`version 1`, prompt inicial em pt-BR; `llm_model` prioridade 1 = muse ember 1.1, 2 = glm 5.3 (ids exatos do
OpenRouter a confirmar pelo usuário antes de rodar). **Só dois modelos no seed**; o 3º entra depois via API. Vínculos `company_agent_auto` são inseridos por empresa.

### 7.2 Fluxo

1. `TranscriptionCompletionService.complete` (mesma transação): após `markDone` e `usage_record`, chama
   `AgentRunService.enqueueAutoRuns(companyId, transcriptionId, now)`, que insere um `agent_run` `PENDING`
   (`trigger=AUTO`, `agent_version` atual) por agente `active` vinculado à empresa. Só INSERT — sem rede.
2. `AgentRunScheduler` → `AgentRunProcessor.processDueTasks()`: `resetStale`, `findDue`, claim atômico,
   virtual threads com `Semaphore(maxConcurrency)` — mesmo desenho de `TranscriptionProcessor`.
3. `processOne`: carrega agente (versão atual) e os `llm_model` ativos **do banco a cada execução** (troca a
   quente), carrega as falas da transcrição (`TurnService`) e chama `AgentExecutor`.
4. `AgentExecutor.execute(agent, platformModels, transcriptText)`:
   - Mensagem system = `agent.prompt`; mensagem user = transcrição formatada por locutor.
   - Para cada modelo em ordem de `priority`: `chatModel.call(Prompt(..., OpenAiChatOptions.model(m)))`.
     - Sucesso com conteúdo não vazio → retorna `(texto, modelo, tokens, custo)`.
     - Erro **retentável** (5xx, 429, timeout, IO, resposta vazia) → log e próximo modelo.
     - Erro **4xx de requisição** (≠429) → também passa ao próximo modelo (pode ser específico do modelo, p.ex.
       id inválido ou contexto excedido), mas é marcado não-retentável.
   - Todos falharam → `AgentExecutionFailedException(retryable = algum erro foi retentável)`.
5. Conclusão (`AgentRunCompletionService`, transação): `markDone` com resultado/modelo/tokens/custo +
   `UsageService.recordAgentRun(companyId, runId, model, inputTokens, outputTokens, cost, now)`.
6. Falha: `RETRY` com backoff do `RetryPolicy` existente ou `FAILED` (mesma lógica de `registerFailure`).

Se o agente foi desativado ou o vínculo removido entre o enqueue e a execução, o run vai a `FAILED` com
`last_error` explicativo (não executa).

### 7.3 Spring AI / OpenRouter

- Dependência `org.springframework.ai:spring-ai-starter-model-openai` (BOM Spring AI 2.x compatível com Boot 4.1;
  confirmar versão via Context7).
- `application.yml`: `base-url: https://openrouter.ai/api/v1`, `api-key: ${OPENROUTER_API_KEY}`; modelo default
  irrelevante (sempre sobrescrito por requisição). Timeout configurável (`agents.llm-timeout`, padrão 60s).
- **Custo:** OpenRouter devolve `usage.cost` (USD) na resposta. Extrair do `usage.getNativeUsage()` (no SDK
  oficial OpenAI, campos extras ficam em `_additionalProperties()`). Se não for possível obtê-lo pelo Spring AI,
  plano B: consultar `GET /api/v1/generation?id={responseId}` do OpenRouter. `cost` é nullable — ausência de custo
  **não** falha o run.
- Properties `AgentProperties` (`agents.*`): `enabled`, `batch-size`, `max-concurrency`, `stuck-timeout`,
  `poll-interval`, `llm-timeout`, `max-attempts` (ou reutilizar `RetryPolicy` parametrizado).

### 7.4 API

Autorização conforme manifesto: agentes da plataforma (`owner_company_id NULL`) → `ROLE_SAAS_ADMIN`; agentes
da empresa → `ROLE_COMPANY_ADMIN` da própria empresa.

| Método | Rota | Descrição |
|---|---|---|
| GET | `/agents` | Agentes da empresa + plataforma + `PUBLIC`, e se está no automático da empresa (sem modelos) |
| GET | `/agents/{id}` | Detalhe (sem modelos) |
| POST | `/agents` | Cria (nome, descrição, prompt, output) |
| PUT | `/agents/{id}` | Edita prompt/nome/descrição/active; **incrementa `version`** se prompt ou output mudarem |
| DELETE | `/agents/{id}` | Soft delete (`active=false`); runs antigos permanecem |
| PUT/DELETE | `/agents/{id}/auto` | Liga/desliga o agente no automático da empresa do JWT |
| GET/PUT | `/internal/llm-models` | Lista/substitui a lista ordenada (1–3) de modelos da plataforma — `ROLE_SAAS_SUPPORT`+ |

`GET /transcriptions/{id}` e `/by-cdr/{uniqueId}` ganham `agentRuns: [{ id, agentId, agentName, agentVersion,
status, resultText, createdAt }]` (custo e modelo **não** vão para o front de empresa; ficam em `/internal/*`).

### 7.5 Frontend (Angular 19)

No detalhe da chamada (onde já aparece a transcrição — `frontend/src/app/pabx/report/`), abaixo/ao lado da
transcrição: um painel recolhível (fechado por padrão) por `agentRun` com `status = DONE`, título = `agentName`,
corpo = `resultText` (texto preservando quebras). Runs `PENDING/PROCESSING/RETRY` mostram "Em processamento";
`FAILED` não aparece (ou aparece discreto — decisão do builder). Atualizar `transcription.service.ts` e tipos.

### 7.6 Testes

Seguindo o padrão do projeto (`./tests.sh`, H2 nos testes, MockK): executor com `ChatModel` mockado cobrindo
fallback (1º falha 5xx → 2º responde; todos falham; 4xx), processor (claim, retry, stale), enqueue só com vínculo
ativo, versionamento no PUT, `/internal/llm-models` restrito a `ROLE_SAAS_SUPPORT`+ e modelos ausentes nas respostas de `/agents`, autorização por papel/empresa, DTO de transcrição com `agentRuns`.

### 7.7 Decisões após revisão

- **Automático:** `PUT/DELETE /agents/{id}/auto` pode ser chamado por `ROLE_COMPANY_ADMIN` (e acima) para a
  **própria empresa do JWT**, em qualquer agente que a empresa pode usar (plataforma, próprio ou `PUBLIC`).
  Editar o agente continua restrito ao dono. *(decisão do usuário)*
- **Auditoria:** cada `agent_run` guarda `prompt_snapshot` e `model_used`; sem tabela de histórico de versões.
  *(decisão do usuário)*
- **Sem backfill:** chamadas transcritas antes do vínculo não recebem resumo; virá com a execução sob demanda.
  *(decisão do usuário)*
- **Custo:** controle interno em USD, não base de faturamento (manifesto); `cost` nulo não falha o run e o plano B
  (`/generation`) só é implementado se o custo não vier pelo Spring AI. *(decisão do builder, respaldada no manifesto)*

## 8. Restrições

- Spring Boot 4.1.1 / Kotlin 2.3 / JDK 25 / Jackson 3; Context7 antes de usar APIs do Spring AI 2.
- Migrations são scripts manuais (sem Flyway) + registro em `docs/db-migrations-log.md`.
- Trabalhar na branch de feature a partir de `dev`; nada em `main`.
- Atualizar `MANIFESTO.md` (agent sem `model`, nova `llm_model` global, colunas de custo em `agent_run`).

## 9. Deixado ao builder

- Nomes exatos de classes/pacote (`br.com.vipsolutions.vipia.agent`), formato da transcrição enviada ao LLM.
- Texto inicial do prompt de resumo (pt-BR, objetivo, tópicos: motivo, pontos-chave, encaminhamentos).
- Como o painel trata runs `FAILED`.
- Ids exatos dos modelos no OpenRouter: **confirmar com o usuário** antes do seed.
