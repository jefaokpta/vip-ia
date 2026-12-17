-- Identificação dos locutores: mapa locutor -> nome inferido pelo LLM (a resposta bruta da ElevenLabs não muda).
-- speaker_status: NULL = não tentado, PROCESSING, DONE, FAILED.
ALTER TABLE transcription
    ADD COLUMN speaker_names     TEXT        NULL,
    ADD COLUMN speaker_status    VARCHAR(20) NULL,
    ADD COLUMN speaker_status_at DATETIME(3) NULL;

-- Prompt de identificação dos locutores (linha 3 de platform_prompt). Em branco desliga a identificação.
INSERT INTO platform_prompt (id, content, updated_at)
VALUES (3, 'Identifique o nome de cada locutor da transcrição a seguir. Use apenas nomes que a própria pessoa diz ou pelos quais é chamada na conversa; não deduza nem invente. Se não tiver certeza, use null. Responda somente com um JSON no formato {"0": "Nome", "1": null}, usando o número do locutor (Pessoa A = 0, Pessoa B = 1, …).', NOW(3))
ON DUPLICATE KEY UPDATE id = id;
