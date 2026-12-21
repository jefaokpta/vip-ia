# Agentes de IA

Um **agente** é um prompt que o vip-ia executa num LLM (via OpenRouter) para analisar chamadas. Existem dois tipos, escolhidos na
criação (depois de criado, o agente não muda de tipo):

| Tipo | Quando roda | O que recebe | Onde aparece o resultado |
| --- | --- | --- | --- |
| **Por chamada** | Ao fim da transcrição de cada gravação, se estiver no automático da empresa | A transcrição da chamada, com as falas separadas por locutor | Detalhe da chamada ("Análise de Agentes") e coluna Análise |
| **Proativo** | Nas horas e dias marcados (horário de Brasília) | As respostas de **outro agente** (o agente de origem) nas chamadas do dia | Tela inicial, acima de Minhas Chamadas |

Exemplo: o agente por chamada **Resumo** resume cada ligação. Um proativo "Assuntos do dia", com origem no Resumo e
marcado para 8h, 10h, 12h, 14h, 16h e 18h de segunda a sexta, responde a cada duas horas "quais são os assuntos mais
falados?" sobre os resumos do dia.

## Fluxo do agente por chamada

```mermaid
flowchart TD
    A[CDR com gravação chega pelo Kafka] --> B[Transcrição ElevenLabs]
    B --> C{Transcrição concluída}
    C --> D[Busca agentes no automático da empresa]
    D --> E{Direção do automático casa com a chamada?}
    E -->|INBOUND / OUTBOUND / Ambas| F[agent_run PENDING]
    E -->|não| Z[Não roda]
    F --> G[Processador: system prompt + transcrição + prompt do agente]
    G --> H[LLM com fallback de modelos e teto de preço]
    H -->|ok| I[DONE: resultado + custo em usage_record]
    H -->|erro| J[RETRY com backoff ou FAILED]
```

1. **Enfileiramento** (`AgentRunService.enqueueAutoRuns`): ao concluir a transcrição, cria uma execução para cada
   agente ativo, visível à empresa e ligado no automático para a direção da chamada (`userfield` INBOUND ou
   OUTBOUND; a opção **Ambas** vale para as duas).
2. **Execução** (`AgentRunProcessor`): a cada 10 s pega as execuções vencidas. Monta as mensagens nesta ordem, para
   aproveitar o prompt cache do OpenRouter:
   1. System prompt da plataforma (por chamada);
   2. Transcrição ("Pessoa A: …", "Pessoa B: …");
   3. Prompt do agente.
3. **Resultado**: texto em Markdown, mostrado no detalhe da chamada em um painel recolhível por agente.

## Fluxo do agente proativo

```mermaid
flowchart TD
    A[A cada minuto] --> B{Agente proativo ativo com a hora e o dia atuais marcados?}
    B -->|sim| C[proactive_run PENDING - uma por empresa que ligou, agente, dia e hora]
    C --> D[Respostas DONE do agente de origem nas chamadas de 00h até a hora marcada]
    D -->|nenhuma| E[DONE sem chamar o LLM: Sem respostas analisadas]
    D -->|origem inativa ou invisível| X[FAILED com mensagem]
    D -->|até 500, as mais recentes| F[System prompt proativo + blocos Chamada HH:MM + prompt do agente]
    F --> G[LLM com fallback e teto de preço]
    G --> H[DONE: resultado + custo em usage_record]
```

1. **Agendamento** (`ProactiveRunEnqueuer`): a cada minuto cria a execução da hora atual para os proativos que
   marcaram essa hora e esse dia, uma por empresa que os ligou. A chave única (empresa, agente, dia, hora) garante uma execução só, mesmo com várias
   instâncias. Horas perdidas com o serviço parado não são recuperadas.
2. **Janela**: sempre **desde 00h do dia** até a hora marcada. Às 18h, entra o dia inteiro até as 18h.
3. **Coleta** (`ProactiveSourceRepository`): respostas concluídas do agente de origem, só da empresa, pela hora de
   início da chamada. Cada resposta conta (uma chamada com duas gravações conta duas), de qualquer versão do agente.
   Acima de 500, envia as 500 mais recentes e guarda o total.
4. **Execução** (`ProactiveRunProcessor`): system prompt proativo → respostas ("Chamada 09:00 — …") → prompt do
   agente. O proativo **não** usa o system prompt por chamada, porque não recebe transcrição.

