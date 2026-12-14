# Troca da Deepgram pela ElevenLabs na transcrição do vip-ia

*   **Author:** jefaokpta
*   **Status:** Approved
*   **Date:** 2026-12-14
*   **Revisão:** revisão EGM consolidada em 2026-12-14 (`vip-ia/consolidated_review_report.md`); achados aplicados.

--------------------------------------------------------------------------------

## Overview

O vip-ia recebe CDRs pelo Kafka, baixa do S3 a gravação MP3 da chamada (mono, com as duas pessoas no mesmo canal) e transcreve o áudio. A tela de detalhes da chamada vai mostrar a transcrição como uma linha do tempo, com cada falante de um lado.

Este design remove a Deepgram e passa a usar o ElevenLabs Scribe v3 (`POST /v1/speech-to-text`, `model_id=scribe_v3`) em modo síncrono. O fluxo de tarefas atual (scheduler, retry, recuperação de tarefas travadas) continua o mesmo. O vip-ia não está em produção, por isso o banco muda sem migração: a tabela `transcription_utterance` sai e entra a coluna `raw_response`, com o JSON da ElevenLabs.

Neste documento, **v1** é esta entrega (transcrição) e **v2** é a fase seguinte, com análises por LLM via OpenRouter.

**Solução:** um novo `ElevenLabsTranscriptionProvider`, atrás da interface `TranscriptionProvider` que já existe, envia o MP3 com `diarize=true`, `num_speakers=2` e `language_code=pt`. A resposta traz palavras soltas, cada uma com `speaker_id`. O JSON completo é guardado. A cada leitura do detalhe, o pacote `elevenlabs/` converte esse JSON para palavras num formato neutro, e um `TurnBuilder` agrupa essas palavras em turnos.

## The Problem

A linha do tempo precisa saber **quem falou cada trecho**, o que se chama diarização. A diarização da Deepgram estava ligada nos testes pela API e pela interface web, e mesmo assim errou o falante nas 30 chamadas conferidas ouvindo. Uma linha do tempo com falas do lado errado leva quem lê a conclusões erradas sobre a conversa. Na v2, o mesmo erro passaria para a análise por LLM.

A saída estudada antes era gravar cada perna da ligação num canal separado, o que exigia mudar a gravação no PABX e o pipeline de upload. Nas mesmas 30 gravações, o ElevenLabs `scribe_v3` acertou a diarização em cerca de 90% (conferência manual, ouvindo), usando o MP3 que já existe.

## Goals

*   **Trocar o provedor:** toda transcrição nova passa pela ElevenLabs `scribe_v3`. Não sobra no vip-ia nenhum código, dependência (`com.deepgram:deepgram-java-sdk`) ou configuração (`DEEPGRAM_API_KEY`) da Deepgram.
*   **Diarização orientada a dois falantes:**
    *   A requisição vai com `diarize=true` e `num_speakers=2`. A documentação da ElevenLabs chama `num_speakers` de número máximo, mas **na prática ele não é um teto**. Em 2026-12-14, uma gravação real de URA voltou com três falantes (`speaker_0`, `speaker_1` e `speaker_2`). O caso ficou registrado em `src/test/resources/elevenlabs/response-ivr-three-speakers.json`.
    *   O campo `speaker` é o número tirado de `speaker_id` (`speaker_0` → 0). Se vier só um falante, há só um valor; se vierem mais de dois, os valores vão como vieram, sem limite e sem remapear.
    *   Sugestão para o front: alternar os lados pela paridade (0 à esquerda, 1 à direita, 2 à esquerda).
*   **Turnos para a linha do tempo:** palavras seguidas do mesmo falante formam um turno. Um turno novo começa quando o falante muda ou quando há uma pausa maior que 1,5 s entre palavras. Itens do tipo `audio_event` ficam de fora.
*   **Guardar a resposta bruta:** o JSON completo fica salvo junto da transcrição. Assim, mudar a regra de agrupamento não exige pagar outra transcrição.
*   **Mesmo fluxo de tarefas:** os estados PENDING, PROCESSING, RETRY, DONE e FAILED, o backoff, o limite de 4 transcrições em paralelo e a recuperação de tarefas travadas funcionam como hoje. O timeout HTTP é de 300 s, menor que o `stuck-timeout` de 10 min, para que uma chamada lenta não seja tratada como travada.
*   **Uso registrado como controle interno:** cada transcrição concluída grava um `usage_record` com provider `ELEVENLABS` e `audio_seconds`. Esse registro não alimenta faturamento: a tarifação das chamadas é feita no vip-pabx-manager e a IA é vendida por assinatura. `cost` = `audio_seconds` × `elevenlabs.cost-per-hour` (padrão US$ 0,20, env `ELEVENLABS_COST_PER_HOUR`) ÷ 3600, com 6 casas. A tarifa foi conferida no painel da ElevenLabs em 2026-12-14: duas transcrições de 58,88 s e 13,22 s custaram US$ 0,0033 e US$ 0,00075. Nesse cálculo vale o preço da API, não o dos créditos do plano.
*   **Contrato da API:** `UtteranceResponse` perde o campo `confidence`, porque a ElevenLabs não informa confiança por turno. Os demais campos (`speaker`, `startSeconds`, `endSeconds`, `content`) não mudam. O front Angular tira as referências a `confidence` (dependência coordenada).
*   **Banco no formato novo:** a regra do AGENTS.md "nunca altere um `.sql` já existente" ganha uma exceção **só nesta mudança**, autorizada pelo autor porque o vip-ia não está em produção. Os SQL de `transcription` e `transcription_utterance` são editados ou apagados, e o `src/test/resources/schema.sql` acompanha.

