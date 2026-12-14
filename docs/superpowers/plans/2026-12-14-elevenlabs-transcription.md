# Troca da Deepgram pela ElevenLabs: plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** trocar a transcrição da Deepgram pela ElevenLabs Scribe v3 (modo síncrono), guardando o JSON bruto e montando os turnos da linha do tempo a cada leitura.

**Architecture:**
- O `ElevenLabsTranscriptionProvider` entra no lugar do provider da Deepgram, atrás do `TranscriptionProvider` que já existe.
- O JSON da resposta vai para `transcription.raw_response`.
- A cada leitura, `ElevenLabsWords` converte o JSON em `Word`, um tipo neutro, e o `TurnBuilder` agrupa as palavras em `Turn`.
- A tabela `transcription_utterance` deixa de existir.
- Não há cache.

**Tech Stack:** Kotlin 2.3, Spring Boot 4.1 (webmvc, `RestClient`, Data JDBC), Jackson 3 (`tools.jackson.*`), H2/MySQL, JUnit 5, `MockRestServiceServer`.

**Spec:** `vip-ia/docs/designs/elevenlabs-transcription.md` (Approved, 2026-12-14)

## Global Constraints

- Branch: `feat/elevenlabs-transcription` (o autor faz o merge em `dev`). Nunca commitar em `main`.
- Testes com `./tests.sh` (carrega o `.env`). Um teste isolado: `./gradlew test --tests "<FQN>"`.
- Comentários, logs e KDoc em pt-BR.
- Integração ElevenLabs: `POST /v1/speech-to-text`, multipart, header `xi-api-key`.
  - Campos: `model_id=scribe_v3`, `language_code=pt`, `diarize=true`, `num_speakers=2`, `tag_audio_events=false`.
  - Sem SDK e sem dependência nova. Remover `com.deepgram:deepgram-java-sdk:0.11.1`.
- Turno novo quando o falante muda ou quando a pausa é `> 1.5` s. `AUDIO_EVENT` fica de fora. O `content` junta `WORD` e `SPACING`. Falante nulo vira 0 e gera `warn`.
- Erros: 408, 429, ≥500 e `ResourceAccessException` são retentáveis. 401/402/403 não são retentáveis e geram `logger.error`. Outros 4xx e erro de parse também não são retentáveis.
- Timeouts: `elevenlabs.timeout-seconds` vale 300 em `main` e 30 em teste. `stuck-timeout` fica em PT10M.
- `UsageProvider` fica só com `{ ELEVENLABS, OPENROUTER }`. `cost` fica NULL. O `usage_record` é controle interno, não faturamento.
- `UtteranceResponse` perde `confidence`.
- Os SQL existentes podem ser editados ou apagados **só nesta mudança**. O `src/test/resources/schema.sql` acompanha à mão.
- Injeção por construtor. Nunca chamar a ElevenLabs real em testes.

## Review Focus

1. **JSON com `words` vazio** (silêncio): o detalhe precisa devolver `utterances: []`, sem erro. Teste em `TurnServiceTest` (Task 3).
2. **Palavra sem `start` ou sem `end`:** ela é ignorada, sem `NullPointerException`. Teste em `TurnBuilderTest` (Task 1).
3. **Resposta 200 sem `audio_duration_secs`:** `audioSeconds` usa o `end` da última palavra. Teste em `ElevenLabsTranscriptionProviderTest` (Task 3).
4. **Transcrição de outra empresa no by-CDR:** não pode vazar turnos. Teste em `TranscriptionControllerTest` (Task 3).
5. **Variável `ELEVENLABS_API_KEY` vazia no `.env`:** os testes de integração continuam passando, porque a chave é fixada em `IntegrationTest` (Task 3).

---

## Arquivos

**Criar**
- `main/transcription/turn/{Word,Turn,TurnBuilder,TurnService}.kt`
- `main/elevenlabs/{ElevenLabsProperties,ElevenLabsConfig,ElevenLabsWords,ElevenLabsTranscriptionProvider}.kt`
- `src/test/resources/elevenlabs/*.json`
- os testes correspondentes
- `EGM.md` dos dois pacotes novos