## Tela inicial (proativos)

Para **Supervisor ou acima com o módulo IA**, em empresa com o serviço IA. Todos os supervisores veem todos os
proativos da empresa.

- Um painel por proativo com o **resultado mais recente**, data e hora ("hoje às 10h" ou "16/12 às 18h") e
  "N respostas analisadas" (ou "considerou 500 de N respostas").
- Antes da primeira execução do dia, aparece a última que existir (por exemplo, a de ontem às 18h).
- Quando já há resultado de hoje, o link **"Ver fechamento de DD/MM"** mostra no próprio painel a última execução do
  último dia anterior que teve uma (na segunda, a de sexta).

## Relatório de chamadas (proativos)

Acima da primeira chamada de cada dia aparece o **último resumo com respostas** de cada proativo naquele dia, recolhido;
um clique abre o texto. Mesma regra de acesso da tela inicial. Dia sem resumo não mostra nada, e a linha some quando a
tabela é ordenada por duração ou custo, que mistura os dias. É histórico: proativo desligado continua aparecendo nos
dias em que rodou; o excluído, não.

## Quem pode o quê

| Ação | Quem |
| --- | --- |
| Ver a lista de agentes e o detalhe de um agente | Administrador da empresa, ou Supervisor+ com o módulo IA (só leitura) |
| Criar, editar, excluir, copiar, ligar/desligar automático | Administrador da empresa (só nos agentes da própria empresa) |
| Criar e excluir agentes de plataforma | SAAS_ADMIN (os fixos não podem ser excluídos) |
| Editar agentes de plataforma | SAAS_SUPPORT e SAAS_ADMIN |
| System prompts e modelos LLM | SAAS_SUPPORT e SAAS_ADMIN (menu IA → System Prompt / Modelos LLM) |

O menu **Serviços → IA → Agentes** só aparece se a empresa tem o serviço IA. O módulo de usuário **IA** é marcado no
cadastro do usuário (Novo/Editar usuário → Módulos).

### Visibilidade

- **Privado**: só a empresa dona vê.
- **Público**: todas as empresas veem, mas só a dona edita ou exclui. As outras podem **Copiar**, criando uma cópia
  privada e editável.
- **Plataforma**: agentes sem empresa dona (como o Resumo), visíveis a todas.
- **Proativo** segue as mesmas regras. Para ser público, o agente de origem também precisa ser público ou da
  plataforma. Outra empresa pode ligá-lo como está (mesmo prompt, origem, horários e dias) ou copiá-lo; a cópia nasce
  desligada, para revisão.
- Cada empresa que liga um proativo tem a própria execução, só com as chamadas dela; o resultado aparece só na tela
  inicial dela e o custo é registrado para ela.

### Agentes padrão (sem configuração)

Dois agentes da plataforma são fixos: **Resumo da chamada** (id 1) e **Assunto mais falado do dia** (id 2, proativo com
origem no resumo). Toda empresa com o serviço IA começa com os dois ativados, na primeira ligação recebida ou na primeira
vez que alguém com o módulo IA abre a lista de agentes.

- A ativação acontece **uma vez só** por empresa (`company_agent_defaults`). Se a empresa desligar, continua desligado.
- Não podem ser excluídos, desativados nem ficar privados. SAAS_SUPPORT e SAAS_ADMIN editam nome, descrição, prompt,
  horários e dias, e a mudança vale para todas as empresas.
- Para adaptar, a empresa pode **Copiar** o agente e desligar o original.

### Desativar ou excluir

- **Desativar** (Editar → **Ativo** desligado): o agente para de rodar, continua na lista como Inativo e pode ser
  reativado.
- **Excluir**: apaga o agente de vez e o tira do automático de todas as empresas. Os resultados por chamada já gerados
  continuam no detalhe das chamadas, com o nome do agente. Os resultados de um proativo excluído saem da tela inicial
  e do relatório de chamadas.
  Um proativo que usava o agente excluído como origem passa a falhar até receber outra origem.

## Como configurar

**Agente por chamada (exemplo: sentimento)**

