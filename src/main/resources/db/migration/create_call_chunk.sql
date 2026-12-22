-- Busca semântica nas conversas (fase 1): configuração do modelo de embedding, fila e trechos com o vetor em int8.

-- Linha única id = 1. Sem modelo (NULL) a busca fica desligada; as faixas são recalibradas ao escolher o modelo.
CREATE TABLE embedding_config
(
    id          INT           NOT NULL PRIMARY KEY,
    model       VARCHAR(100)  NULL,
    dims        INT           NOT NULL,
    band_high   DECIMAL(4, 3) NOT NULL,
    band_medium DECIMAL(4, 3) NOT NULL,
    band_low    DECIMAL(4, 3) NOT NULL,
    updated_at  DATETIME(3)   NOT NULL
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

INSERT INTO embedding_config (id, model, dims, band_high, band_medium, band_low, updated_at)
VALUES (1, NULL, 768, 0.600, 0.450, 0.350, NOW(3))
ON DUPLICATE KEY UPDATE id = id;

CREATE TABLE embedding_job
(
    id               BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    company_id       VARCHAR(255)    NOT NULL,
    transcription_id BIGINT UNSIGNED NOT NULL,
    model            VARCHAR(100)    NOT NULL,
    status           VARCHAR(20)     NOT NULL,
    attempts         INT             NOT NULL DEFAULT 0,
    next_attempt_at  DATETIME(3)     NOT NULL,
    last_error       VARCHAR(1000)   NULL,
    created_at       DATETIME(3)     NOT NULL,
    updated_at       DATETIME(3)     NOT NULL,
    UNIQUE KEY uk_embedding_job (transcription_id, model),
    INDEX idx_embedding_job_due (status, next_attempt_at)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- vector: um byte por dimensão (int8); valor real = byte × scale, sobre o vetor normalizado.
CREATE TABLE call_chunk
(
    id               BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    company_id       VARCHAR(255)    NOT NULL,
    cdr_unique_id    VARCHAR(255)    NOT NULL,
    transcription_id BIGINT UNSIGNED NOT NULL,
    call_start_time  DATETIME(3)     NOT NULL,
    chunk_idx        INT             NOT NULL,
    start_second     DOUBLE          NOT NULL,
    text             TEXT            NOT NULL,
    model            VARCHAR(100)    NOT NULL,
    dims             INT             NOT NULL,
    vector           BLOB            NOT NULL,
    scale            FLOAT           NOT NULL,
    created_at       DATETIME(3)     NOT NULL,
    UNIQUE KEY uk_call_chunk (transcription_id, model, chunk_idx),
    INDEX idx_call_chunk_search (company_id, model, call_start_time),
    INDEX idx_call_chunk_cdr (cdr_unique_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