**Apagar**
- `main/deepgram/`, `test/deepgram/`, `src/test/resources/deepgram/`
- `TranscriptionUtterance{Entity,Repository}.kt`
- `create_transcription_utterance.sql`

**Alterar**
- `build.gradle.kts`, os dois `application.yml`, `create_transcription.sql`, `schema.sql`
- `TranscriptionProvider.kt`, `TranscriptionEntity.kt`, `TranscriptionRepository.kt`, `TranscriptionCompletionService.kt`
- `TranscriptionProcessor.kt` e `TranscriptionProperties.kt` (só KDoc)
- `TranscriptionApiService.kt`, `TranscriptionDtos.kt`
- `UsageProvider.kt`, `UsageService.kt`, `UsageRecordEntity.kt`, `UsageDtos.kt`
- arquivos de teste: `support/{Fixtures,FakeTranscriptionProvider,IntegrationTest}.kt` e os testes de transcription e usage
- documentação

Abreviações usadas no plano: `main/` = `src/main/kotlin/br/com/vipsolutions/vipia`, `test/` = `src/test/kotlin/br/com/vipsolutions/vipia`. Os caminhos partem de `vip-ia/`.

---

### Task 1: Tipos neutros e `TurnBuilder`

**Files:**
- Create: `main/transcription/turn/Word.kt`, `main/transcription/turn/Turn.kt`, `main/transcription/turn/TurnBuilder.kt`
- Test: `test/transcription/turn/TurnBuilderTest.kt`

**Interfaces:**
- Produces:
  - `enum class WordType { WORD, SPACING, AUDIO_EVENT }`
  - `data class Word(val speaker: Int?, val start: Double?, val end: Double?, val text: String, val type: WordType)`
  - `data class Turn(val speaker: Int, val startSeconds: Double, val endSeconds: Double, val content: String)`
  - `object TurnBuilder { const val MAX_GAP_SECONDS = 1.5; fun build(words: List<Word>): List<Turn> }`

- [ ] **Step 1: Escrever os testes que falham.** Use os helpers `w(sp, s, e, t)` para criar uma `WORD` e `sp(t = " ")` para um `SPACING` sem tempos. Cada teste e o resultado esperado:
  - `troca de falante abre turno`: `[w(0,0.5,0.9,"Olá,"), sp(), w(0,1.0,1.2,"bom"), sp(), w(1,1.4,1.8,"Oi.")]` devolve `[Turn(0,0.5,1.2,"Olá, bom"), Turn(1,1.4,1.8,"Oi.")]`.
  - `pausa maior que 1,5 s abre turno`: `w(0,0.0,1.0,"a")` seguido de `w(0,2.6,3.0,"b")` devolve 2 turnos.
  - `pausa de exatamente 1,5 s nao abre turno`: `w(0,0.0,1.0,"a"), sp(), w(0,2.5,3.0,"b")` devolve 1 turno, com `content == "a b"`.
  - `audio_event e ignorado`: um `Word(1,1.0,1.5,"(risos)",AUDIO_EVENT)` entre duas palavras do falante 0 não aparece no `content` e não divide o turno.
  - `spacing nas pontas nao entra`: `[sp(), w(0,0.0,0.5,"oi"), sp()]` devolve `content == "oi"`.
  - `pontuacao grudada e preservada`: a palavra `"dia."` aparece no `content` exatamente assim.
  - `tres falantes`: os falantes 0, 1 e 2 em sequência devolvem 3 turnos, com `speaker` 0, 1 e 2.
  - `falante nulo vira 0`: `w(null,0.0,0.5,"x")` devolve `Turn(0, …)`.
  - `palavra sem tempo e ignorada`: `Word(0,null,0.5,"x",WORD)` não entra em turno nenhum.
  - `lista vazia`: `build(emptyList()) == emptyList()`.