## Non-Goals

*   **Webhook e URL pré-assinada do S3:** fora desta versão. Ver a Alternativa C e quando reabri-la.
*   **Gravar cada perna da ligação num canal separado:** descartado. Ver a Alternativa B.
*   **Identificar papel ou nome:** atendente e cliente não são identificados (`detect_speaker_roles`, `infer_speaker_names`). A e B não indicam papel.
*   **Tratar mais de dois falantes:** URA, música de espera ou uma terceira voz podem cair em A ou B, ou ganhar um falante próprio (2, 3…). Nos dois casos o dado passa adiante como veio, e a tela alterna os lados pela paridade. O vip-ia não junta nem renumera falantes.
*   **Custo exato pela fatura do fornecedor:** o `cost` é uma estimativa pela tarifa configurada. Ele não é conciliado com a fatura da ElevenLabs.
*   **Cache dos turnos:** fora da v1. Entra só se a medição mostrar lentidão no GET de detalhe.
*   **Dados antigos da Deepgram:** os dados de teste são apagados e o valor `DEEPGRAM` sai do `UsageProvider`.
*   **`numbers_format`:** não é enviado. Os números saem como a ElevenLabs escrever.
*   **Análise com LLM:** fica para a v2.
*   **Tela da linha do tempo:** é trabalho do front e fica fora deste design. Daqui o front só precisa remover `confidence`.

## Open Questions

*   Nenhuma. As decisões do autor de 2026-12-14 estão incorporadas.

## Critical User Journeys (CUJs)

### CUJ 1: A chamada gravada vira transcrição

*   **Given**: uma CDR com gravação chegou pelo Kafka, e o MP3 está em `recordings/{companyId}/{recordName}.mp3` no S3.
*   **When**: o scheduler encontra a tarefa, faz o claim, baixa o MP3 e chama a ElevenLabs.
*   **Then**: a linha `transcription` fica DONE, com `transcript`, `language`, `model`, `audio_seconds`, `provider_transcription_id` e `raw_response` preenchidos. Na mesma transação é criado um `usage_record` com provider `ELEVENLABS`.

### CUJ 2: Abrir os detalhes da chamada

*   **Given**: uma transcrição DONE da empresa do usuário logado.
*   **When**: o front chama o GET de detalhe por id, ou a busca por CDR.
*   **Then**: nos dois caminhos, a resposta traz `utterances` montados a partir do `raw_response`, com `speaker`, `startSeconds`, `endSeconds` e `content`. Uma transcrição de outra empresa responde 404.

### CUJ 3: Falha da ElevenLabs

*   **Given**: a ElevenLabs responde com erro, demora além do timeout ou a rede falha.
*   **When**: o provider recebe a falha.
*   **Then**:
    *   429, 408, 5xx, timeout e falha de rede: a tarefa vai para RETRY com backoff.
    *   401, 402 e 403 (chave, crédito ou permissão): a tarefa vai direto para FAILED, com log `error`.
    *   400 e 422 (áudio ou parâmetro inválido): a tarefa vai para FAILED.

## Technical Plan (Architecture)

### Fluxo

```text
Kafka CDR ──► IaCdrListener ──► transcription (PENDING)
                                      │
TranscriptionScheduler (PT10S) ──► TranscriptionProcessor
                                      │ claim → PROCESSING
                                      ▼
                     S3RecordingStorage.download() → bytes do MP3
                                      │
                                      ▼
            ElevenLabsTranscriptionProvider.transcribe(bytes)
              POST https://api.elevenlabs.io/v1/speech-to-text
              multipart: file, model_id=scribe_v3, language_code=pt,
                         diarize=true, num_speakers=2, tag_audio_events=false
              header: xi-api-key
                                      │ 200: corpo lido como String
                                      ▼
            TranscriptionCompletionService.complete()   [uma transação]
              markDone(..., raw_response = corpo original)
              usageService.recordTranscription(provider = ELEVENLABS)

Leitura (detalhe por id e busca por CDR):
TranscriptionApiService
   findByIdAndCompanyId / findByCompanyIdAndCdrUniqueId...   (garante a empresa)
   TurnService.turnsOf(id)
        └─ repository.findRawResponse(id)
           → ElevenLabsWords.parse(json): List<Word>     (pacote elevenlabs/)
           → TurnBuilder.build(words): List<Turn>         (pacote transcription/turn/)
```

### Componentes

