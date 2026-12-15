-- ATENCAO: os ids de modelo abaixo sao PLACEHOLDERS. Confirmar os ids exatos do OpenRouter antes de rodar.
INSERT INTO agent (owner_company_id, name, description, prompt, output_type, visibility, version, active, created_at, updated_at)
VALUES (NULL,
        'Resumo da chamada',
        'Resumo objetivo da conversa: motivo do contato, pontos principais e encaminhamentos.',
        'Você receberá a transcrição de uma chamada telefônica, com as falas separadas por locutor. Escreva, em português do Brasil, um resumo objetivo da conversa contendo: 1) o motivo do contato; 2) os pontos principais discutidos; 3) os encaminhamentos combinados (próximos passos, responsáveis e prazos, se houver). Seja conciso, não invente informações que não estejam na transcrição e não inclua comentários fora do resumo.',
        'TEXT',
        'PRIVATE',
        1,
        TRUE,
        NOW(3),
        NOW(3));

INSERT INTO llm_model (model, priority, active, updated_at)
VALUES ('<ID_MUSE_EMBER_1_1>', 1, TRUE, NOW(3)),
       ('<ID_GLM_5_3>', 2, TRUE, NOW(3));