- [ ] **Step 2:** rodar `./gradlew test --tests "br.com.vipsolutions.vipia.transcription.turn.TurnBuilderTest"`. Esperado: FAIL de compilação, porque os tipos ainda não existem.
- [ ] **Step 3: Implementar `Word`, `Turn` e `TurnBuilder.build`.**
  - Percorrer as palavras em ordem. Ignorar `AUDIO_EVENT` e qualquer `WORD` sem `start` ou sem `end`.
  - Guardar um `SPACING` como pendente e só anexá-lo ao `content` se a próxima `WORD` cair no mesmo turno.
  - Abrir um turno novo quando `(speaker ?: 0) != atual.speaker` ou quando `start - atual.endSeconds > MAX_GAP_SECONDS`.
  - Fazer `trim()` no `content` final.
  - Se aparecer pelo menos um falante nulo, emitir um único `logger.warn("palavra sem speaker_id; atribuida ao falante 0")` por chamada.
- [ ] **Step 4:** rodar o mesmo comando. Esperado: PASS.
- [ ] **Step 5: Commit.** `git add` dos 4 arquivos e `git commit -m "feat(turn): agrupa palavras neutras em turnos"`.

---

### Task 2: Leitura do JSON da ElevenLabs (`ElevenLabsWords`) e configuração

**Files:**
- Create: `main/elevenlabs/ElevenLabsProperties.kt`, `main/elevenlabs/ElevenLabsConfig.kt`, `main/elevenlabs/ElevenLabsWords.kt`
- Create: `src/test/resources/elevenlabs/response-two-speakers.json`, `response-silence.json`, `response-no-duration.json`, `response-three-speakers.json`
- Modify: `src/main/resources/application.yml`, `src/test/resources/application.yml`. Por enquanto só **acrescentar** o bloco `elevenlabs:`; o bloco `deepgram:` continua até a Task 3.
- Modify: `test/support/Fixtures.kt`
- Test: `test/elevenlabs/ElevenLabsWordsTest.kt`

**Interfaces:**
- Consumes: `Word` e `WordType` (Task 1).
- Produces:
  - `@ConfigurationProperties("elevenlabs") data class ElevenLabsProperties(val apiKey: String, val baseUrl: String, val model: String, val timeoutSeconds: Int)`, registrada pelo `@ConfigurationPropertiesScan` que já existe.
  - `@Configuration class ElevenLabsConfig(properties)`, com `@Bean fun elevenLabsRestClientBuilder(): RestClient.Builder`. O builder já vem com `baseUrl`, o header padrão `xi-api-key` e uma `JdkClientHttpRequestFactory` com read timeout de `timeoutSeconds`. O bean é o builder, não o cliente. Atenção: o `RestClient.Builder` automático do Boot é `@ConditionalOnMissingBean`, então este bean o substitui em todo o contexto. Hoje ninguém mais o injeta, mas na v2 o Spring AI/OpenRouter injetaria este builder já com o header da ElevenLabs. Para evitar isso, o provider injeta com `@Qualifier("elevenLabsRestClientBuilder")`, e o comentário do bean registra o risco para a v2.
  - `@Component class ElevenLabsWords(mapper: tools.jackson.databind.ObjectMapper)`, com:
    - `fun readResponse(json: String): ElevenLabsResponse`;
    - `fun parse(json: String): List<Word>`;
    - as duas lançam `IllegalStateException("raw_response invalido: …")` quando o JSON é inválido.
  - `data class ElevenLabsResponse(languageCode: String, text: String, words: List<ElevenLabsWord>, transcriptionId: String?, audioDurationSecs: Double?)` e `data class ElevenLabsWord(text: String, type: String, start: Double?, end: Double?, speakerId: String?)`.
    - Anotar com `@JsonIgnoreProperties(ignoreUnknown = true)` e `@JsonProperty("language_code" | "transcription_id" | "audio_duration_secs" | "speaker_id")`, de `com.fasterxml.jackson.annotation`.
  - `Fixtures.elevenLabsJson(name: String): String`, que lê `/elevenlabs/$name` do classpath.

