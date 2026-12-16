-- Rodar com cliente UTF-8: mysql --default-character-set=utf8mb4 (o texto inicial tem acentos).
-- System prompt global da plataforma (linha única id = 1), enviado antes da transcrição em todos os agentes.
CREATE TABLE IF NOT EXISTS platform_prompt
(
    id         INT          NOT NULL PRIMARY KEY,
    content    TEXT         NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL
) DEFAULT CHARSET = utf8mb4;

INSERT INTO platform_prompt (id, content, updated_at)
VALUES (1,
        'Você receberá a transcrição de uma chamada telefônica, com as falas separadas por locutor. Responda sempre em português do Brasil.',
        NOW(3))
ON DUPLICATE KEY UPDATE id = id;
