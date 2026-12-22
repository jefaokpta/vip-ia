# Busca semântica nas conversas das chamadas

*   **Autor:** jefaokpta
*   **Status:** Approved
*   **Data:** 2026-12-22

--------------------------------------------------------------------------------

## Visão geral

O relatório de chamadas ganha uma busca pelo conteúdo da conversa. O supervisor digita um assunto ("cancelamento"),
uma frase que o cliente pode ter dito ("quero falar com o gerente") ou uma situação ("cliente reclamou de cobrança
duplicada"). A tabela passa a mostrar só as chamadas do período exibido cuja conversa tem um trecho com sentido
parecido, mesmo sem as mesmas palavras.

Tudo roda no vip-ia com o MySQL 8.4 que já existe. Quando uma transcrição termina, o vip-ia divide a conversa em
trechos e pede ao OpenRouter um embedding por trecho: uma lista de números que representa o sentido do texto. Os
vetores ficam gravados em BLOB numa tabela própria. Na busca, o vip-ia gera o embedding do texto digitado e compara com
os trechos das chamadas do período; os mais próximos viram o resultado.

A entrega tem três fases:

1. **Busca semântica por trechos** (este documento detalha esta fase).
2. **Busca textual complementar:** índice `FULLTEXT` com parser ngram no texto dos trechos, para frases exatas,
   combinado com a nota semântica.
3. **Vetor por chamada para situações:** um resumo curto de cada chamada feito pelo LLM, com um embedding próprio,
   para situações espalhadas pela conversa toda.

## O problema

Hoje o relatório só filtra por data, status, centro de custo e por texto da data, origem e destino. Para achar
"as ligações em que o cliente pediu cancelamento", o supervisor precisa abrir chamada por chamada e ler a transcrição
ou a análise dos agentes. Com 1.000 chamadas por dia numa empresa grande, isso não é viável.

Os agentes de IA respondem perguntas fixas, escritas antes. Eles não atendem uma pergunta nova que surge no dia,
como "quem falou do problema do boleto de ontem?".

Uma busca por palavra exata também não resolve. O cliente diz "quero sair", "não quero mais o plano" ou "vou trocar
de operadora", e todas querem dizer cancelamento.

A dificuldade técnica é o volume, sem banco vetorial nem MySQL 9. Uma empresa grande gera cerca de 60 mil chamadas
em 2 meses, o período máximo do relatório. São cerca de 420 mil trechos, e o MySQL 8.4 não calcula semelhança entre
vetores. Ler e comparar tudo do banco a cada busca levaria dezenas de segundos e pesaria na mesma JVM que processa as
filas de transcrição e agentes.

## Objetivos

*   O supervisor busca por assunto, frase ou situação no período exibido e recebe as chamadas parecidas no lugar das
    linhas da tabela, cada uma com o melhor trecho e uma faixa (Alta, Média ou Baixa).
*   A busca nunca devolve chamadas de outra empresa e segue a mesma regra de acesso dos agentes de IA: supervisor ou
    acima, com módulo IA, em empresa com o serviço IA.
*   A busca informa a cobertura ("buscou em X de Y chamadas"). Assim o supervisor sabe se "nada encontrado" quer
    dizer que ninguém falou disso ou que as chamadas não têm embedding.
*   Sem candidatas no período, a busca aponta a chamada mais parecida fora dele, com a data, e oferece aumentar o
    período até o limite de 2 meses do relatório.
*   Os indicadores, o gráfico e o resumo do dia passam a refletir só as chamadas encontradas, com um aviso e um botão
    "Limpar busca" que volta ao período sem recarregar.
*   Meta de desempenho, a confirmar por medição: busca em 2 meses de uma empresa grande (~420 mil trechos) em até
    ~5 s com cache carregado e até ~15 s sem cache, sem atrasar as filas.
*   Toda chamada transcrita depois da entrada no ar ganha embeddings. Se a criação falhar depois das tentativas, a
    chamada fica sem embedding e isso aparece na cobertura.

## Não objetivos

*   MySQL 9, HeatWave ou banco vetorial externo.
*   Embeddings de chamadas transcritas antes da funcionalidade entrar no ar. A busca começa vazia.
*   Recriar embeddings depois de trocar de modelo, escolhendo período e empresa. Fica para o futuro; o desenho só
    precisa não impedir isso.
*   Mais de um modelo de embedding, modelo reserva ou modelo por empresa.
*   Busca entre empresas ou fora do relatório de chamadas.
*   Fases 2 (busca textual) e 3 (vetor por chamada): ficam em documentos ou entregas seguintes.

## Perguntas em aberto

*   **Modelo de embedding inicial:** qual modelo do OpenRouter, com quantos números por vetor (512 a 768) e em que
    custo por milhão de tokens.
*   **Tamanho dos trechos:** quantas falas seguidas por trecho e se há sobreposição entre trechos. Precisa de teste com
    conversas reais.
*   **Nota mínima inicial e faixas:** valores de corte para Alta, Média e Baixa no modelo escolhido, calibrados com
    buscas de exemplo.
*   **Teto de período da busca:** só se a medição com 420 mil trechos passar da meta de tempo.

## Jornadas críticas

### Jornada 1: achar chamadas por assunto

*   **Dado** um supervisor com módulo IA, numa empresa com o serviço IA, vendo o relatório de 01/12 a 21/12, com
    chamadas que já têm embedding.
*   **Quando** ele digita "cliente quer cancelar o plano" e clica em Buscar.
*   **Então** a tabela mostra só as chamadas parecidas, da mais para a menos parecida, cada uma com a faixa e o trecho
    que casou. Os indicadores e o gráfico refletem essas chamadas, um aviso diz "23 chamadas parecidas — buscou em
    20.950 de 21.000" e "Limpar busca" restaura o período.

### Jornada 2: nada no período

*   **Dado** o mesmo supervisor vendo só o dia de hoje.
*   **Quando** a busca não encontra nenhuma chamada acima da nota mínima.
*   **Então** a tela diz que nada parecido foi encontrado no período, informa a cobertura e, se houver, mostra "mais
    parecida: 12/12, faixa Média", com um botão que aumenta o período até incluir essa data, dentro de 2 meses.

### Jornada 3: falha na criação do embedding

*   **Dado** que o OpenRouter fica fora do ar por 1 hora.
*   **Quando** as transcrições dessa hora terminam.
*   **Então** a fila de embeddings tenta de novo com espera crescente; o que voltar a tempo ganha embedding. O que
    esgotar as tentativas fica sem embedding, as transcrições e agentes seguem normais, e a cobertura das buscas
    mostra essas chamadas como não incluídas.

### Jornada 4: acesso negado

*   **Dado** um operador sem módulo IA, ou um supervisor de outra empresa.
*   **Quando** ele abre o relatório ou chama a API de busca diretamente.
*   **Então** o campo de busca não aparece e a API recusa com 403. Nenhuma chamada de outra empresa é devolvida em
    nenhum caso.

## Plano técnico (arquitetura)

### Fluxo

```
Transcrição concluída (TranscriptionCompletionService.complete)
  └─ mesma transação: cria embedding_job PENDING (transcrição + modelo atual)
                          │
EmbeddingJobScheduler ──► EmbeddingJobProcessor (claim, tentativas, recuperação de presos)
                          ├─ monta as falas (mesma função do detalhe da chamada)
                          ├─ divide em trechos (ChunkSplitter)
                          ├─ 1 chamada de embeddings no OpenRouter com todos os trechos
                          ├─ quantiza em int8 (VectorCodec)
                          └─ grava call_chunk + usage_record, job DONE (ou FAILED após N tentativas)

Relatório ──POST /search──► SearchController (AGENT_READER, empresa do token)
                              ├─ embedding da consulta (cache curto por texto)
                              ├─ VectorStore.topK(empresa, modelo, de, até, vetor, k)
                              │    ├─ por dia: cache em memória (empresa, modelo, dia)
                              │    └─ falta no cache: lê o dia do MySQL em fluxo e guarda
                              ├─ agrupa por cdrUniqueId (melhor trecho), aplica faixas
                              ├─ cobertura: chamadas com embedding / transcrições do período
                              └─ sem candidatas: melhor chamada fora do período (até 2 meses)
```

### Componentes novos no vip-ia (pacote `search`)

- **Configuração do modelo de embedding.** Uma linha única de configuração da plataforma, no padrão de
  `llm_price_limit`, com modelo, número de dimensões e cortes das faixas Alta, Média e Baixa. É editável por
  SAAS_SUPPORT e SAAS_ADMIN e fica separada de `llm_model`. Trocar o modelo vale só para os próximos embeddings e
  buscas; os trechos do modelo antigo deixam de ser buscados.
- **Fila `embedding_job`.** Segue o padrão de `agent_run` e `proactive_run`: status, tentativas, próxima tentativa,
  último erro e recuperação de itens presos ao subir. É única por (transcrição, modelo) e roda no agendador já
  existente. Erros temporários (timeout, 429, 5xx) tentam de novo com espera crescente. Erros permanentes e tentativas
  esgotadas viram FAILED. Uma falha aqui nunca afeta a transcrição nem os agentes.
- **Divisão em trechos (`ChunkSplitter`).** Reaproveita a montagem de falas hoje feita em
  `TranscriptionApiService.toDetails`, que passa a ser uma função compartilhada, para que o trecho mostrado bata com o
  detalhe da chamada. Cada trecho junta falas seguidas até um tamanho alvo, com uma fala de sobreposição, e guarda o
  texto com os nomes dos locutores e o segundo de início.
- **Cliente de embeddings (`EmbeddingClient`).** É uma interface com implementação sobre o `EmbeddingModel` do Spring
  AI, que já está no projeto pelo starter OpenAI apontado para o OpenRouter. Usa o modelo e as dimensões da
  configuração. Nos testes, uma implementação falsa e determinística.
- **`VectorCodec`.** Converte float para int8 com um fator de escala por vetor (BLOB de `dims` bytes mais o fator) e
  calcula o produto escalar sobre os vetores normalizados. Tem testes unitários puros.
- **`VectorStore`.** A única peça que sabe onde os vetores estão: `topK(company, model, from, to, query, k)`.
  - Implementação: cache em memória por (empresa, modelo, dia), carregado sob demanda com `JdbcTemplate` e
    `fetchSize`, e descartado por tamanho total (teto configurável, ~1 GB) e por idade.
  - O dia de hoje não é cacheado, porque recebe trechos novos o tempo todo. Ele é lido do banco a cada busca, o que é
    barato (cerca de 7 mil trechos).
  - Durante a varredura, mantém só os K melhores trechos em um heap.
- **Busca (`SearchService` e `SearchController`).**
  - Limite de 2 buscas simultâneas por instância e tempo máximo de ~15 s.
  - Agrupa os trechos por `cdrUniqueId`, junta as várias gravações de uma chamada, aplica as faixas e devolve até 200
    chamadas ordenadas por nota.
  - Consumo: grava os tokens da consulta em `usage_record` com o tipo `EMBEDDING` e a empresa; o texto buscado não é gravado.

### Banco (MySQL 8.4)

- `call_chunk`: id, `company_id`, `cdr_unique_id`, `transcription_id`, `call_start_time`, `chunk_idx`, `start_second`,
  `text`, `model`, `dims`, `vector` (BLOB), `scale`, `created_at`.
  - Índice por (`company_id`, `model`, `call_start_time`) para carregar um dia de uma empresa.
  - Único por (`transcription_id`, `model`, `chunk_idx`).
- `embedding_job`: no padrão das outras filas.
- Linha de configuração do embedding: em `platform_prompt` ou numa tabela própria pequena (detalhe para a seção de
  implementação).

Ordem de grandeza: 420 mil trechos × 768 bytes ≈ 320 MB de vetores para uma empresa grande em 2 meses, mais o texto
dos trechos (~1,5 KB cada, só lido para os vencedores).

### API

- `POST /search`, com `AGENT_READER` e CORS registrado.
- Entrada: `{ query, from, to, limit }`, com o período em datas de Brasília e no máximo 2 meses.
- Saída: `{ results: [{ cdrUniqueId, band, score, excerpt, startSecond, moreMatches }], coverage: { indexed, total },
  closestOutside: { cdrUniqueId, date, band } | null, truncated }`.
- A empresa sai só do token.
- A cobertura conta as transcrições DONE do período contra as que têm `call_chunk` do modelo atual.

### Frontend (relatório de chamadas)

- Campo "Buscar na conversa", com botão e indicador de andamento, visível só para quem vê IA (mesma regra dos resumos
  proativos).
- O resultado fica num signal separado; as chamadas carregadas não mudam.
  - Com busca ativa, a tabela, os indicadores, o gráfico e o resumo do dia usam só as chamadas encontradas.
  - Um aviso mostra a contagem, a cobertura e o botão "Limpar busca".
  - A pesquisa de texto atual continua filtrando dentro do resultado.
- Colunas extras com busca ativa: faixa e trecho, mais um link para o detalhe da chamada.
- Ordem padrão por relevância, com opção de ordenar por data.
- Sem candidatas, mostra a mais parecida fora do período e o botão de aumentar o período.
- Nova busca ou troca de período cancela a busca anterior.

### Riscos e como o desenho responde

- **Memória da JVM:** teto do cache, 2 buscas por vez e carga por dia sob demanda. Se a medição mostrar pressão,
  entra o teto de período da busca.
- **Várias instâncias do vip-ia:** cada uma tem seu cache, o que só repete a carga e não quebra o resultado.
- **Modelo descontinuado no OpenRouter:** os embeddings novos falham (FAILED, visível na cobertura) até a plataforma
  trocar o modelo.
- **Fila compartilhada:** o agendador é um único thread. Uma chamada de embeddings por transcrição, com timeout de
  ~10 s, limita o atraso que ela causa às outras filas.

## Alternativas consideradas

### MySQL 9 com o tipo `VECTOR`

O MySQL 9 traz o tipo `VECTOR(n)` e funções de conversão (`STRING_TO_VECTOR`, `VECTOR_DIM`). A função `DISTANCE()`,
que calcula a semelhança, e o índice vetorial são do MySQL HeatWave, o serviço gerenciado da Oracle, e não da edição
Community que usamos. Sem eles, o banco só guarda os vetores, o mesmo papel do BLOB. A linha 9.x também não tem suporte
longo como a 8.4, e a troca exigiria migrar o banco recém-preparado para produção.

Rejeitada pelo autor: não há ganho de busca no Community, há custo de migração e a versão tem suporte curto. O vetor
gravado como int8 com modelo e dimensões continua conversível para `VECTOR` no futuro.

### Banco vetorial ou HeatWave

Um banco vetorial (pgvector, Qdrant e similares) ou o HeatWave fariam a busca com índice e sem carregar vetores na
JVM.

Rejeitada pelo autor: o requisito é usar só o MySQL do vip-ia. Um banco a mais significa outra peça para operar,
fazer backup e proteger, e o HeatWave tira o banco da infraestrutura própria.

### Calcular a semelhança no MySQL 8.4 com SQL

Seria possível guardar os números em colunas ou em JSON e calcular o produto escalar em SQL. O MySQL percorreria todas
as linhas do período, número a número, sem índice que ajude.

Rejeitada: o MySQL faria esse cálculo muito mais devagar que a JVM e ocuparia o banco usado pelas filas. A leitura em
BLOB com cálculo no vip-ia dá o mesmo resultado com menos carga no banco.

### Ler os vetores do banco a cada busca, sem cache

É a forma mais simples. Em float32 com 1.536 números, porém, 2 meses de uma empresa grande são cerca de 2,5 GB lidos
por busca, o que leva dezenas de segundos e ocupa memória e conexões da mesma JVM das filas.

Rejeitada na revisão: não atinge a meta de tempo. O desenho adotou int8, vetores menores e cache por empresa e dia.

### Um vetor por chamada inteira

Um único embedding por conversa é mais barato e mais simples. Em 10 minutos de conversa, porém, uma frase específica
("quero cancelar") se dilui na média do resto.

Rejeitada pelo autor: o supervisor procura frases e assuntos pontuais. O vetor por chamada volta só como complemento
na fase 3, feito a partir de um resumo, para situações.

### Três modelos de embedding com prioridade

Como nos modelos de chat, um modelo reserva assumiria quando o principal falhasse. Mas vetores de modelos diferentes
não se comparam: a busca teria de gerar um embedding da consulta por modelo presente no período, e as notas teriam
escalas diferentes.

Rejeitada pelo autor: complica a busca. Com um modelo só, uma falha deixa a chamada sem embedding, e isso aparece na
cobertura.

### Guardar o modelo de embedding em `llm_model`

Reaproveitaria a tela e a tabela de modelos existentes. Mas `llm_model` existe para a troca automática entre modelos
de chat, com prioridade, o que não serve para embeddings.

Rejeitada na revisão: a configuração do embedding fica separada.

### Só busca textual (`FULLTEXT`)

Mais simples, sem custo de API e boa para frases exatas, mas não acha sinônimos nem situações descritas com outras
palavras.

Rejeitada pelo autor como solução única. Entra como complemento na fase 2.

### Gerar embeddings das chamadas antigas

Preencheria a busca desde o primeiro dia, com custo de API e carga proporcionais ao histórico.

Rejeitada pelo autor: a busca começa vazia e só cobre as chamadas novas. A cobertura mostra isso ao supervisor.

## Implementação detalhada (fase 1)

Caminhos relativos à raiz de cada repositório. Pacote Kotlin base: `br/com/vipsolutions/vipia` (abreviado `…/vipia`).

### Decisões de implementação fixadas aqui

- **Funcionalidade desligada até haver modelo.** A configuração nasce com `model` nulo. Sem modelo, nenhuma fila de
  embedding é criada, `POST /search` responde 409 "busca não configurada" e o campo não aparece no relatório. Assim a
  escolha do modelo inicial (pergunta em aberto) não bloqueia o deploy. A plataforma liga a busca na tela de
  configuração.
- **Trechos:** alvo de ~1.200 caracteres por trecho, com falas inteiras e uma fala de sobreposição com o trecho
  anterior. Uma fala maior que o alvo vira trecho sozinha, cortada em ~2.000 caracteres. Os valores ficam em
  `application.yml` (`vip-ia.search.chunk-target-chars`, `chunk-max-chars`) para ajuste após teste.
- **Tentativas:** 5, com backoff exponencial de base 5 min (`RetryPolicy`): esperas de 5, 10, 20 e 40 minutos, cobrindo
  cerca de 1 hora de OpenRouter fora do ar. Timeout HTTP de 10 s.
- **Faixas:** `bandHigh`, `bandMedium` e `bandLow` (nota mínima) gravados na configuração. Valores iniciais de 0,60,
  0,45 e 0,35, a recalibrar por modelo.
- **Cache:** teto de 1 GB (`vip-ia.search.cache-max-bytes`), entradas sem uso por 30 min descartadas, dia de hoje
  (Brasília) nunca cacheado. Um semáforo de 2 permissões; quem não consegue em 2 s recebe 429 "busca ocupada".
- **Privacidade (decidido pelo autor):** o texto buscado não é gravado em lugar nenhum, nem em log de auditoria; só
  o consumo vai para `usage_record`, com o tipo `EMBEDDING`. O cache de 10 min do embedding da consulta fica só em
  memória.
- **Link do trecho (decidido pelo autor):** abre o detalhe da chamada, sem posicionar a transcrição no trecho.
- **Resultado:** K = 2.000 trechos no heap, agrupados em até 200 chamadas.
- **Mais parecida fora do período:** procura até 2 meses antes do início do período, ou até hoje se o período é
  antigo. Só roda quando o período não tem candidatas.

### Banco

1. `src/main/resources/db/migration/create_call_chunk.sql` (novo): tabelas `call_chunk`, `embedding_job` e
   `embedding_config` (linha única id = 1, `model` NULL, `dims` 768, faixas iniciais). É a migration de produção desta
   fase.
   - `call_chunk`: colunas do plano técnico, mais `INDEX (company_id, model, call_start_time)`, `UNIQUE
     (transcription_id, model, chunk_idx)` e `INDEX (cdr_unique_id)`.
   - `embedding_job`: `transcription_id`, `company_id`, `model`, `status`, `attempts`, `next_attempt_at`,
     `last_error`, datas, `UNIQUE (transcription_id, model)` e `INDEX (status, next_attempt_at)`.
2. `src/test/resources/schema.sql`: espelho H2 das três tabelas.
3. `docs/db-migrations-log.md`: nova seção com o script a rodar.
4. `src/main/resources/db/migration/EGM.md`: lista o novo script.

### Backend (vip-ia)

5. `…/vipia/transcription/turn/TurnService.kt` (reuso): a divisão em trechos usa as mesmas falas que o detalhe da
   chamada mostra, com nomes dos locutores e segundo de início. Se faltar algum dado, ele é acrescentado aqui, sem
   mudar a resposta de `TranscriptionApiService`.
7. `…/vipia/transcription/TranscriptionCompletionService.kt`: na mesma transação, chama
   `EmbeddingJobService.enqueue(companyId, transcriptionId, now)`, que não faz nada quando a busca está desligada.
8. `…/vipia/search/EmbeddingConfigRepository.kt` e `EmbeddingConfig.kt` (novos): leitura e gravação da linha única.
9. `…/vipia/search/api/EmbeddingConfigController.kt` (novo): `GET` e `PUT /internal/embedding-config`, só
   SAAS_SUPPORT e SAAS_ADMIN, com validação de dimensões (de 256 a 1.536) e da ordem das faixas. Trocar o modelo
   exige confirmar que os trechos antigos deixam de ser buscados (campo `confirmModelChange`).
10. `…/vipia/search/EmbeddingJobEntity.kt`, `EmbeddingJobRepository.kt`, `EmbeddingJobService.kt` (novos): fila no
    padrão de `AgentRunRepository` (claim atômico, `markDone`, `markRetry`, `markFailed`, recuperação de presos).
11. `…/vipia/search/EmbeddingJobProcessor.kt` e `EmbeddingJobScheduler.kt` (novos): pega um item, lê a transcrição,
    divide em trechos, chama o cliente, quantiza e grava os trechos e o consumo numa transação. Se a transcrição foi
    excluída ou não tem falas, o item vira DONE sem trechos. Se o modelo mudou desde o enfileiramento, vira FAILED
    com o motivo.
12. `…/vipia/search/ChunkSplitter.kt` (novo): função pura com as regras de tamanho acima.
13. `…/vipia/search/EmbeddingClient.kt` (novo): interface `embed(texts, model, dims): EmbeddingResult(vectors,
    tokens)`. Implementação `SpringAiEmbeddingClient` sobre o `EmbeddingModel` do Spring AI 2.1, com
    `OpenAiEmbeddingOptions` por requisição (modelo e `dimensions`), usando a base-url e a chave do OpenRouter já
    configuradas.
14. `src/main/resources/application.yml`: `spring.ai.model.embedding: openai` e o bloco `vip-ia.search.*`.
15. `…/vipia/search/VectorCodec.kt` (novo): normaliza, quantiza para int8 com escala, serializa para bytes e calcula o
    produto escalar.
16. `…/vipia/search/CallChunkEntity.kt` e `CallChunkRepository.kt` (novos): gravação em lote; leitura em fluxo por
    (empresa, modelo, intervalo de tempo) com `JdbcTemplate` e `fetchSize`, trazendo só id, `cdr_unique_id`, início,
    vetor e escala; leitura do texto só para os trechos vencedores.
17. `…/vipia/search/VectorStore.kt` (novo): `topK` com cache por (empresa, modelo, dia de Brasília), teto de memória e
    descarte por idade.
18. `…/vipia/search/SearchService.kt` (novo): valida o período (máximo de 2 meses), aplica o semáforo e o tempo
    máximo, gera o embedding da consulta (cache de 10 min por modelo e texto), chama o `VectorStore`, agrupa por
    chamada, aplica as faixas, calcula a cobertura, procura a mais parecida fora do período e grava o consumo.
19. `…/vipia/search/api/SearchController.kt` e `dto/SearchDtos.kt` (novos): `POST /search` com `AGENT_READER`, além de
    `GET /search/status`, que diz ao frontend se a busca está ligada.
20. `…/vipia/auth/SecurityConfig.kt`: CORS para `/search`, `/search/status` e `/internal/embedding-config`.
21. `…/vipia/usage/UsageType.kt` e `UsageService.kt`: novo tipo `EMBEDDING`, usado tanto na criação dos trechos
    (`reference_id` = transcrição) quanto na busca (`reference_id` = 0, pois a busca não tem registro próprio), com
    `recordEmbedding(companyId, referenceId, model, tokens, now)`. O custo segue a mesma regra dos outros usos do
    OpenRouter.
22. `…/vipia/transcription/...` exclusão: quando uma transcrição é apagada (se existir esse caminho), apagar seus
    `call_chunk` e `embedding_job`. A verificação faz parte da tarefa.

### Testes (vip-ia)

23. `src/test/kotlin/…/search/ChunkSplitterTest.kt`: tamanhos, sobreposição, fala gigante, transcrição vazia.
24. `…/search/VectorCodecTest.kt`: ida e volta, erro de quantização dentro do limite, produto escalar de vetores
    iguais ≈ 1.
25. `…/search/EmbeddingJobProcessorTest.kt`: sucesso grava trechos e consumo; erro temporário agenda retry; esgotado
    vira FAILED; busca desligada não cria item; modelo trocado vira FAILED; falha não mexe na transcrição.
26. `…/search/VectorStoreTest.kt`: top-K correto; o cache não mistura empresas nem modelos; hoje não é cacheado;
    descarte por teto.
27. `…/search/api/SearchControllerTest.kt`: 401 sem token, 403 sem módulo IA, isolamento entre empresas, período
    inválido, 409 com a busca desligada, cobertura, mais parecida fora do período, faixas.
28. `…/search/api/EmbeddingConfigControllerTest.kt`: só SAAS, validações, troca de modelo exige confirmação.
29. `…/transcription/TranscriptionCompletionServiceTest.kt` (ajuste): enfileira o embedding junto com os agentes.
30. Cliente falso `FakeEmbeddingClient` em `src/test/kotlin/…/support/`, com vetores determinísticos por texto.

### Frontend

31. `src/app/types/search.ts` (novo): tipos de requisição, resultado, cobertura e configuração.
32. `src/app/pabx/report/search.service.ts` e spec (novos): `search()` e `status()` com `executeRequest` e timeout de
    20 s.
33. `src/app/pabx/report/report.page.ts` e spec:
    - campo "Buscar na conversa" com botão, indicador de andamento e cancelamento, só com `canSeeProactive` e a
      busca ligada;
    - signal `searchResult`;
    - `visibleCdrs` computado (encontradas, na ordem de relevância, ou o período);
    - tabela, KPIs, gráfico, resumo do dia e exportação usam `visibleCdrs`;
    - colunas de faixa e trecho;
    - aviso com contagem, cobertura e "Limpar busca";
    - estado sem candidatas com a mais parecida fora do período e "Aumentar período";
    - trocar o período limpa a busca.
34. `src/app/pabx/report/report-csv.ts` e spec: com busca ativa, exporta também faixa e trecho.
35. `src/app/ia/embedding-config.page.ts` e spec (novos), `src/app/ia/platform.service.ts` e
    `src/app/ia/ia.routes.ts`: tela SAAS para modelo, dimensões e faixas, com aviso na troca de modelo. Também entra
    no menu ao lado de Modelos.
36. `src/app/layout/…` menu: item da nova tela para SAAS_SUPPORT e SAAS_ADMIN.

### Documentação

37. `vip-ia/docs/agentes-ia.md`: seção "Busca na conversa" para o usuário (o que faz, cobertura, faixas e o fato de
    começar vazia).
38. `vip-ia/AGENTS.md` e `vip-ia/EGM.md`: novo pacote `search` e nova fila no agendador.
39. `vip-ia/docs/designs/busca-semantica.md`: este documento finalizado.

### Ordem de entrega

1. Banco, configuração e fila de embeddings (itens 1–16 e 21), com testes. A partir daqui as chamadas novas já
   ganham trechos.
2. Busca e API (17–20), com testes de isolamento e medição de tempo com ~420 mil trechos sintéticos.
3. Frontend (31–36).
4. Documentação e revisão independente.