- [ ] **Step 1: Criar as fixtures.**

  `response-two-speakers.json`:
  ```json
  {"language_code":"por","language_probability":0.99,"text":"Olá, bom dia. Bom dia. (risos) Pode falar.",
   "transcription_id":"tr-abc","audio_duration_secs":42.5,"words":[
   {"text":"Olá,","type":"word","start":0.5,"end":0.9,"speaker_id":"speaker_0","logprob":-0.1},
   {"text":" ","type":"spacing","start":0.9,"end":1.0,"speaker_id":"speaker_0","logprob":0},
   {"text":"bom","type":"word","start":1.0,"end":1.2,"speaker_id":"speaker_0","logprob":-0.1},
   {"text":" ","type":"spacing","start":1.2,"end":1.3,"speaker_id":"speaker_0","logprob":0},
   {"text":"dia.","type":"word","start":1.3,"end":1.75,"speaker_id":"speaker_0","logprob":-0.1},
   {"text":" ","type":"spacing","start":1.75,"end":2.0,"speaker_id":"speaker_1","logprob":0},
   {"text":"Bom","type":"word","start":2.0,"end":2.2,"speaker_id":"speaker_1","logprob":-0.1},
   {"text":" ","type":"spacing","start":2.2,"end":2.3,"speaker_id":"speaker_1","logprob":0},
   {"text":"dia.","type":"word","start":2.3,"end":2.6,"speaker_id":"speaker_1","logprob":-0.1},
   {"text":"(risos)","type":"audio_event","start":3.0,"end":3.5,"speaker_id":"speaker_1","logprob":0},
   {"text":"Pode","type":"word","start":4.5,"end":4.8,"speaker_id":"speaker_1","logprob":-0.1},
   {"text":" ","type":"spacing","start":4.8,"end":4.9,"speaker_id":"speaker_1","logprob":0},
   {"text":"falar.","type":"word","start":4.9,"end":5.3,"speaker_id":"speaker_1","logprob":-0.1}]}
  ```
  Turnos esperados (`TWO_SPEAKERS_TURNS`, a constante usada pelas Tasks 2 e 3):
  - `Turn(0,0.5,1.75,"Olá, bom dia.")`
  - `Turn(1,2.0,2.6,"Bom dia.")`
  - `Turn(1,4.5,5.3,"Pode falar.")`

  Os outros três arquivos:
  - `response-silence.json`: `{"language_code":"por","text":"","words":[],"audio_duration_secs":3.0}`.
  - `response-no-duration.json`: igual a `two-speakers`, sem `audio_duration_secs` e sem `transcription_id`.
  - `response-three-speakers.json`: três `word` com `speaker_0`, `speaker_1` e `speaker_2`, sem pausas.
- [ ] **Step 2: Escrever `ElevenLabsWordsTest`, que falha.** Instanciar com `ElevenLabsWords(JsonMapper.builder().build())`. Casos:
  - `parse two-speakers` devolve 13 `Word`, com `words[0] == Word(0,0.5,0.9,"Olá,",WORD)` e `words[9].type == AUDIO_EVENT`.
  - `TurnBuilder.build(parse(two-speakers)) == TWO_SPEAKERS_TURNS`.
  - `readResponse(no-duration)` tem `audioDurationSecs == null` e `transcriptionId == null`.
  - `parse three-speakers` devolve os falantes `[0,1,2]`.
  - `speaker_id` ausente vira `speaker == null`.
  - `parse("{x")` lança `IllegalStateException`.
- [ ] **Step 3:** rodar `./gradlew test --tests "br.com.vipsolutions.vipia.elevenlabs.ElevenLabsWordsTest"`. Esperado: FAIL.
- [ ] **Step 4: Implementar o código e a configuração.**
  - `ElevenLabsProperties`, `ElevenLabsConfig`, `ElevenLabsWords` e `Fixtures.elevenLabsJson`.
  - `speaker_id` vira `Int?` pela regex `speaker_(\d+)`.
  - `type` vira `WordType` em maiúsculas; um tipo desconhecido vira `AUDIO_EVENT`, para ser ignorado.
  - Bloco `elevenlabs:`:
    - `main`: `api-key: ${ELEVENLABS_API_KEY}`, `base-url: https://api.elevenlabs.io`, `model: scribe_v3`, `timeout-seconds: 300`;
    - teste: `api-key: test-elevenlabs-key`, `base-url: http://localhost:0`, `model: scribe_v3`, `timeout-seconds: 30`.
