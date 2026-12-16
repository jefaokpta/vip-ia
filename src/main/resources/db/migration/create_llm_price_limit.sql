-- Preço máximo por provedor no OpenRouter (provider.max_price), em US$ por milhão de tokens. Linha única id = 1.
CREATE TABLE IF NOT EXISTS llm_price_limit
(
    id                   INT            NOT NULL PRIMARY KEY,
    max_prompt_price     DECIMAL(10, 4) NULL,
    max_completion_price DECIMAL(10, 4) NULL,
    updated_at           TIMESTAMP(3)   NOT NULL
) DEFAULT CHARSET = utf8mb4;

INSERT INTO llm_price_limit (id, max_prompt_price, max_completion_price, updated_at)
VALUES (1, 0.15, 0.40, NOW(3))
ON DUPLICATE KEY UPDATE id = id;