*   **`ElevenLabsTranscriptionProvider`** (pacote novo `elevenlabs/`, no lugar de `deepgram/`)
    *   Implementa o `TranscriptionProvider` que já existe e chama a API com o `RestClient` do Spring, porque não há SDK Java oficial.
    *   O timeout é de 300 s e o cliente não faz retry; quem faz retry, com backoff, continua sendo o `TranscriptionProcessor`.
    *   O corpo da resposta é lido como `String` e guardado sem alteração.
*   **`ElevenLabsWords`** (em `elevenlabs/`): a única parte do sistema que conhece o formato JSON da ElevenLabs.
    *   Converte o JSON numa lista de `Word`, um tipo neutro do domínio com falante, início, fim, texto e tipo.
    *   O provider usa a mesma leitura para extrair `text`, `language_code` e `audio_duration_secs`.
*   **`TranscriptionResult`**
    *   Sai `utterances`; entram `rawResponse` e `providerTranscriptionId`, que pode ser nulo porque a documentação marca `transcription_id` como opcional.
    *   `audioSeconds` vem de `audio_duration_secs`; se esse campo vier nulo, usa o fim da última palavra.
*   **`TurnBuilder`** (em `transcription/turn/`, sem dependência de fornecedor)
    *   Agrupa `Word` em `Turn`: um turno novo começa quando o falante muda ou quando há pausa maior que 1,5 s.
    *   O texto do turno junta as palavras e os espaços (`spacing`) exatamente como vieram da ElevenLabs.
    *   Palavra sem falante conta como falante 0 e gera log `warn`.
*   **`TurnService`**
    *   Lê o `raw_response`, chama `ElevenLabsWords.parse` e depois o `TurnBuilder`. Sem cache.
    *   A empresa já foi conferida antes, por quem chama.
*   **`TranscriptionEntity`** não mapeia `raw_response`. As consultas que trazem a entidade listam só as colunas mapeadas: as derivadas do Spring Data já fazem isso, e o `findDue` deixa de usar `SELECT *`. Assim, nem a fila nem as listagens carregam o JSON.

### Modelo de dados

`create_transcription.sql` (editado nesta mudança, pela exceção acima):

*   sai `deepgram_request_id`;
*   entra `provider_transcription_id VARCHAR(255) NULL`;
*   entra `raw_response LONGTEXT NULL`. É texto e não `JSON`, para guardar exatamente o que chegou; o H2 aceita `LONGTEXT`.

`create_transcription_utterance.sql` é **apagado**, junto com a entidade e o repositório.

`create_usage_record.sql` não muda: a coluna `provider VARCHAR(20)` comporta `ELEVENLABS`.

### Configuração

*   `elevenlabs.api-key: ${ELEVENLABS_API_KEY}`, `elevenlabs.base-url: https://api.elevenlabs.io`, `elevenlabs.model: scribe_v3`, `elevenlabs.timeout-seconds: 300`.
*   `vip-ia.transcription.language: pt` (antes era `pt-BR`; a API aceita ISO-639-1 ou ISO-639-3).
*   Saem o bloco `deepgram` e a variável `DEEPGRAM_API_KEY`.

### Capacidade

Com 4 transcrições em paralelo e o pior caso de 300 s cada, o vip-ia faz no mínimo cerca de 48 transcrições por hora. Na prática faz mais, porque a maior parte das gravações é curta.

## Risks & Mitigations

| Risco | O que acontece | Mitigação / aceite |
| :- | :- | :- |
| Erro no `TurnBuilder` ou em `ElevenLabsWords` | Como os turnos são montados a cada leitura, um bug afeta a tela de todas as transcrições. | Testes unitários com fixtures no formato real. O dado guardado não é corrompido: corrigir o código corrige a leitura. |
| Conta sem crédito ou chave inválida (401/402/403) | Toda tarefa processada durante o problema vai para FAILED. | Aceito. Log `error`, e o reprocessamento é manual (`POST /retry` por transcrição). |
| ElevenLabs fora do ar ou com rate limit por muito tempo | As tarefas consomem as 6 tentativas e vão para FAILED. | Aceito. A mesma recuperação manual. |
| API devolve mais falantes que `num_speakers` | Uma URA ou uma voz gravada vira um terceiro falante na tela. | Aceito: o dado é preservado e a tela alterna os lados. |
| Acerto da diarização cai quando o volume crescer | A linha do tempo volta a mostrar falas trocadas. | Reabrir a Alternativa B se conferências manuais ou reclamações mostrarem acerto abaixo de 80%. |
| Modo síncrono não dá conta | Fila PENDING crescendo sem parar, ou FAILED por timeout se repetindo. | Esses dois sinais reabrem a Alternativa C. |
| Dados pessoais num novo fornecedor | O áudio das chamadas passa a ser processado pela ElevenLabs. | A ElevenLabs entra como operadora de dados (LGPD). O contrato fica com o negócio, fora deste design. |
| Tamanho do `raw_response` | O JSON guarda as palavras com seus tempos; uma chamada longa gera centenas de KB. | Aceito. A coluna fica fora da entidade e das listagens. |
| Formato guardado é da ElevenLabs | Se o provedor mudar, as transcrições antigas precisam do parser antigo. | Todo o conhecimento do formato fica em `ElevenLabsWords`, num lugar só. |

## Alternatives Considered