- [ ] **Step 5:** rodar o teste da Task 2 e depois `./tests.sh`. Esperado: tudo PASS. A Deepgram continua de pé.
- [ ] **Step 6: Commit.** `git commit -m "feat(elevenlabs): leitura do JSON do Scribe em palavras neutras"`.

---

### Task 3: Provider ElevenLabs e troca completa (contrato, banco, API, remoção da Deepgram)

Esta task é uma unidade só: mudar `TranscriptionResult` quebra a compilação até que tudo abaixo esteja feito.

**Files:**
- Create: `main/elevenlabs/ElevenLabsTranscriptionProvider.kt`, `main/transcription/turn/TurnService.kt`
- Test (create): `test/elevenlabs/ElevenLabsTranscriptionProviderTest.kt`, `test/transcription/turn/TurnServiceTest.kt`
- Modify:
  - `build.gradle.kts`, os dois `application.yml`
  - `src/main/resources/db/migration/create_transcription.sql`, `src/test/resources/schema.sql`
  - `main/transcription/provider/TranscriptionProvider.kt`
  - `main/transcription/{TranscriptionEntity,TranscriptionRepository,TranscriptionCompletionService,TranscriptionProcessor,TranscriptionProperties}.kt`
  - `main/transcription/api/TranscriptionApiService.kt`, `main/transcription/api/dto/TranscriptionDtos.kt`
  - `main/usage/{UsageProvider,UsageService,UsageRecordEntity}.kt`, `main/usage/api/dto/UsageDtos.kt`
  - `test/support/{FakeTranscriptionProvider,IntegrationTest}.kt`
  - `test/transcription/{TranscriptionProcessorTest,TranscriptionRepositoryTest}.kt`, `test/transcription/api/TranscriptionControllerTest.kt`, `test/usage/api/UsageControllerTest.kt`
- Delete:
  - `main/deepgram/` (4 `.kt` + `EGM.md`), `test/deepgram/` (2 testes), `src/test/resources/deepgram/`
  - `main/transcription/TranscriptionUtterance{Entity,Repository}.kt`
  - `src/main/resources/db/migration/create_transcription_utterance.sql`

**Interfaces:**
- Consumes:
  - `ElevenLabsWords`, `ElevenLabsProperties` e o bean `RestClient.Builder` (Task 2);
  - `TurnBuilder`, `Turn` (Task 1);
  - `Fixtures.elevenLabsJson`.
- Produces:
  - `data class TranscriptionResult(val transcript: String, val audioSeconds: Double, val language: String, val model: String, val providerTranscriptionId: String?, val rawResponse: String)`; a classe `Utterance` deixa de existir.
  - `class ElevenLabsTranscriptionProvider(builder: RestClient.Builder, words: ElevenLabsWords, properties: ElevenLabsProperties, transcriptionProperties: TranscriptionProperties) : TranscriptionProvider`, que chama `builder.build()` no construtor.
  - `TranscriptionRepository`:
    - `markDone(id: Long, audioSeconds: Double, language: String, model: String, providerTranscriptionId: String?, rawResponse: String, transcript: String, now: Instant): Int`;
    - `findRawResponse(id: Long): String?`.
  - `@Service class TurnService(repository: TranscriptionRepository, words: ElevenLabsWords) { fun turnsOf(transcriptionId: Long): List<Turn> }`.
  - `data class UtteranceResponse(speaker: Int, startSeconds: Double, endSeconds: Double, content: String)`, com o construtor secundário `(turn: Turn)`.
  - `enum class UsageProvider { ELEVENLABS, OPENROUTER }`.

