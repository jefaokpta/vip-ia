# Agente proativo — design

## Intenção

Hoje os agentes rodam por chamada (ao fim da transcrição). O supervisor quer um retrato do dia sem abrir chamada por
chamada: um agente que roda em horários marcados, lê as respostas que **outro agente** já produziu nas chamadas do dia
(ex.: os resumos) e responde a uma pergunta agregada (ex.: "Quais são os assuntos mais falados?"). O resultado mais
recente aparece na tela inicial, acima de Minhas Chamadas, para usuários a partir de Supervisor.

## Objetivos

- Novo tipo de agente: **Proativo** (os atuais passam a ser "Por chamada").
- Agendamento simples: grade de horas cheias (00h–23h) + dias da semana, horário de Brasília.
- Fonte: **um** agente de origem escolhido pelo administrador, qualquer agente "Por chamada" visível à empresa
  (Resumo, sentimento, etc.).
- Cada execução analisa as respostas `DONE` do agente de origem nas chamadas **desde 00h do dia** até a hora da execução.
- Prompt de sistema próprio da plataforma para o modo proativo.
- Tela inicial: um painel recolhível por agente proativo, mostrando só a execução mais recente.

## Não objetivos

- Histórico de execuções na tela inicial (fica para depois).
- Proativo lendo outro proativo.
- Compartilhar ou copiar agente proativo (é sempre PRIVATE).
- Direção de chamada no proativo: o filtro entrada/saída é o do automático do agente de origem.
- Horários avulsos (ex.: 17h30) ou fuso por empresa.

## Anti-objetivos

- Não pode alterar o comportamento dos agentes por chamada (`agent_run`, detalhe da chamada, coluna Análise).
- Uma mesma execução não pode rodar duas vezes, mesmo com mais de uma instância do vip-ia.

## Abordagens consideradas

- **A. Tabela `proactive_run` própria + processador no padrão do `AgentRunProcessor`** — escolhida. Reaproveita fila no
  banco, tentativas, fallback de modelos, teto de preço e `usage_record`; separa o que é por horário do que é por chamada.
- B. Reaproveitar `agent_run` com trigger `SCHEDULED` e transcrição opcional — mexe no núcleo em produção e obriga todas
  as consultas por transcrição a filtrar esses registros.
- C. Quartz / cron dinâmico do Spring — dependência a mais e sem ganho sobre A; duplicidade entre instâncias exigiria
  cuidado extra.

## Como funciona (decidido)

### Dados (vip-ia)

- `agent` ganha:
  - `kind` VARCHAR(20) NOT NULL DEFAULT 'PER_CALL' (`PER_CALL` | `PROACTIVE`);
  - `source_agent_id` BIGINT NULL (só PROACTIVE);
  - `schedule_hours` VARCHAR(100) NULL (CSV de 0–23, ex.: "8,10,12,14,16,18");
  - `schedule_days` VARCHAR(30) NULL (CSV de dias ISO 1–7, ex.: "1,2,3,4,5").
- Nova tabela `proactive_run`: `company_id`, `agent_id`, `agent_version`, `run_date` (DATE, Brasília), `run_hour` (INT),
  `status`, `attempts`, `next_attempt_at`, `last_error`, `result_text`, `source_count` (respostas enviadas),
  `source_total` (respostas existentes), `model_used`, `prompt_snapshot`, tokens, `cost`, `created_at`, `updated_at`.
  Chave única `(agent_id, run_date, run_hour)`.
- `platform_prompt` passa a ter duas linhas: a atual (por chamada) e a do modo proativo. Texto inicial do proativo:
  "Você receberá respostas de um agente sobre várias chamadas telefônicas do dia, uma por bloco. Responda sempre em
  português do Brasil."

### Execução

1. **Agendador** (a cada minuto, `@Scheduled`, desligável como os atuais): para a hora atual de Brasília, insere
   `PENDING` para cada agente PROACTIVE ativo cujo `schedule_hours` contém a hora e `schedule_days` contém o dia.
   O INSERT é idempotente pela chave única. Não recupera horários perdidos com o serviço fora do ar.