### Alternativa A: Continuar na Deepgram

*   **Prós**: nada a mudar; tem SDK Java oficial; a resposta já vem dividida em falas.
*   **Contras**: com a diarização ligada (API e web), errou o falante nas 30 chamadas conferidas.
*   **Motivo da rejeição**: Rejeitada pelo autor. A diarização é o requisito central da linha do tempo, e a Deepgram falhou em todas as amostras.

### Alternativa B: Gravar cada perna da ligação num canal separado

*   **Prós**: o falante passa a ser definido pelo canal, com acerto perto de 100% em qualquer fornecedor (`use_multi_channel`).
*   **Contras**: exige mudar a gravação no PABX e o pipeline de upload, além de tratar as gravações mono que já existem.
*   **Motivo da rejeição**: Rejeitada pelo autor. Essa saída só existia para contornar a Deepgram, e a ElevenLabs acertou cerca de 90% com o MP3 atual. Ela é reaberta se o acerto ficar abaixo de 80% em conferências manuais.

### Alternativa C: URL pré-assinada do S3 (`cloud_storage_url`) + webhook

*   **Prós**: o vip-ia não baixa nem envia o áudio, e não mantém uma conexão HTTP aberta por até 300 s.
*   **Contras**:
    *   cria um estado novo que precisa ficar fora de `resetStale` e de `StuckTranscriptionRecovery`; sem isso, o áudio é reenviado e cobrado de novo;
    *   exige `markDone` e registro de uso condicionais, para que um webhook repetido não grave duas vezes;
    *   exige um endpoint público com HMAC e testes de segurança;
    *   a URL não confere se a gravação já está no S3;
    *   o limite de 4 transcrições em paralelo deixa de valer;
    *   não funciona localmente sem túnel.
*   **Motivo da rejeição**: Rejeitada pelo autor, depois da revisão de 2026-12-14. O modo síncrono cabe no fluxo atual sem nenhum desses itens. Ela é reaberta se a fila PENDING crescer sem parar ou se o FAILED por timeout se repetir.

### Alternativa D: Guardar os turnos prontos em `transcription_utterance`

*   **Prós**: a leitura não faz parse; os turnos podem ser consultados por SQL; um bug no agrupamento só afeta as transcrições novas.
*   **Contras**: o mesmo dado fica guardado duas vezes, e mudar a regra de 1,5 s exige reprocessar todas as transcrições antigas.
*   **Motivo da rejeição**: Rejeitada pelo autor. Com os turnos montados na leitura a partir do JSON, uma mudança na regra vale na hora. Uma transcrição DONE não muda.

### Alternativa E: Identificar o papel (atendente/cliente)

*   **Prós**: a tela poderia mostrar "Atendente" e "Cliente".
*   **Contras**: o acerto em português não foi medido; usar os dados da CDR exigiria regra própria.
*   **Motivo da rejeição**: Rejeitada pelo autor. A tela só precisa separar A de B.

### Alternativa F: `num_speakers` livre ou com teto de 3 ou 4

*   **Prós**: URA, música de espera ou uma terceira voz ganhariam um falante próprio.
*   **Contras**: aumenta a chance de uma mesma pessoa ser dividida em dois falantes.
*   **Motivo da rejeição**: Rejeitada pelo autor. O valor fica fixo em 2. Observação de 2026-12-14: mesmo com 2, a API pode devolver mais falantes; ver Goals.

### Alternativa G: Manter os dois fornecedores atrás de uma chave de configuração

*   **Prós**: daria para voltar à Deepgram sem novo deploy.
*   **Contras**: deixa código e dependência mortos, e os formatos de dados dos dois fornecedores são diferentes.
*   **Motivo da rejeição**: Rejeitada pelo autor. A Deepgram sai por completo e o vip-ia não está em produção.

### Alternativa H: Tabela normalizada de palavras

*   **Prós**: daria para consultar cada palavra por SQL.
*   **Contras**: volume alto, e ninguém lê palavras soltas.
*   **Motivo da rejeição**: Rejeitada pelo autor. O JSON bruto já guarda as palavras.

### Alternativa I: Cache dos turnos (Caffeine, 6 h)

*   **Prós**: evita refazer o parse a cada abertura do detalhe.
*   **Contras**: duas dependências novas, configuração, testes de cache e limpeza do cache entre testes, sem nenhum gargalo medido.
*   **Motivo da rejeição**: Rejeitada pelo autor depois da revisão. Só entra se a medição mostrar lentidão.

### Alternativa J: Tipos da ElevenLabs usados direto no domínio

*   **Prós**: uma conversão a menos.
*   **Contras**: o pacote `transcription/turn` passaria a importar `elevenlabs/`, o que contraria a regra do AGENTS.md de manter integrações atrás de interfaces próprias.
*   **Motivo da rejeição**: Rejeitada pelo autor. O parse fica em `elevenlabs/` e entrega o tipo neutro `Word`.

## Non-Functional Requirements