- [ ] **Step 1: Escrever `ElevenLabsTranscriptionProviderTest`, que falha.**
  - Montar o teste: `val builder = RestClient.builder().baseUrl("http://el")`, depois `server = MockRestServiceServer.bindTo(builder).build()`, e só então o provider. `ElevenLabsProperties("k","http://el","scribe_v3",30)` e `TranscriptionProperties` com `language = "pt"`.
  - Casos e resultados esperados:
    - `envia multipart com os campos e a chave`: `requestTo("http://el/v1/speech-to-text")`, `method(POST)`, `header("xi-api-key","k")`, `content().multipartDataContains(mapOf("model_id" to "scribe_v3","language_code" to "pt","diarize" to "true","num_speakers" to "2","tag_audio_events" to "false"))`. O header `xi-api-key` é aplicado pelo `ElevenLabsConfig`; neste teste, coloque o header no builder.
    - `200 vira resultado com corpo intacto`: `rawResponse == elevenLabsJson("response-two-speakers.json")`, `audioSeconds == 42.5`, `language == "por"`, `providerTranscriptionId == "tr-abc"`, `model == "scribe_v3"`.
    - `sem duracao usa fim da ultima palavra`: com `response-no-duration.json`, `audioSeconds == 5.3` e `providerTranscriptionId == null`.
    - `erros de conta nao sao retentaveis`: para 401, 402 e 403, lança `TranscriptionFailedException` com `retryable == false`.
    - `4xx de requisicao nao sao retentaveis`: 400 e 422 dão `retryable == false`, e a mensagem contém `"ElevenLabs HTTP 400"`.
    - `408 429 e 5xx sao retentaveis`: 408, 429 e 503 dão `retryable == true`.
    - `timeout e retentavel`: `withException(SocketTimeoutException())` dá `retryable == true`.
    - `corpo invalido nao e retentavel`: 200 com corpo `"{x"` dá `retryable == false`.
- [ ] **Step 2: Escrever `TurnServiceTest : IntegrationTest()`, que falha.** Gravar a tarefa com `repository.save(Fixtures.task())` e depois `markDone(…, rawResponse = X, …)`. Casos:
  - two-speakers: `turnsOf(id) == TWO_SPEAKERS_TURNS`;
  - silence: `turnsOf(id) == emptyList()`;
  - sem `markDone` (`raw_response` NULL): `emptyList()`;
  - `raw_response = "{x"` gravado com `jdbcTemplate` lança `IllegalStateException`.
- [ ] **Step 3: Ajustar os testes que já existem para o contrato novo.**
  - `FakeTranscriptionProvider.sampleResult()`: `transcript = "Olá, bom dia. Bom dia. (risos) Pode falar."`, `audioSeconds = 42.5`, `language = "por"`, `model = "scribe_v3"`, `providerTranscriptionId = "tr-fake"`, `rawResponse = elevenLabsJson("response-two-speakers.json")`.
  - `IntegrationTest`: apagar o `DELETE FROM transcription_utterance` e acrescentar `"elevenlabs.api-key=test-elevenlabs-key"` em `properties`.
  - `TranscriptionProcessorTest`:
    - remover `utteranceRepository`;
    - o caso de sucesso passa a checar o transcript novo, `providerTranscriptionId == "tr-fake"`, `jdbcTemplate.queryForObject("SELECT raw_response FROM transcription WHERE id = ?", String::class.java, id) == elevenLabsJson("response-two-speakers.json")` e `usage.provider == UsageProvider.ELEVENLABS`;
    - o caso vazio usa `.copy(transcript = "", rawResponse = elevenLabsJson("response-silence.json"))`;
    - as mensagens `"Deepgram HTTP 400"` viram `"ElevenLabs HTTP 400"`.
  - `TranscriptionRepositoryTest`:
    - `markDone` com a assinatura nova grava `providerTranscriptionId`, que pode ser `null`;
    - `findRawResponse(id)` devolve o JSON;
    - `findDue` continua devolvendo as tarefas sem erro de mapeamento.
  - `TranscriptionControllerTest`:
    - `doneTask` chama `markDone(id, 42.5, "por", "scribe_v3", "tr-$id", elevenLabsJson("response-two-speakers.json"), "Olá, bom dia.", Fixtures.NOW)`;
    - saem os imports e os usos de `TranscriptionUtterance*`;
    - o detalhe espera `$.utterances` com tamanho 3, `$.utterances[0].speaker == 0`, `$.utterances[0].content == "Olá, bom dia."`, `$.utterances[2].startSeconds == 4.5` e `$.utterances[0].confidence` ausente (`doesNotExist()`);
    - o by-CDR espera `$[0].utterances` com tamanho 3;
    - novo caso `by-cdr nao traz gravacao de outra empresa`: `doneTask("x", companyId = "999999")` com o mesmo `cdrUniqueId`, e um token da 100023 recebe uma lista sem `recordName == "x"`.
  - `UsageControllerTest`: nas linhas 26 e 49, `DEEPGRAM` vira `ELEVENLABS`.
