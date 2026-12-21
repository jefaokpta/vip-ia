-- Os textos têm acentos: sem isto, um cliente em outro charset os grava corrompidos.
SET NAMES utf8mb4;

-- Agentes fixos da plataforma: id 1 (Resumo da chamada) e id 2 (Assunto mais falado do dia, proativo).
-- Toda empresa com IA começa com os dois ativados no automático (DefaultAgentsService).
INSERT INTO agent (id, owner_company_id, name, description, prompt, output_type, visibility, version, active, kind,
                   source_agent_id, schedule_hours, schedule_days, created_at, updated_at)
VALUES (1, NULL, 'Resumo da chamada',
        'Resumo objetivo da conversa: motivo do contato, pontos principais e encaminhamentos.',
        'Faça um resumo objetivo da conversa contendo: 1) o motivo do contato; 2) os pontos principais discutidos; 3) os encaminhamentos combinados (próximos passos, responsáveis e prazos, se houver). Seja conciso, não invente informações que não estejam na transcrição e não inclua comentários fora do resumo.',
        'TEXT', 'PUBLIC', 1, TRUE, 'PER_CALL', NULL, NULL, NULL, NOW(3), NOW(3)),
       (2, NULL, 'Assunto mais falado do dia',
        'Analisa e extrai os assuntos mais falados do dia.',
        'Analise as respostas e traga de forma resumida os assuntos mais falados.',
        'TEXT', 'PUBLIC', 1, TRUE, 'PROACTIVE', 1, '10,11,12,13,14,15,16,17,18', '1,2,3,4,5', NOW(3), NOW(3));

-- ATENCAO: os ids de modelo abaixo sao PLACEHOLDERS. Confirmar os ids exatos do OpenRouter antes de rodar.
INSERT INTO llm_model (model, priority, active, updated_at)
VALUES ('<ID_MUSE_EMBER_1_1>', 1, TRUE, NOW(3)),
       ('<ID_GLM_5_3>', 2, TRUE, NOW(3));