*   **Segurança:** a chave `ELEVENLABS_API_KEY` vem só de variável de ambiente e nunca vai para log. O isolamento entre empresas continua em `findByIdAndCompanyId` e `findByCompanyIdAndCdrUniqueIdOrderByRecordName`, que rodam antes da leitura do JSON. Nenhum endpoint novo é criado.
*   **Desempenho:** a fila e as listagens não carregam o `raw_response`. Cada abertura do detalhe faz um parse; o tempo é medido na verificação.
*   **Rollout e rollback:** o vip-ia não está em produção. O rollback é reverter o commit e recriar as tabelas de teste.

--------------------------------------------------------------------------------

## Detailed Implementation Plan

Caminhos relativos a `vip-ia/`. `main/` = `src/main/kotlin/br/com/vipsolutions/vipia` e `test/` = `src/test/kotlin/br/com/vipsolutions/vipia`.

O plano é dividido em quatro fases. Cada fase termina com `./tests.sh` passando. A fase 3 é a única que troca o contrato e, por isso, precisa ser feita inteira antes de compilar.

### Fase 1: tipos neutros e agrupamento em turnos (nada existente muda)

1.  **`main/transcription/turn/Word.kt`** (Create): `data class Word(val speaker: Int?, val start: Double?, val end: Double?, val text: String, val type: WordType)`. `enum class WordType { WORD, SPACING, AUDIO_EVENT }`.
2.  **`main/transcription/turn/Turn.kt`** (Create): `data class Turn(val speaker: Int, val startSeconds: Double, val endSeconds: Double, val content: String)`.
3.  **`main/transcription/turn/TurnBuilder.kt`** (Create): `object TurnBuilder { const val MAX_GAP_SECONDS = 1.5; fun build(words: List<Word>): List<Turn> }`.
    *   Ignora `AUDIO_EVENT`. `SPACING` não abre turno e só entra no `content` quando fica entre duas `WORD` do mesmo turno.
    *   Uma `WORD` sem `start` ou sem `end` é ignorada.
    *   Abre um turno novo quando `speaker` muda ou quando `word.start - turnoAtual.endSeconds > MAX_GAP_SECONDS`.
    *   `content` = concatenação dos `text` de `WORD` e `SPACING` do turno, sem espaços nas pontas (`trim()`).
    *   `speaker == null` vira 0 e gera `logger.warn` uma vez por chamada de `build`.
4.  **`test/transcription/turn/TurnBuilderTest.kt`** (Create), com os casos:
    *   troca de falante abre turno;
    *   pausa de 1,6 s abre turno e pausa de exatamente 1,5 s não abre;
    *   `AUDIO_EVENT` é ignorado;
    *   `SPACING` no início ou no fim do turno não entra;
    *   pontuação grudada na palavra (`"olá,"`) é preservada;
    *   um falante;
    *   três falantes (0, 1, 2);
    *   `speaker` nulo vira 0;
    *   palavra sem `start` é ignorada;
    *   lista vazia devolve lista vazia.

### Fase 2: integração ElevenLabs (pacote novo, ainda sem uso)

5.  **`main/elevenlabs/ElevenLabsProperties.kt`** (Create): `@ConfigurationProperties("elevenlabs") data class ElevenLabsProperties(val apiKey: String, val baseUrl: String, val model: String, val timeoutSeconds: Int)`.
6.  **`main/elevenlabs/ElevenLabsConfig.kt`** (Create): `@Bean fun elevenLabsRestClientBuilder(): RestClient.Builder`.
    *   O builder vem com `baseUrl`, header padrão `xi-api-key` e `requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(Duration.ofSeconds(timeoutSeconds)) })`.
    *   O bean é o **builder**, não o cliente pronto, para que o teste possa ligar o `MockRestServiceServer`.
7.  **`main/elevenlabs/ElevenLabsWords.kt`** (Create): `@Component class ElevenLabsWords(private val mapper: tools.jackson.databind.ObjectMapper)`, que usa o bean do Boot injetado.
    *   Tem os DTOs internos `ElevenLabsResponse` e `ElevenLabsWord`, com `@JsonIgnoreProperties(ignoreUnknown = true)` e `@JsonProperty("language_code")`, `@JsonProperty("audio_duration_secs")`, `@JsonProperty("transcription_id")`, `@JsonProperty("speaker_id")` campo a campo, usando `com.fasterxml.jackson.annotation`, que o Jackson 3 continua usando.
    *   `fun readResponse(json: String): ElevenLabsResponse`.
    *   `fun parse(json: String): List<Word>`: converte `type` (`word`/`spacing`/`audio_event`) em `WordType` e `speaker_id` em `Int?` pela regex `speaker_(\d+)`.
    *   Se o JSON for inválido, lança `IllegalStateException("raw_response invalido: ...")`.
