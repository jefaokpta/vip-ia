# elevenlabs

## Overview
Integração com o Scribe v3 da ElevenLabs (speech-to-text), sem SDK, sobre o `RestClient` do Spring. É a única parte do código que conhece o formato do JSON da ElevenLabs; o resto do sistema só enxerga `TranscriptionResult` e `Word`.

## Interface
- `ElevenLabsTranscriptionProvider` (`@Component`, implementa `TranscriptionProvider`): `transcribe(audio: ByteArray): TranscriptionResult`. Envia `POST /v1/speech-to-text` multipart com `file`, `model_id`, `language_code` (de `TranscriptionProperties.language`), `diarize=true`, `num_speakers=2` e `tag_audio_events=false`. Mesmo com `num_speakers=2`, a API pode devolver mais falantes (caso real de URA em `response-ivr-three-speakers.json`).
- `ElevenLabsProperties` (`@ConfigurationProperties(prefix = "elevenlabs")`): `apiKey`, `baseUrl`, `model`, `timeoutSeconds`.
- `ElevenLabsConfig`: bean `elevenLabsRestClientBuilder` (`RestClient.Builder` com `baseUrl`, header `xi-api-key` e read timeout).
- `ElevenLabsWords` (`@Component`): `readResponse(json): ElevenLabsResponse` e `parse(json): List<Word>`; `speaker_N` vira `N`, `word`/`spacing` viram `WordType.WORD`/`SPACING` e qualquer outro tipo vira `AUDIO_EVENT`.
- `ElevenLabsResponse`, `ElevenLabsWord`: modelos do JSON (campos desconhecidos são ignorados).

## Invariants
- O provider deve receber o builder com `@Qualifier("elevenLabsRestClientBuilder")`: o bean substitui o `RestClient.Builder` automático do Boot em todo o contexto, e outro consumidor (ex.: Spring AI/OpenRouter na fase 2) herdaria o header `xi-api-key` da ElevenLabs.
- Classificação de erro: 408, 429, 5xx e `ResourceAccessException` são retentáveis; 401/402/403 não são retentáveis e geram `logger.error` (problema de conta); outros 4xx, corpo vazio e JSON inválido não são retentáveis.
- `audioSeconds` vem de `audio_duration_secs`; se ausente, do `end` da última palavra com tempo; se também ausente, 0.
- `TranscriptionResult.rawResponse` é o corpo da resposta, intacto; `model` é o configurado em `elevenlabs.model`.
- Mensagens de erro truncam o corpo da resposta em 500 caracteres.

## Side Effects
- Chamada HTTP paga à ElevenLabs, com read timeout `elevenlabs.timeout-seconds` (300 em `main`, 30 em teste). Nunca chamada em testes.

## Verification
- Run: `./tests.sh --tests 'br.com.vipsolutions.vipia.elevenlabs.*'` (na raiz `vip-ia/`)
