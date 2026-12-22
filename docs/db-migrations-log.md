# Log de migrations — vip-ia

Scripts a rodar manualmente no MySQL de produção do vip-ia, na ordem.

**Pendente:** a seção de 2026-12-22 (busca semântica), no fim deste arquivo.

Em 2026-12-21 todas as seções abaixo já estavam aplicadas no banco que será o de produção,
e os scripts de alteração foram integrados aos originais e removidos do repo:

| Script removido | Integrado em |
|---|---|
| `alter_cost_precision.sql` | `create_agent.sql`, `create_usage_record.sql` |
| `alter_company_agent_auto_direction.sql` | `create_agent.sql` |
| `create_proactive_agent.sql` | `create_agent.sql`, `create_proactive_run.sql`, `create_platform_prompt.sql` |
| `alter_transcription_speakers.sql` | `create_transcription.sql`, `create_platform_prompt.sql` |
| `alter_agent_run_agent_name.sql` | `create_agent.sql` |
| `alter_proactive_run_company.sql` | `create_proactive_run.sql` |
| `alter_builtin_agents.sql`, `seed_agent_resumo.sql` | `create_agent.sql`, `seed_agents.sql` |

**Banco novo:** rodar todos os `create_*.sql` (qualquer ordem) e por último `seed_agents.sql`, trocando antes os ids de
modelo, que são placeholders. As seções abaixo são histórico; não rodar em banco novo.

## 2026-10-15 — Fase 1 (transcrição)

Pré-requisito: `CREATE DATABASE vip_ia CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;`

1. `src/main/resources/db/migration/create_transcription.sql`
2. `src/main/resources/db/migration/create_transcription_utterance.sql`
3. `src/main/resources/db/migration/create_usage_record.sql`

## 2026-12-14 — Troca Deepgram → ElevenLabs (exceção: SQL editado; vip-ia fora de produção)

Nesta mudança, e só nela, `create_transcription.sql` foi editado (colunas `provider_transcription_id` e `raw_response LONGTEXT`, no lugar de `deepgram_request_id`) e `create_transcription_utterance.sql` foi apagado, porque o vip-ia ainda não está em produção. Em um banco que já tenha as tabelas antigas (por exemplo, o de dev), rodar na ordem:

1. `DROP TABLE transcription_utterance;`
2. `DROP TABLE transcription;` e em seguida rodar `src/main/resources/db/migration/create_transcription.sql`
3. `DELETE FROM usage_record WHERE provider = 'DEEPGRAM';`

A seção de 2026-10-15 fica como histórico: o passo 2 dela (`create_transcription_utterance.sql`) não existe mais e o passo 1 hoje cria a tabela já no formato novo.

## 2026-12-15 — Fase 2 (agentes e resumo via OpenRouter)

Rodar na ordem:

1. `src/main/resources/db/migration/create_agent.sql` (cria `agent`, `llm_model`, `company_agent_auto` e `agent_run`)
2. `src/main/resources/db/migration/seed_agent_resumo.sql` (agente "Resumo da chamada" da plataforma e 2 modelos)

**Antes de rodar o seed:** os ids de modelo `<ID_MUSE_EMBER_1_1>` (prioridade 1) e `<ID_GLM_5_3>` (prioridade 2) são
**placeholders**. Substituir pelos ids exatos do OpenRouter, confirmados pelo responsável. O 3º modelo entra depois, pela API.
O vínculo `company_agent_auto` de cada empresa é inserido à parte (por empresa).

## 2026-12-16 — Precisão do custo (OpenRouter)

O custo por execução do OpenRouter tem mais de 6 casas decimais e `DECIMAL(15,6)` truncava sem erro
(`Data truncated for column 'cost'`). Rodar:

1. `src/main/resources/db/migration/alter_cost_precision.sql` (`agent_run.cost` e `usage_record.cost` → `DECIMAL(18,10)`)

Os `create_*.sql` já foram atualizados para `DECIMAL(18,10)`; em banco novo este passo é inócuo.

## 2026-12-16 — System prompt da plataforma