1. IA → Agentes → Novo agente. Tipo: **Por chamada**.
2. Prompt, por exemplo "Classifique o sentimento do cliente e justifique em uma frase."
3. Na lista, coluna **Automático**: escolha **Entrada**, **Saída** ou **Ambas** (ou **Desativado**).

**Agente proativo (exemplo: assuntos do dia)**

1. IA → Agentes → Novo agente. Tipo: **Proativo**.
2. Prompt: "Quais são os assuntos mais falados?"
3. **Agente de origem**: um agente por chamada que já esteja no automático (por exemplo, o Resumo). Para analisar só
   chamadas de entrada, escolha um agente de origem cujo automático esteja em **Entrada**.
4. **Horários** (01h a 23h) e **Dias da semana**.
5. O proativo novo já nasce ligado na empresa dona. Na lista, a coluna **Automático** tem **Ativado / Desativado**; se o
   agente de origem estiver desativado na empresa, a tela oferece ligar os dois (a origem entra como **Ambas**).

## Modelos, preço e custo

- **Modelos** (IA → Modelos LLM): até 3 modelos do OpenRouter em ordem de prioridade. Se um falhar, tenta o próximo
  (fallback). Vale para todos os agentes de todas as empresas.
- **Teto de preço**: preço máximo de entrada e de saída por milhão de tokens (padrão US$ 0,15 / US$ 0,40), enviado
  como `provider.max_price`. O OpenRouter só usa provedores dentro do teto; se nenhum couber, passa ao próximo modelo.
- **Custo**: cada execução grava tokens e custo em `usage_record` (`AGENT_RUN` ou `PROACTIVE_RUN`), com 10 casas
  decimais.

## Falhas e tentativas

| Situação | O que acontece |
| --- | --- |
| Erro temporário do LLM (timeout, 429, 5xx) | RETRY com backoff exponencial (1 min, 2 min, 4 min…), até 6 tentativas |
| Todos os modelos falharam sem erro temporário | FAILED |
| Execução presa em processamento há mais de 5 min | Volta para a fila como nova tentativa |
| Agente por chamada desativado ou desligado do automático antes de rodar | FAILED ("Agente inativo ou desvinculado") |
| Transcrição sem falas | FAILED |
| Proativo sem respostas no dia | DONE, "Sem respostas analisadas até HH" (LLM não é chamado) |
| Proativo desativado ou desligado do automático antes de rodar | FAILED ("Agente proativo inativo ou desligado") |
| Agente de origem desativado, excluído ou invisível | FAILED; o painel mostra "Não foi possível gerar: …" |

No detalhe da chamada, execuções com falha ficam ocultas; em andamento aparecem como "Em processamento".

## Referência técnica

| Parte | Arquivo |
| --- | --- |
| CRUD de agentes e regras do proativo | `vip-ia` `agent/api/AgentApiService.kt`, `AgentController.kt` |
| Automático por empresa e direção | `vip-ia` `agent/CompanyAgentAutoRepository.kt`, `AgentRunService.kt` |
| Execução por chamada | `vip-ia` `agent/AgentRunProcessor.kt` |
| Chamada ao LLM, fallback e teto de preço | `vip-ia` `agent/executor/AgentExecutor.kt` |
| Agendamento e execução proativa | `vip-ia` `agent/proactive/ProactiveRunEnqueuer.kt`, `ProactiveRunProcessor.kt` |
| Resultados da tela inicial | `vip-ia` `agent/proactive/ProactiveRunController.kt` (`GET /proactive-runs/latest`) |
| System prompts (por chamada e proativo) | `vip-ia` `agent/PlatformPromptRepository.kt`, `agent/api/PlatformPromptController.kt` |
| Módulo de usuário IA no token | `vip-pabx-manager` `user/ModuleEnum.kt`, `company/ServiceEnum.kt` |
| Telas de agentes | `frontend` `src/app/ia/` |
| Análise no detalhe da chamada | `frontend` `src/app/pabx/report/agent-runs.component.ts` |
| Painel da tela inicial | `frontend` `src/app/ia/proactive-results.component.ts` |

**Banco:** os scripts ficam em `vip-ia/src/main/resources/db/migration/` e o histórico do que já rodou em produção está
em `vip-ia/docs/db-migrations-log.md`.

**Deploy:** vip-pabx-manager, vip-ia e frontend juntos. Usuários já logados precisam entrar de novo para o token
trazer o módulo IA.