8.  **`main/elevenlabs/ElevenLabsTranscriptionProvider.kt`** (Create): `@Component class ElevenLabsTranscriptionProvider(builder: RestClient.Builder, private val words: ElevenLabsWords, private val properties: ElevenLabsProperties, private val transcriptionProperties: TranscriptionProperties) : TranscriptionProvider`. O cliente é criado uma vez com `builder.build()` no construtor.
    *   **Requisição:** `POST /v1/speech-to-text`, multipart:
        *   `file` (`ByteArrayResource` com filename `audio.mp3`);
        *   `model_id = properties.model`;
        *   `language_code = transcriptionProperties.language`;
        *   `diarize=true`;
        *   `num_speakers=2`;
        *   `tag_audio_events=false`.
    *   **Resposta:** o corpo é lido como `String` e passa por `words.readResponse(body)`. O `TranscriptionResult` sai assim:
        *   `transcript = text`;
        *   `audioSeconds = audioDurationSecs ?: words.lastOrNull { it.end != null }?.end ?: 0.0`;
        *   `language = languageCode`;
        *   `model = properties.model`;
        *   `providerTranscriptionId = transcriptionId`;
        *   `rawResponse = body`.
    *   **Retentáveis** (`TranscriptionFailedException(retryable = true)`): status 408, 429 e ≥ 500, e `ResourceAccessException` (timeout ou rede).
    *   **Não retentáveis:** 401, 402 e 403, com `logger.error("ElevenLabs recusou a conta (HTTP $status) ...")`; qualquer outro 4xx; e erro de parse.
    *   A mensagem de erro traz o status e o corpo cortado em 500 caracteres.
9.  **`src/test/resources/elevenlabs/`** (Create): fixtures no formato da documentação da ElevenLabs.
    *   `response-two-speakers.json`: dois falantes, itens `spacing`, pontuação grudada e uma pausa maior que 1,5 s.
    *   `response-silence.json`: `text` vazio e `words` vazio.
    *   `response-one-speaker.json`.
    *   `response-three-speakers.json`.
    *   `response-no-duration.json`: sem `audio_duration_secs`.
10. **`test/elevenlabs/ElevenLabsWordsTest.kt`** (Create): `parse` de cada fixture; `speaker_id` ausente vira null; JSON inválido lança `IllegalStateException`.
11. **`test/elevenlabs/ElevenLabsTranscriptionProviderTest.kt`** (Create): monta o builder, faz `MockRestServiceServer.bindTo(builder).build()` e só então cria o provider. Casos:
    *   a requisição é multipart com todos os campos e o header `xi-api-key`;
    *   200 vira `TranscriptionResult` com `rawResponse` igual ao corpo recebido;
    *   sem duração, usa o `end` da última palavra;
    *   401, 402, 403, 400 e 422 não são retentáveis;
    *   408, 429 e 503 são retentáveis;
    *   `withException(SocketTimeoutException())` é retentável;
    *   corpo inválido não é retentável.

    O `MockRestServiceServer` já vem no `spring-boot-starter-test`.

### Fase 3: trocar o contrato, o banco e a API, e remover a Deepgram (uma unidade)

12. **`build.gradle.kts`** (Modify): remover `com.deepgram:deepgram-java-sdk:0.11.1`. Não entra dependência nova, porque o `RestClient` já vem no `spring-boot-starter-webmvc`.
13. **`src/main/resources/application.yml`** (Modify)
    *   Trocar o bloco `deepgram:` por `elevenlabs:` (`api-key: ${ELEVENLABS_API_KEY}`, `base-url: https://api.elevenlabs.io`, `model: scribe_v3`, `timeout-seconds: 300`).
    *   Mudar `vip-ia.transcription.language` para `pt`.
    *   O comentário do `stuck-timeout` passa a ser `# maior que elevenlabs.timeout-seconds + download do S3`.
14. **`src/test/resources/application.yml`** (Modify): bloco `elevenlabs:` com `api-key: test-elevenlabs-key`, `base-url: http://localhost:0`, `model: scribe_v3`, `timeout-seconds: 30` (o mesmo valor de teste de hoje); `language: pt`; mesmo comentário.
15. **`src/main/resources/db/migration/create_transcription.sql`** (Modify, exceção desta mudança): tirar `deepgram_request_id`; acrescentar `provider_transcription_id VARCHAR(255) NULL` e `raw_response LONGTEXT NULL`.
16. **`src/main/resources/db/migration/create_transcription_utterance.sql`** (Delete).
17. **`src/test/resources/schema.sql`** (Modify): as mesmas colunas, com `raw_response LONGTEXT NULL`, e sem a tabela `transcription_utterance`.
18. **`main/transcription/provider/TranscriptionProvider.kt`** (Modify)
    *   `TranscriptionResult(transcript, audioSeconds, language, model, providerTranscriptionId: String?, rawResponse: String)`.
    *   Apagar a data class `Utterance`.
    *   O KDoc passa a citar a ElevenLabs.
19. **`main/transcription/TranscriptionEntity.kt`** (Modify): `deepgramRequestId` vira `providerTranscriptionId: String? = null`. KDoc: "`raw_response` não é mapeado aqui para que a fila e as listagens não carreguem o JSON; ele é lido só por `findRawResponse`."
20. **`main/transcription/TranscriptionRepository.kt`** (Modify)
    *   O `findDue` troca `SELECT *` por uma lista explícita: `id, company_id, cdr_unique_id, record_name, status, attempts, next_attempt_at, last_error, call_start_time, src, destination, peer, disposition, userfield, call_duration, audio_seconds, language, model, provider_transcription_id, transcript, created_at, updated_at`.
    *   `markDone(@Param("id") id: Long, @Param("audioSeconds") audioSeconds: Double, @Param("language") language: String, @Param("model") model: String, @Param("providerTranscriptionId") providerTranscriptionId: String?, @Param("rawResponse") rawResponse: String, @Param("transcript") transcript: String, @Param("now") now: Instant): Int`, com o SQL gravando `provider_transcription_id` e `raw_response`.
    *   Novo método `@Query("SELECT raw_response FROM transcription WHERE id = :id") fun findRawResponse(@Param("id") id: Long): String?`.
