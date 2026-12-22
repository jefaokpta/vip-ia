-- Espelho manual de src/main/resources/db/migration/*.sql para o H2 (modo MySQL).
-- Toda migration nova precisa ser refletida aqui.
CREATE TABLE IF NOT EXISTS transcription
(
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id          VARCHAR(255)  NOT NULL,
    cdr_unique_id       VARCHAR(255)  NOT NULL,
    record_name         VARCHAR(255)  NOT NULL,
    status              VARCHAR(20)   NOT NULL,
    attempts            INT           NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMP(3)  NOT NULL,
    last_error          VARCHAR(1000),
    call_start_time     TIMESTAMP(3)  NOT NULL,
    src                 VARCHAR(255)  NOT NULL,
    destination         VARCHAR(255)  NOT NULL,
    peer                VARCHAR(255)  NOT NULL,
    disposition         VARCHAR(50)   NOT NULL,
    userfield           VARCHAR(255)  NOT NULL,
    call_duration       INT           NOT NULL,
    audio_seconds       DOUBLE,
    language            VARCHAR(20),
    model               VARCHAR(50),
    provider_transcription_id VARCHAR(255),
    transcript          TEXT,
    raw_response        CLOB,
    speaker_names       TEXT,
    speaker_status      VARCHAR(20),
    speaker_status_at   TIMESTAMP(3),
    created_at          TIMESTAMP(3)  NOT NULL,
    updated_at          TIMESTAMP(3)  NOT NULL,
    CONSTRAINT uk_transcription_cdr_record UNIQUE (company_id, cdr_unique_id, record_name)
);

CREATE TABLE IF NOT EXISTS usage_record
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id    VARCHAR(255)   NOT NULL,
    usage_type    VARCHAR(20)    NOT NULL,
    reference_id  BIGINT         NOT NULL,
    provider      VARCHAR(20)    NOT NULL,
    model         VARCHAR(100),
    audio_seconds DOUBLE,
    input_tokens  INT,
    output_tokens INT,
    cost          DECIMAL(18, 10),
    created_at    TIMESTAMP(3)   NOT NULL
);

-- Os ids 1 e 2 são dos agentes fixos da plataforma; os criados nos testes começam depois.
CREATE TABLE IF NOT EXISTS agent
(
    id               BIGINT AUTO_INCREMENT(1000) PRIMARY KEY,
    owner_company_id VARCHAR(255),
    name             VARCHAR(255)  NOT NULL,
    description      VARCHAR(1000),
    prompt           TEXT          NOT NULL,
    output_type      VARCHAR(20)   NOT NULL,
    output_labels    TEXT,
    output_schema    TEXT,
    visibility       VARCHAR(20)   NOT NULL,
    version          INT           NOT NULL DEFAULT 1,
    active           BOOLEAN       NOT NULL DEFAULT TRUE,
    kind             VARCHAR(20)   NOT NULL DEFAULT 'PER_CALL',
    source_agent_id  BIGINT,
    schedule_hours   VARCHAR(100),
    schedule_days    VARCHAR(30),
    created_at       TIMESTAMP(3)  NOT NULL,
    updated_at       TIMESTAMP(3)  NOT NULL
);

CREATE TABLE IF NOT EXISTS llm_model
(
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    model      VARCHAR(100) NOT NULL,
    priority   INT          NOT NULL,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP(3) NOT NULL,
    CONSTRAINT uk_llm_model_priority UNIQUE (priority),
    CONSTRAINT uk_llm_model_model UNIQUE (model)
);

CREATE TABLE IF NOT EXISTS company_agent_auto
(
    company_id VARCHAR(255) NOT NULL,
    agent_id   BIGINT       NOT NULL,
    call_direction VARCHAR(10) NOT NULL DEFAULT 'BOTH',
    created_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (company_id, agent_id)
);

CREATE TABLE IF NOT EXISTS company_agent_defaults
(
    company_id VARCHAR(255) PRIMARY KEY,
    created_at TIMESTAMP(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS agent_run
(
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id       VARCHAR(255)   NOT NULL,
    agent_id         BIGINT         NOT NULL,
    agent_name       VARCHAR(255),
    agent_version    INT            NOT NULL,
    transcription_id BIGINT         NOT NULL,
    `trigger`        VARCHAR(20)    NOT NULL,
    status           VARCHAR(20)    NOT NULL,
    attempts         INT            NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMP(3)   NOT NULL,
    last_error       VARCHAR(1000),
    result_text      TEXT,
    result_json      TEXT,
    result_labels    TEXT,
    model_used       VARCHAR(100),
    prompt_snapshot  TEXT,
    input_tokens     INT,
    output_tokens    INT,
    cost             DECIMAL(18, 10),
    created_at       TIMESTAMP(3)   NOT NULL,
    updated_at       TIMESTAMP(3)   NOT NULL,
    CONSTRAINT uk_agent_run_transcription_agent_version UNIQUE (transcription_id, agent_id, agent_version)
);
CREATE INDEX IF NOT EXISTS idx_agent_run_due ON agent_run (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_agent_run_transcription ON agent_run (transcription_id);
CREATE INDEX IF NOT EXISTS idx_agent_run_agent ON agent_run (agent_id);

CREATE TABLE IF NOT EXISTS platform_prompt
(
    id         INT          NOT NULL PRIMARY KEY,
    content    TEXT         NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS llm_price_limit
(
    id                   INT            NOT NULL PRIMARY KEY,
    max_prompt_price     DECIMAL(10, 4),
    max_completion_price DECIMAL(10, 4),
    updated_at           TIMESTAMP(3)   NOT NULL
);

CREATE TABLE IF NOT EXISTS embedding_config
(
    id          INT           NOT NULL PRIMARY KEY,
    model       VARCHAR(100),
    dims        INT           NOT NULL,
    band_high   DECIMAL(4, 3) NOT NULL,
    band_medium DECIMAL(4, 3) NOT NULL,
    band_low    DECIMAL(4, 3) NOT NULL,
    updated_at  TIMESTAMP(3)  NOT NULL
);

CREATE TABLE IF NOT EXISTS embedding_job
(
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id       VARCHAR(255)  NOT NULL,
    transcription_id BIGINT        NOT NULL,
    model            VARCHAR(100)  NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    attempts         INT           NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMP(3)  NOT NULL,
    last_error       VARCHAR(1000),
    created_at       TIMESTAMP(3)  NOT NULL,
    updated_at       TIMESTAMP(3)  NOT NULL,
    CONSTRAINT uk_embedding_job UNIQUE (transcription_id, model)
);

CREATE TABLE IF NOT EXISTS call_chunk
(
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id       VARCHAR(255)  NOT NULL,
    cdr_unique_id    VARCHAR(255)  NOT NULL,
    transcription_id BIGINT        NOT NULL,
    call_start_time  TIMESTAMP(3)  NOT NULL,
    chunk_idx        INT           NOT NULL,
    start_second     DOUBLE        NOT NULL,
    text             TEXT          NOT NULL,
    model            VARCHAR(100)  NOT NULL,
    dims             INT           NOT NULL,
    vector           VARBINARY(1536) NOT NULL,
    scale            FLOAT         NOT NULL,
    created_at       TIMESTAMP(3)  NOT NULL,
    CONSTRAINT uk_call_chunk UNIQUE (transcription_id, model, chunk_idx)
);
CREATE INDEX IF NOT EXISTS idx_call_chunk_search ON call_chunk (company_id, model, call_start_time);

CREATE TABLE IF NOT EXISTS proactive_run
(
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id      VARCHAR(255)   NOT NULL,
    agent_id        BIGINT         NOT NULL,
    agent_version   INT            NOT NULL,
    run_date        DATE           NOT NULL,
    run_hour        INT            NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    attempts        INT            NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(3)   NOT NULL,
    last_error      VARCHAR(1000),
    result_text     TEXT,
    source_count    INT,
    source_total    INT,
    model_used      VARCHAR(100),
    prompt_snapshot TEXT,
    input_tokens    INT,
    output_tokens   INT,
    cost            DECIMAL(18, 10),
    created_at      TIMESTAMP(3)   NOT NULL,
    updated_at      TIMESTAMP(3)   NOT NULL,
    CONSTRAINT uk_proactive_run UNIQUE (company_id, agent_id, run_date, run_hour)
);
