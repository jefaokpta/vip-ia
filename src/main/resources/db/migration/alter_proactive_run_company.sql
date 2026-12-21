-- Proativo público: cada empresa que liga o agente tem a própria execução no mesmo horário.
ALTER TABLE proactive_run
    DROP INDEX uk_proactive_run,
    ADD UNIQUE KEY uk_proactive_run (company_id, agent_id, run_date, run_hour);

-- Proativo passa a usar o vínculo do automático: os que já existem continuam ligados na empresa dona.
INSERT INTO company_agent_auto (company_id, agent_id, call_direction, created_at)
SELECT owner_company_id, id, 'BOTH', NOW(3)
FROM agent
WHERE kind = 'PROACTIVE' AND owner_company_id IS NOT NULL
ON DUPLICATE KEY UPDATE call_direction = 'BOTH';
