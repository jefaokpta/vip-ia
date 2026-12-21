-- Nome do agente nas execuções, gravado quando o agente é excluído (os resultados continuam no detalhe da chamada).
ALTER TABLE agent_run
    ADD COLUMN agent_name VARCHAR(255) NULL AFTER agent_id,
    -- a exclusão atualiza as execuções pelo agente; sem índice, travaria a tabela inteira
    ADD INDEX idx_agent_run_agent (agent_id);