21. **`main/transcription/turn/TurnService.kt`** (Create): `@Service class TurnService(private val repository: TranscriptionRepository, private val words: ElevenLabsWords)` com `fun turnsOf(transcriptionId: Long): List<Turn>`.
    *   `raw_response` nulo devolve lista vazia.
    *   Senão, devolve `TurnBuilder.build(words.parse(raw))`.
    *   Se o JSON for inválido, a `IllegalStateException` sobe e a API responde 500, com log de erro. Não é engolida porque, como o JSON foi validado na gravação, um erro aqui indica bug.
22. **`main/transcription/TranscriptionCompletionService.kt`** (Modify)
    *   Remover o `TranscriptionUtteranceRepository` e a gravação de falas.
    *   Chamar `markDone(id, result.audioSeconds, result.language, result.model, result.providerTranscriptionId, result.rawResponse, result.transcript, now)`.
    *   KDoc da classe: "Grava resultado + JSON bruto + consumo numa única transação".
23. **`main/transcription/TranscriptionUtteranceEntity.kt`** e **`main/transcription/TranscriptionUtteranceRepository.kt`** (Delete).
24. **`main/transcription/TranscriptionProcessor.kt`** (Modify): no KDoc, trocar "rate limit da Deepgram" por "rate limit da ElevenLabs".
25. **`main/transcription/TranscriptionProperties.kt`** (Modify): KDoc de `maxConcurrency` ("Máximo de chamadas simultâneas à ElevenLabs") e de `language` ("Idioma enviado à ElevenLabs, ISO-639-1 ou ISO-639-3").
26. **`main/transcription/api/TranscriptionApiService.kt`** (Modify): trocar `utteranceRepository` por `turnService`. Em `toDetail`, que atende tanto `detail` quanto `byCdr`, usar `utterances = turnService.turnsOf(requireNotNull(entity.id)).map(::UtteranceResponse)`.
27. **`main/transcription/api/dto/TranscriptionDtos.kt`** (Modify): `UtteranceResponse(speaker, startSeconds, endSeconds, content)` sem `confidence`. O construtor secundário passa a receber um `Turn`.
28. **`main/usage/UsageProvider.kt`** (Modify): `enum class UsageProvider { ELEVENLABS, OPENROUTER }`.
29. **`main/usage/UsageService.kt`** (Modify)
    *   Gravar `UsageProvider.ELEVENLABS`.
    *   KDoc: "Controle interno de consumo; não é base de faturamento (a IA é vendida por assinatura)." O `cost` é calculado em `transcriptionCost` com `elevenlabs.cost-per-hour`.
30. **`main/usage/UsageRecordEntity.kt`** e **`main/usage/api/dto/UsageDtos.kt`** (Modify): trocar os comentários que citam a Deepgram e o "financeiro aplica o preço" pela mesma explicação de controle interno.
31. **`main/deepgram/`** (Delete): `DeepgramConfig.kt`, `DeepgramProperties.kt`, `DeepgramResponseMapper.kt`, `DeepgramTranscriptionProvider.kt` e `EGM.md`.
32. **`test/deepgram/`** (Delete): `DeepgramResponseMapperTest.kt` e `DeepgramTranscriptionProviderTest.kt`.
33. **`src/test/resources/deepgram/`** (Delete): `response-silence.json` e `response-with-speech.json`.
34. **`test/support/Fixtures.kt`** (Modify): novo `fun elevenLabsJson(name: String): String`, que lê `src/test/resources/elevenlabs/$name` pelo classpath.
35. **`test/support/FakeTranscriptionProvider.kt`** (Modify): o resultado padrão passa a usar `rawResponse = elevenLabsJson("response-two-speakers.json")`, `providerTranscriptionId = "tr-fake"` e `language = "por"`.
36. **`test/support/IntegrationTest.kt`** (Modify)
    *   Remover a linha 35 (`DELETE FROM transcription_utterance`).
    *   Acrescentar `"elevenlabs.api-key=test-elevenlabs-key"` em `@SpringBootTest(properties = [...])`, para o `.env` não sobrescrever.
    *   O provider real sobe no contexto, mas nenhum teste o chama.
37. **`test/transcription/TranscriptionProcessorTest.kt`** (Modify)
    *   Linha 25: remover `utteranceRepository`.
    *   Linhas 62 e 63: as asserções passam a checar `providerTranscriptionId == "tr-fake"` e `jdbcTemplate.queryForObject("SELECT raw_response ...")` igual ao fixture.
    *   Linha 75: `.copy(transcript = "", rawResponse = elevenLabsJson("response-silence.json"))`.
    *   Linhas 113 e 120: a mensagem passa a ser `"ElevenLabs HTTP 400"`.
    *   Checar que o `usage_record` tem provider `ELEVENLABS`.