2. **Processador**: pega `PENDING` vencidos (mesma lógica de tentativas do `AgentRunProcessor`), e:
   - busca as respostas `DONE` do agente de origem da empresa cuja transcrição tem `call_start_time` entre 00h de
     `run_date` e `run_hour`:00 (Brasília), mais recentes primeiro, **até 500**; grava `source_count` e `source_total`;
   - sem respostas: `DONE` com `source_count = 0`, sem chamar o LLM;
   - origem inativa ou invisível para a empresa: `FAILED` com mensagem clara;
   - mensagens: `[SystemMessage(prompt proativo)]` → `UserMessage(blocos: "Chamada HH:MM — <resposta>")` →
     `UserMessage(prompt do agente)`. Respostas LABELS/JSON vão como texto;
   - registra custo em `usage_record` como os demais.

### API (vip-ia)

- CRUD de agentes aceita `kind`, `sourceAgentId`, `scheduleHours`, `scheduleDays`. Validação: PROACTIVE exige origem
  PER_CALL visível à empresa, ao menos uma hora e um dia; PROACTIVE é sempre PRIVATE; não pode ligar automático por
  chamada; copiar fica bloqueado.
- `GET /proactive-runs/latest`: para cada agente proativo ativo da empresa (todos, não só de quem criou), a execução
  mais recente (DONE ou FAILED), com nome do agente, data e hora, `sourceCount`/`sourceTotal` e resultado. Quando essa
  execução é de hoje, vem também `previousDay`: a última execução DONE do dia anterior mais recente que tenha alguma.
  Acesso: Supervisor+ com módulo IA ou administrador (mesma regra de leitura dos agentes).
- Prompt proativo: GET/PUT `/internal/platform-prompt/proactive`, SAAS_SUPPORT/SAAS_ADMIN.

### Frontend

- Formulário do agente: campo **Tipo** (Por chamada / Proativo). Proativo mostra **Agente de origem** (seleção única,
  só PER_CALL), grade de **horas** (00–23) e **dias da semana**; esconde visibilidade e tipo de saída (sempre texto).
- Lista de agentes: coluna Automático mostra os horários para proativos.
- Tela System Prompt: segundo campo "System prompt dos agentes proativos".
- Tela inicial (`my-calls.dashboard`): acima de Minhas Chamadas, para Supervisor+ com módulo IA e serviço IA, um painel
  recolhível por agente proativo com o resultado em Markdown (mesmo renderizador do detalhe), "gerado às HH:MM" e
  "N respostas analisadas" (ou "considerou 500 de N"); sem respostas: "Sem respostas analisadas até HH:MM"; FAILED:
  mensagem de erro. Sem agentes proativos: nada é mostrado.
- Data e hora sempre visíveis: "hoje às 14h" ou "16/12 às 18h". Antes da primeira execução do dia, o painel mostra a
  última execução (ex.: a de ontem às 18h).
- Quando já há execução de hoje, o painel tem o link **"Ver fechamento de 16/12"**, que mostra no próprio painel o
  resultado do `previousDay` (com link de volta para o de hoje).

## Decisões do usuário (após revisão do construtor)

- Todos os supervisores com módulo IA veem todos os proativos da empresa.
- Mostrar a última execução com data e hora; havendo execução de hoje, sempre um link para o último resultado do dia
  anterior.

## Decisões do autor (após revisão do construtor)

- **Link do dia anterior**: abre no próprio painel (alterna entre hoje e o fechamento anterior), sem nova tela.
  "Dia anterior" = o último dia com execução DONE antes de hoje (segunda-feira mostra a sexta).

- **Grade de horas 01h–23h**: 00h não é oferecida, porque a janela 00h→00h seria sempre vazia.
- **Ciclo de vida**: desativar ou tornar invisível o agente de origem não é bloqueado; o proativo passa a falhar com
  mensagem clara. Mudar o `kind` de um agente que é origem de algum proativo ativo é bloqueado (400). Desativar o
  proativo esconde o painel.
- **Sem proativo de plataforma**: só o administrador da empresa cria; `owner_company_id` é sempre a empresa.
- **Contagem**: cada resposta `DONE` do agente de origem conta (uma por gravação), de qualquer versão do agente. O
  painel diz "N respostas analisadas".
- **Fuso**: `call_start_time` é gravado como `Instant` (UTC, vindo do epoch do CDR); a janela é calculada em
  America/Sao_Paulo e convertida para UTC na consulta.

## Fica para quem implementar

- Nomes de classes/arquivos, índices da `proactive_run`, intervalo do processador.
- Layout exato da grade de horas e dias.
- Migrações e registro em `docs/db-migrations-log.md`.