- [ ] **Step 4:** rodar `./tests.sh`. Esperado: FAIL de compilação (contrato antigo).
- [ ] **Step 5: Implementar o contrato e o provider.**
  - `TranscriptionResult` novo; apagar `Utterance`.
  - `ElevenLabsTranscriptionProvider`:
    - multipart com `ByteArrayResource` e `filename = "audio.mp3"`;
    - corpo lido com `.retrieve().body(String::class.java)`;
    - `audioSeconds = audioDurationSecs ?: words.lastOrNull { it.end != null }?.end ?: 0.0`;
    - `RestClientResponseException` classificado pelo `statusCode.value()` conforme Global Constraints, com a mensagem `"ElevenLabs HTTP $status: ${body.take(500)}"`;
    - `ResourceAccessException` é retentável;
    - `IllegalStateException` do parse não é retentável.
- [ ] **Step 6: Banco e persistência.**
  - `create_transcription.sql` e `schema.sql`: sai `deepgram_request_id`; entram `provider_transcription_id VARCHAR(255) NULL` e `raw_response LONGTEXT NULL`.
  - `schema.sql`: sai a tabela `transcription_utterance`.
  - Apagar `create_transcription_utterance.sql`.
  - `TranscriptionEntity`: `deepgramRequestId` vira `providerTranscriptionId: String? = null`. KDoc: "`raw_response` não é mapeado aqui para que a fila e as listagens não carreguem o JSON; é lido só por `findRawResponse`."
  - `TranscriptionRepository`:
    - `findDue` passa a usar a lista explícita de colunas (todas as colunas mapeadas da entidade, **sem** `raw_response`), no lugar de `SELECT *`;
    - `markDone` com a assinatura nova, gravando também `provider_transcription_id = :providerTranscriptionId, raw_response = :rawResponse`;
    - novo `findRawResponse`.
  - `TranscriptionCompletionService`:
    - tirar o repositório de falas;
    - passar os campos novos ao `markDone`;
    - KDoc: "Grava resultado + JSON bruto + consumo numa única transação."
  - Apagar `TranscriptionUtterance{Entity,Repository}.kt`.
- [ ] **Step 7: Leitura e API.**
  - `TurnService.turnsOf`: se `raw_response` vier null, devolve `emptyList()`; senão, `TurnBuilder.build(words.parse(raw))`. A exceção do parse sobe.
  - `TranscriptionApiService`: troca `utteranceRepository` por `turnService`. `toDetail` monta `utterances = turnService.turnsOf(requireNotNull(entity.id)).map(::UtteranceResponse)` e atende tanto `detail` quanto `byCdr`.
  - `UtteranceResponse`: sem `confidence`.
- [ ] **Step 8: Uso e remoção da Deepgram.**
  - `UsageProvider { ELEVENLABS, OPENROUTER }`.
  - `UsageService` grava `ELEVENLABS`, com KDoc: "Controle interno de consumo; não é base de faturamento (a IA é vendida por assinatura). `cost` fica NULL."
  - Mesma explicação nos comentários de `UsageRecordEntity` e `UsageDtos`.
  - Apagar `main/deepgram/`, `test/deepgram/`, `src/test/resources/deepgram/` e a dependência no `build.gradle.kts`.
  - Tirar o bloco `deepgram:` dos dois `application.yml`.
  - `vip-ia.transcription.language: pt` nos dois `application.yml`.
  - O comentário do `stuck-timeout` passa a ser `# maior que elevenlabs.timeout-seconds + download do S3`.
  - KDoc de `TranscriptionProcessor` ("rate limit da ElevenLabs") e de `TranscriptionProperties` (`maxConcurrency`: "chamadas simultâneas à ElevenLabs"; `language`: "ISO-639-1 ou ISO-639-3").
