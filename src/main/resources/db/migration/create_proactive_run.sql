-- Execuções dos agentes proativos: uma por empresa que liga o agente, em cada horário marcado.
CREATE TABLE proactive_run
(
    id              BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    company_id      VARCHAR(255)    NOT NULL,
    agent_id        BIGINT UNSIGNED NOT NULL,
    agent_version   INT             NOT NULL,
    run_date        DATE            NOT NULL,
    run_hour        INT             NOT NULL,
    status          VARCHAR(20)     NOT NULL,
    attempts        INT             NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(3)     NOT NULL,
    last_error      VARCHAR(1000)   NULL,
    result_text     MEDIUMTEXT      NULL,
    source_count    INT             NULL,
    source_total    INT             NULL,
    model_used      VARCHAR(100)    NULL,
    prompt_snapshot MEDIUMTEXT      NULL,
    input_tokens    INT             NULL,
    output_tokens   INT             NULL,
    cost            DECIMAL(18, 10) NULL,
    created_at      DATETIME(3)     NOT NULL,
    updated_at      DATETIME(3)     NOT NULL,
    UNIQUE KEY uk_proactive_run (company_id, agent_id, run_date, run_hour),
    INDEX idx_proactive_run_due (status, next_attempt_at),
    INDEX idx_proactive_run_company (company_id, agent_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
