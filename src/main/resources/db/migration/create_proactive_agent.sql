-- Agente proativo: roda em horas marcadas (horário de Brasília) sobre as respostas de outro agente no dia.
ALTER TABLE agent
    ADD COLUMN kind            VARCHAR(20)     NOT NULL DEFAULT 'PER_CALL' AFTER active,
    ADD COLUMN source_agent_id BIGINT UNSIGNED NULL AFTER kind,
    ADD COLUMN schedule_hours  VARCHAR(100)    NULL AFTER source_agent_id,
    ADD COLUMN schedule_days   VARCHAR(30)     NULL AFTER schedule_hours;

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
    UNIQUE KEY uk_proactive_run (agent_id, run_date, run_hour),
    INDEX idx_proactive_run_due (status, next_attempt_at),
    INDEX idx_proactive_run_company (company_id, agent_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- System prompt dos agentes proativos (linha 2 de platform_prompt; a linha 1 é a dos agentes por chamada).
INSERT INTO platform_prompt (id, content, updated_at)
VALUES (2, 'Você receberá respostas de um agente sobre várias chamadas telefônicas do dia, uma por bloco. Responda sempre em português do Brasil.', NOW(3))
ON DUPLICATE KEY UPDATE id = id;