38. **`test/transcription/TranscriptionRepositoryTest.kt`** (Modify): `markDone` com os novos parâmetros (inclusive `providerTranscriptionId = null`), `findRawResponse` devolvendo o JSON, e `findDue` sem `raw_response` mapeado.
39. **`test/transcription/api/TranscriptionControllerTest.kt`** (Modify)
    *   `doneTask` chama `markDone(..., providerTranscriptionId = "tr-$id", rawResponse = elevenLabsJson("response-two-speakers.json"), ...)`.
    *   Saem os imports e os usos de `TranscriptionUtteranceEntity` e `TranscriptionUtteranceRepository`.
    *   O detalhe por id e a busca por CDR devolvem `utterances` iguais aos turnos esperados do fixture, sem o campo `confidence`.
    *   Os testes de segurança ficam como estão: sem token, token inválido e outra empresa → 404.
40. **`test/transcription/turn/TurnServiceTest.kt`** (Create): `class TurnServiceTest : IntegrationTest()`. Casos:
    *   `raw_response` nulo devolve lista vazia;
    *   o fixture de dois falantes devolve os turnos esperados;
    *   JSON inválido gravado lança `IllegalStateException`.
41. **`test/usage/api/UsageControllerTest.kt`** (Modify): nas linhas 26 e 49, `DEEPGRAM` vira `ELEVENLABS`.
42. **Ambiente (manual, autor)**
    *   No `.env` e no systemd: `DEEPGRAM_API_KEY` vira `ELEVENLABS_API_KEY`.
    *   No banco de dev: `DROP TABLE transcription_utterance`, recriar `transcription` e `DELETE FROM usage_record WHERE provider = 'DEEPGRAM'`.

### Fase 4: documentação

43. **`docs/db-migrations-log.md`** (Modify): uma entrada datada com a exceção desta mudança (SQL editado e apagado) e os comandos manuais do item 42.
44. **`AGENTS.md`** (Modify)
    *   Trocar Deepgram por ElevenLabs na tabela de serviços, na stack (sai o SDK e a observação sobre o Jackson 2; entra o `RestClient`), na tabela de variáveis, no diagrama da fila e nas convenções.
    *   Na seção de convenções, o texto "o relatório financeiro do manager lê direto do vip-ia" passa a dizer que o `usage_record` é controle interno de consumo.
45. **`MANIFESTO.md`** (Modify)
    *   Trocar Deepgram por ElevenLabs.
    *   O §6 deixa de dizer que o manager lê o `usage_record`, porque isso nunca existiu.
    *   O §8 continua: 4xx vai para FAILED.
46. **`EGM.md`** (raiz) (Modify): trocar Deepgram por ElevenLabs e `transcription_utterance` por `raw_response`.
47. **EGM.md dos pacotes** (Modify):
    *   `src/main/kotlin/br/com/vipsolutions/vipia/EGM.md`
    *   `.../vipia/transcription/EGM.md`
    *   `.../vipia/transcription/provider/EGM.md`
    *   `.../vipia/transcription/api/EGM.md`
    *   `.../vipia/transcription/api/dto/EGM.md`
    *   `.../vipia/usage/EGM.md`
    *   `.../vipia/usage/api/dto/EGM.md`
    *   `src/main/resources/EGM.md`
    *   `src/main/resources/db/migration/EGM.md`
48. **EGM.md novos** (Create): `.../vipia/elevenlabs/EGM.md` e `.../vipia/transcription/turn/EGM.md`.
49. **Frontend** (dependência coordenada, fora deste repositório): remover o uso de `confidence` em `UtteranceResponse`.

### Verification Plan

*   **Por fase:** `./tests.sh` passando no fim de cada fase.
*   **Build:** `./build.sh` sem warnings além dos que já existem em `dev`.
*   **Sem Deepgram:** `grep -ri deepgram src build.gradle.kts` vazio.
*   **Manual (dev):** rodar com a chave real e publicar a CDR de uma das 30 chamadas de amostra. Critérios de aceite:
    *   a tarefa chega a DONE e `raw_response` está preenchido;
    *   numa chamada entre duas pessoas, sem URA, cada troca de falante que se ouve no áudio corresponde a um turno novo, e cada pessoa fica sempre com o mesmo `speaker`. Mais de dois valores de `speaker` não reprovam o teste, mas devem ser anotados;
    *   o `usage_record` tem provider `ELEVENLABS` e `audio_seconds` igual à duração do MP3, com tolerância de 1 s;
    *   o GET de detalhe responde em menos de 500 ms. Se passar disso, a Alternativa I (cache) é reaberta.
*   **Tempo da ElevenLabs:** medir a gravação mais longa disponível. O aceite é ficar abaixo de 150 s, metade do timeout. Se passar, aumentar `elevenlabs.timeout-seconds` e `stuck-timeout` juntos.

--------------------------------------------------------------------------------

*Drafted with EGM*
