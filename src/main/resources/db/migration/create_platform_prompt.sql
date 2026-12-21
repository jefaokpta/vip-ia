-- Os textos têm acentos: sem isto, um cliente em outro charset os grava corrompidos.
SET NAMES utf8mb4;

-- Prompts da plataforma:
--   1 = system prompt dos agentes por chamada, enviado antes da transcrição
--   2 = system prompt dos agentes proativos
--   3 = identificação dos locutores (em branco desliga a identificação)
CREATE TABLE IF NOT EXISTS platform_prompt
(
    id         INT          NOT NULL PRIMARY KEY,
    content    TEXT         NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL
) DEFAULT CHARSET = utf8mb4;

INSERT INTO platform_prompt (id, content, updated_at)
VALUES (1,
        'Você receberá a transcrição de uma chamada telefônica, com as falas separadas por locutor. Responda sempre em português do Brasil.',
        NOW(3)),
       (2,
        'Você receberá respostas de um agente sobre várias chamadas telefônicas do dia, uma por bloco. Responda sempre em português do Brasil.',
        NOW(3)),
       (3,
        'Identifique o nome de cada locutor da transcrição a seguir. Use apenas nomes que a própria pessoa diz ou pelos quais é chamada na conversa; não deduza nem invente. Se não tiver certeza, use null. Responda somente com um JSON no formato {"0": "Nome", "1": null}, usando o número do locutor (Pessoa A = 0, Pessoa B = 1, …).',
        NOW(3))
ON DUPLICATE KEY UPDATE id = id;
