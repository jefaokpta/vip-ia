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
    -- PER_CALL ou PROACTIVE; os três campos seguintes só valem para o proativo (horário de Brasília)
    kind             VARCHAR(20)   NOT NULL DEFAULT 'PER_CALL',
    source_agent_id  BIGINT UNSIGNED NULL,
    schedule_hours   VARCHAR(100)  NULL,
    schedule_days    VARCHAR(30)   NULL,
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
    -- direção das chamadas em que o automático roda: INBOUND, OUTBOUND ou BOTH (comparada ao userfield)
    call_direction VARCHAR(10) NOT NULL DEFAULT 'BOTH',
    created_at DATETIME(3)     NOT NULL,
    PRIMARY KEY (company_id, agent_id)
);

-- Empresas que já receberam os agentes padrão (acontece uma vez só; se desligarem, continua desligado).
CREATE TABLE company_agent_defaults
(
    company_id VARCHAR(255) PRIMARY KEY,
    created_at DATETIME(3) NOT NULL
);

CREATE TABLE agent_run
(
    id               BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    company_id       VARCHAR(255)    NOT NULL,
    agent_id         BIGINT UNSIGNED NOT NULL,
    -- gravado quando o agente é excluído (os resultados continuam no detalhe da chamada)
    agent_name       VARCHAR(255)    NULL,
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
    INDEX idx_agent_run_transcription (transcription_id),
    -- a exclusão atualiza as execuções pelo agente; sem índice, travaria a tabela inteira
    INDEX idx_agent_run_agent (agent_id)
);
