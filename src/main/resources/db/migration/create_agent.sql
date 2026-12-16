CREATE TABLE agent
(
    id               BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    owner_company_id VARCHAR(255)  NULL,
    name             VARCHAR(255)  NOT NULL,
    description      VARCHAR(1000) NULL,
    prompt           TEXT          NOT NULL,
    output_type      VARCHAR(20)   NOT NULL,
    output_labels    JSON          NULL,
    output_schema    JSON          NULL,
    visibility       VARCHAR(20)   NOT NULL,
    version          INT           NOT NULL DEFAULT 1,
    active           BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at       DATETIME(3)   NOT NULL,
    updated_at       DATETIME(3)   NOT NULL,
    INDEX idx_agent_owner (owner_company_id)
);

CREATE TABLE llm_model
(
    id         BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    model      VARCHAR(100) NOT NULL,
    priority   INT          NOT NULL,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at DATETIME(3)  NOT NULL,
    UNIQUE KEY uk_llm_model_priority (priority),
    UNIQUE KEY uk_llm_model_model (model)
);

CREATE TABLE company_agent_auto
(
    company_id VARCHAR(255)    NOT NULL,
    agent_id   BIGINT UNSIGNED NOT NULL,
    call_direction VARCHAR(10) NOT NULL DEFAULT 'BOTH',
    created_at DATETIME(3)     NOT NULL,
    PRIMARY KEY (company_id, agent_id)
);

CREATE TABLE agent_run
(
    id               BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    company_id       VARCHAR(255)    NOT NULL,
    agent_id         BIGINT UNSIGNED NOT NULL,
    agent_version    INT             NOT NULL,
    transcription_id BIGINT UNSIGNED NOT NULL,
    `trigger`        VARCHAR(20)     NOT NULL,
    status           VARCHAR(20)     NOT NULL,
    attempts         INT             NOT NULL DEFAULT 0,
    next_attempt_at  DATETIME(3)     NOT NULL,
    last_error       VARCHAR(1000)   NULL,
    result_text      MEDIUMTEXT      NULL,
    result_json      JSON            NULL,
    result_labels    JSON            NULL,
    model_used       VARCHAR(100)    NULL,
    prompt_snapshot  TEXT            NULL,
    input_tokens     INT             NULL,
    output_tokens    INT             NULL,
    cost             DECIMAL(18, 10)  NULL,
    created_at       DATETIME(3)     NOT NULL,
    updated_at       DATETIME(3)     NOT NULL,
    UNIQUE KEY uk_agent_run_transcription_agent_version (transcription_id, agent_id, agent_version),
    INDEX idx_agent_run_due (status, next_attempt_at),
    INDEX idx_agent_run_transcription (transcription_id)
);
