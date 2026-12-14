# transcription/provider

## Overview
Porta (interface) de speech-to-text usada pelo pipeline de transcrição, independente de fornecedor. Em produção é implementada por `ElevenLabsTranscriptionProvider` ([`../../elevenlabs`](../../elevenlabs/EGM.md)); nos testes, por um fake.

## Interface
- `TranscriptionProvider` (interface)
  - `transcribe(audio: ByteArray): TranscriptionResult`
- `TranscriptionResult(transcript: String, audioSeconds: Double, language: String, model: String, providerTranscriptionId: String?, rawResponse: String)`
- `TranscriptionFailedException(message: String, retryable: Boolean, cause: Throwable? = null)`

## Invariants
- Falhas de transcrição devem ser sinalizadas com `TranscriptionFailedException`; o campo `retryable` decide entre `RETRY` (com backoff) e `FAILED` imediato no `TranscriptionProcessor`.
- `rawResponse` é o JSON do provedor, gravado intacto; os turnos de fala saem dele na leitura (ver [`../turn`](../turn/EGM.md)).

## Side Effects
- None (apenas contrato; os efeitos ficam na implementação).

## Verification
- Run: `./tests.sh --tests 'br.com.vipsolutions.vipia.transcription.*'` (na raiz `vip-ia/`)
