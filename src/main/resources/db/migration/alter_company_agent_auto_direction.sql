-- Direção das chamadas em que o automático do agente roda (comparada ao userfield da chamada).
-- Vínculos existentes ficam BOTH, que é o comportamento anterior (todas as chamadas).
ALTER TABLE company_agent_auto
    ADD COLUMN call_direction VARCHAR(10) NOT NULL DEFAULT 'BOTH' AFTER agent_id;
