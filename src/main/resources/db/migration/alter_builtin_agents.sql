-- Agentes fixos da plataforma: id 1 (Resumo da chamada) e id 2 (Assunto mais falado do dia, proativo).
-- Toda empresa com IA começa com os dois ativados no automático (DefaultAgentsService).

-- Confira se os ids 1 e 2, se existirem, são mesmo o resumo e o assunto mais falado.
SELECT id, name, owner_company_id, kind, output_type FROM agent WHERE id IN (1, 2);

-- Trava: se o id 1 ou 2 já for de um agente de outro tipo ou de saída que não é texto, para aqui com "Subquery returns more than 1 row".
SELECT IF((SELECT COUNT(*) FROM agent WHERE (id = 1 AND kind <> 'PER_CALL') OR (id = 2 AND kind <> 'PROACTIVE')
              OR (id IN (1, 2) AND output_type <> 'TEXT')) = 0,
          'ids 1 e 2 ok',
          (SELECT k FROM (SELECT 1 AS k UNION ALL SELECT kind FROM agent WHERE id IN (1, 2)) x)) AS verificacao;

-- Cria os que faltarem; os que já existem mantêm nome, prompt e horários e passam a ser da plataforma.
INSERT INTO agent (id, owner_company_id, name, description, prompt, output_type, visibility, version, active, kind,
                   source_agent_id, schedule_hours, schedule_days, created_at, updated_at)
VALUES (1, NULL, 'Resumo da chamada',
        'Resumo objetivo da conversa: motivo do contato, pontos principais e encaminhamentos.',
        'Faça um resumo objetivo da conversa contendo: 1) o motivo do contato; 2) os pontos principais discutidos; 3) os encaminhamentos combinados (próximos passos, responsáveis e prazos, se houver). Seja conciso, não invente informações que não estejam na transcrição e não inclua comentários fora do resumo.',
        'TEXT', 'PUBLIC', 1, TRUE, 'PER_CALL', NULL, NULL, NULL, NOW(3), NOW(3)),
       (2, NULL, 'Assunto mais falado do dia',
        'Analisa e extrai os assuntos mais falados do dia.',
        'Analise as respostas e traga de forma resumida os assuntos mais falados.',
        'TEXT', 'PUBLIC', 1, TRUE, 'PROACTIVE', 1, '10,11,12,13,14,15,16,17,18', '1,2,3,4,5', NOW(3), NOW(3))
ON DUPLICATE KEY UPDATE owner_company_id = NULL,
                        visibility       = 'PUBLIC',
                        active           = TRUE,
                        source_agent_id  = IF(id = 2, 1, NULL);

-- Empresas que já receberam os agentes padrão (acontece uma vez só; se desligarem, continua desligado).
CREATE TABLE company_agent_defaults
(
    company_id VARCHAR(255) PRIMARY KEY,
    created_at DATETIME(3) NOT NULL
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
