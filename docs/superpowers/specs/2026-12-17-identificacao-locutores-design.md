# Identificação dos locutores — design

## Intenção

As transcrições mostram "Pessoa A/B/C". Na maioria das chamadas as pessoas dizem o nome. Um pedido ao LLM identifica
quem é cada locutor, para que os agentes recebam "Alice: …" (resumos e análises mais úteis, inclusive no proativo) e
o usuário veja "Alice (Pessoa A)" no detalhe da chamada, deixando claro que o nome foi inferido.

## Objetivos

- Identificar os nomes uma vez por gravação, no momento em que a primeira execução de agente dessa gravação é
  processada.
- Guardar um mapa locutor → nome na transcrição, sem alterar a resposta bruta da ElevenLabs.
- Agentes por chamada recebem os nomes no lugar de "Pessoa A" quando identificados.
- Detalhe da chamada mostra "Alice (Pessoa A)"; não identificado continua "Pessoa A".
- Prompt de identificação editável, na tabela `platform_prompt`.

## Não objetivos

- Identificar gravações sem nenhum agente no automático (continuam "Pessoa A", sem custo).
- Nova tentativa automática de identificação que falhou.
- Editar nomes manualmente na tela.

## Anti-objetivos

- Nunca inventar nome: na dúvida, o locutor fica sem nome.
- A identificação nunca impede o agente de rodar.
- Duas execuções da mesma gravação não pagam a identificação duas vezes.

## Abordagens

- **A. Dentro do `AgentRunProcessor`** — escolhida pelo usuário: ao chegar a vez da execução, identifica se ainda
  não foi feito, depois roda o agente.
- B. Fila própria de identificação antes dos agentes — mais uma fila e processador; foge do momento pedido.

## Como funciona (decidido)

### Dados

- `transcription` ganha `speaker_names` (JSON/TEXT, nulo) e `speaker_status` (VARCHAR: nulo = não tentado,
  `PROCESSING`, `DONE`, `FAILED`) e `speaker_status_at`.
- `platform_prompt` linha 3: prompt de identificação, editável na tela System Prompt (terceiro bloco). Texto inicial:

  > Identifique o nome de cada locutor da transcrição a seguir. Use apenas nomes que a própria pessoa diz ou pelos
  > quais é chamada na conversa; não deduza nem invente. Se não tiver certeza, use null. Responda somente com um
  > JSON no formato {"0": "Nome", "1": null}, usando o número do locutor (Pessoa A = 0, Pessoa B = 1, …).

### Execução (no `AgentRunProcessor`, antes de montar o prompt do agente)

1. Se `speaker_status` é DONE ou FAILED: usa o mapa (ou nenhum) e segue.
2. Se é nulo: reivindica atomicamente (UPDATE … SET PROCESSING WHERE status IS NULL). Quem conseguiu:
   - chama o executor com o prompt de identificação como system e a transcrição ("Pessoa A: …") como conteúdo,
     com o mesmo fallback de modelos e teto de preço;
   - extrai o primeiro objeto JSON da resposta; mantém só chaves que são locutores existentes e nomes não vazios
     (até 60 caracteres); grava `speaker_names` e DONE; registra custo em `usage_record` tipo `SPEAKER_ID`;
   - qualquer erro (LLM, JSON inválido): FAILED, sem nova tentativa.
3. Se outra execução está em PROCESSING: espera até 30 s (checando a cada 1 s); passado isso, segue sem nomes.
   PROCESSING parado há mais de 5 min é tratado como FAILED.
4. Transcrição para o agente: "Alice: …" para locutores com nome, "Pessoa B: …" para os demais.
   O `prompt_snapshot` do agente não muda.

### API e frontend

- A resposta da transcrição no detalhe ganha `speakerNames` (mapa número → nome).
- `speakerLabel` mostra "Alice (Pessoa A)" quando há nome.
- Tela System Prompt: terceiro bloco "Prompt de identificação dos locutores" (`/internal/platform-prompt/speakers`).

## Decisões do autor

- Prompt de identificação em branco: identificação desligada (status fica nulo, agentes seguem com "Pessoa A").
- Locutor com nome repetido para dois números é aceito como veio.
