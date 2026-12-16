-- OpenRouter devolve custos abaixo de 1e-6 por execução; DECIMAL(15,6) truncava em silêncio.
ALTER TABLE agent_run    MODIFY cost DECIMAL(18, 10) NULL;
ALTER TABLE usage_record MODIFY cost DECIMAL(18, 10) NULL;
