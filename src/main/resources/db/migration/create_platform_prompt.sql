-- System prompt global da plataforma (linha única id = 1), enviado antes da transcrição em todos os agentes.
CREATE TABLE IF NOT EXISTS platform_prompt
(
    id         INT          NOT NULL PRIMARY KEY,
    content    TEXT         NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL
);

INSERT INTO platform_prompt (id, content, updated_at)
VALUES (1,
        'Você receberá a transcrição de uma chamada telefônica, com as falas separadas por locutor. Responda sempre em português do Brasil.',
        NOW(3))
ON DUPLICATE KEY UPDATE id = id;