- [ ] **Step 9:** rodar `./tests.sh`. Esperado: todos PASS. Depois, `grep -ri deepgram src build.gradle.kts` deve sair vazio.
- [ ] **Step 10: Commit.** `git add -A` e `git commit -m "feat: troca a transcricao da Deepgram pela ElevenLabs Scribe v3"`.

---

### Task 4: Documentação e log de migrations

**Files:**
- Modify: `docs/db-migrations-log.md`, `AGENTS.md`, `MANIFESTO.md`, `EGM.md` (raiz)
- Modify (EGM.md por pacote):
  - `src/main/kotlin/br/com/vipsolutions/vipia/EGM.md`
  - `.../vipia/transcription/EGM.md`
  - `.../vipia/transcription/provider/EGM.md`
  - `.../vipia/transcription/api/EGM.md`
  - `.../vipia/transcription/api/dto/EGM.md`
  - `.../vipia/usage/EGM.md`
  - `.../vipia/usage/api/dto/EGM.md`
  - `src/main/resources/EGM.md`
  - `src/main/resources/db/migration/EGM.md`
- Create: `.../vipia/elevenlabs/EGM.md`, `.../vipia/transcription/turn/EGM.md`

- [ ] **Step 1: `docs/db-migrations-log.md`.** Nova seção `## 2026-12-14 — Troca Deepgram → ElevenLabs (exceção: SQL editado; vip-ia fora de produção)`, com os comandos:
  - `DROP TABLE transcription_utterance;`
  - `DROP TABLE transcription;` seguido de rodar `create_transcription.sql`
  - `DELETE FROM usage_record WHERE provider = 'DEEPGRAM';`

  E a nota: a seção de 2026-10-15 fica como histórico; o passo 2 dela não existe mais.
- [ ] **Step 2: `AGENTS.md`.**
  - Trocar Deepgram por ElevenLabs na tabela de serviços, na stack, no Context7, nas variáveis (`ELEVENLABS_API_KEY`), no diagrama da fila (sai `transcription_utterance`, entra `raw_response`), em Testes e em Convenções.
  - Tirar a observação sobre o Jackson 2.
  - "o relatório financeiro do manager lê direto do vip-ia" passa a ser "o `usage_record` é controle interno de consumo; a IA é vendida por assinatura".
- [ ] **Step 3: `MANIFESTO.md`.** Trocar Deepgram por ElevenLabs. No §6, o texto deixa de dizer que o manager lê o `usage_record`. O §8 continua igual (4xx → FAILED).
- [ ] **Step 4: EGM.md da raiz e dos pacotes.** Atualizar os nomes de classes e fluxos. Criar os dois EGM.md novos descrevendo cada pacote:
  - `elevenlabs/`: única parte que conhece o JSON do Scribe.
  - `transcription/turn/`: agrupamento neutro, sem cache.
- [ ] **Step 5: Verificar.**
  - `grep -rli deepgram . --include=*.md` devolve só `docs/` (histórico) e `concepts_brief.md`.
  - `./build.sh` termina com PASS.
- [ ] **Step 6: Commit.** `git commit -m "docs: ElevenLabs no lugar da Deepgram e log da exceção de SQL"`.

---

## Fora do código (autor)

- No `.env` e no systemd: `DEEPGRAM_API_KEY` vira `ELEVENLABS_API_KEY`. No banco de dev, rodar os comandos da Task 4, Step 1.
- Frontend: remover o uso de `confidence`.
- Verificação manual (spec, "Verification Plan"):
  - CDR real de uma das 30 chamadas;
  - no máximo 2 valores de `speaker`;
  - `audio_seconds` com tolerância de ±1 s;
  - GET de detalhe em menos de 500 ms;
  - resposta da ElevenLabs em menos de 150 s.
