# System prompt da plataforma para os agentes

## Intenção
O usuário da empresa escreve só a tarefa do agente. A plataforma explica a entrada (transcrição com locutores) e o
idioma, e monta o request para aproveitar o prompt cache do OpenRouter.

## Decidido pelo usuário
- Texto inicial: "Você receberá a transcrição de uma chamada telefônica, com as falas separadas por locutor. Responda sempre em português do Brasil."
- Ordem do request: 1º system prompt da plataforma, 2º transcrição, 3º prompt do agente — o prefixo (plataforma +
  transcrição) é o mesmo para todos os agentes da mesma chamada, então é reaproveitado pelo cache.
- Fica no banco (troca sem reiniciar), editável só por `ROLE_SAAS_SUPPORT`/`ROLE_SAAS_ADMIN`, invisível para empresas.

## Design
- Tabela `platform_prompt` (linha única `id = 1`: `content TEXT NOT NULL`, `updated_at`), script `create_platform_prompt.sql` com o texto inicial; registrado em `docs/db-migrations-log.md`.
- API `GET`/`PUT /internal/platform-prompt` (`{ "content": "..." }`), mesmo padrão de `LlmModelController`; `PUT` com conteúdo em branco é aceito e desliga o prefixo.
- `AgentExecutor.execute(platformPrompt, transcript, agentPrompt, models)` monta `[SystemMessage(platform), UserMessage(transcript), UserMessage(agentPrompt)]`; sem platform prompt (em branco), omite a SystemMessage.
- `prompt_snapshot` = platform prompt + `\n\n` + prompt do agente (a transcrição já está na tabela de transcrição).
- O agente "Resumo da chamada" (seed e banco local) perde a frase de abertura, que agora vem da plataforma.

## Abordagens consideradas
- **Banco (escolhida)**: troca sem restart, coerente com `llm_model`.
- Propriedade em `application.yml`: mais simples, mas exige restart — contra o motivo de ter modelos no banco.
- Uma só UserMessage com transcrição + prompt: mesmo efeito de cache, mas mistura dado e instrução; mensagens separadas deixam o limite claro.

## Fora de escopo
Tela no frontend para editar o system prompt (por ora via API/SQL).