Rodar:

1. `src/main/resources/db/migration/create_platform_prompt.sql` com `mysql --default-character-set=utf8mb4` (os dois passos têm acentos) (cria `platform_prompt` com o texto inicial; não sobrescreve se já existir)
2. Remover do prompt do agente "Resumo da chamada" a frase de abertura, que agora vem da plataforma:
   ```sql
   UPDATE agent SET prompt = 'Escreva um resumo objetivo da conversa contendo: 1) o motivo do contato; 2) os pontos principais discutidos; 3) os encaminhamentos combinados (próximos passos, responsáveis e prazos, se houver). Seja conciso, não invente informações que não estejam na transcrição e não inclua comentários fora do resumo.', version = version + 1, updated_at = NOW(3)
   WHERE owner_company_id IS NULL AND name = 'Resumo da chamada';
   ```

## 2026-12-16 — Teto de preço por provedor (OpenRouter)

Rodar:

1. `src/main/resources/db/migration/create_llm_price_limit.sql` (cria `llm_price_limit` com entrada US$ 0,15 e saída US$ 0,40 por milhão de tokens; não sobrescreve se já existir)

## 2026-12-16 — Direção do automático dos agentes

Rodar:

1. `src/main/resources/db/migration/alter_company_agent_auto_direction.sql` (`company_agent_auto.call_direction`: `INBOUND`, `OUTBOUND` ou `BOTH`; vínculos existentes ficam `BOTH`)

O `create_agent.sql` já cria a coluna; em banco novo não rodar este passo (a coluna duplicada dá erro).

## 2026-12-17 — Agentes proativos

Rodar (com `--default-character-set=utf8mb4`, por causa do texto do prompt):

1. `src/main/resources/db/migration/create_proactive_agent.sql` (colunas `kind`, `source_agent_id`, `schedule_hours`, `schedule_days` em `agent`; tabela `proactive_run`; linha 2 de `platform_prompt` com o system prompt dos proativos)

## 2026-12-17 — Identificação dos locutores

Rodar (com `--default-character-set=utf8mb4`):

1. `src/main/resources/db/migration/alter_transcription_speakers.sql` (colunas `speaker_names`, `speaker_status`, `speaker_status_at` em `transcription`; linha 3 de `platform_prompt` com o prompt de identificação)

## 2026-12-21 — Exclusão definitiva de agentes

Rodar antes de subir a nova versão:

1. `src/main/resources/db/migration/alter_agent_run_agent_name.sql` (coluna `agent_name` em `agent_run`, preenchida quando o agente é excluído, e índice por `agent_id`)

## 2026-12-21 — Agente proativo público

Rodar com o vip-ia **parado**: parar, migrar, subir a nova versão. A versão anterior trataria o vínculo dos proativos
como automático por chamada e os rodaria em toda ligação; a nova, sem o vínculo, não roda os proativos existentes.

1. `src/main/resources/db/migration/alter_proactive_run_company.sql` (chave única de `proactive_run` passa a incluir `company_id`; liga os proativos existentes na empresa dona em `company_agent_auto`)

## 2026-12-21 — Agentes fixos da plataforma (ids 1 e 2)

Rodar com `--default-character-set=utf8mb4`, depois de `alter_proactive_run_company.sql` e antes de subir a nova versão:

1. `src/main/resources/db/migration/alter_builtin_agents.sql` (cria ou converte os agentes 1 "Resumo da chamada" e 2 "Assunto mais falado do dia" em agentes da plataforma; cria `company_agent_defaults`)

Se os ids 1 ou 2 já forem de agentes de outro tipo, o script para na primeira consulta sem alterar nada.

## 2026-12-22 — Busca semântica nas conversas (fase 1)

Rodar antes de subir a nova versão:

1. `src/main/resources/db/migration/create_call_chunk.sql` (tabelas `embedding_config`, `embedding_job` e `call_chunk`;
   a busca nasce desligada, sem modelo de embedding)

Em banco novo, este script entra junto com os outros `create_*.sql`.
