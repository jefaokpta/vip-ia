# Estimativa de custo do módulo de IA

*Data da estimativa: 23/12/2026. Valores em dólares americanos (US$).*

## Resumo

Cenário: **5.000 chamadas por dia, com duração média de 10 minutos.** Todas passam por todas as etapas da IA.

| | Valor |
|---|---|
| Custo por chamada | **US$ 0,034** |
| Custo por dia | **~US$ 171** |
| Custo em 30 dias | **~US$ 5.120** |
| Custo em 22 dias úteis | **~US$ 3.760** |

**A transcrição do áudio responde por 98% do custo.** As demais etapas somam menos de US$ 5 por dia.

## O que cada chamada passa

1. **Transcrição:** o áudio da ligação vira texto.
2. **Identificação de nomes:** a IA descobre o nome das pessoas na conversa (troca "Pessoa A" por "Alice").
3. **Agente de resumo:** a IA escreve um resumo da ligação.
4. **Embedding:** a conversa é preparada para a busca por assunto no relatório de chamadas.

Além disso, uma vez por empresa, o **agente proativo** roda 6 vezes por dia e resume os assuntos mais falados.

## Custo por etapa

| Etapa | Por chamada | Por dia | 30 dias |
|---|---|---|---|
| Transcrição | US$ 0,0333 | US$ 166,67 | US$ 5.000 |
| Identificação de nomes | US$ 0,0003 | US$ 1,55 | US$ 47 |
| Agente de resumo | US$ 0,0004 | US$ 1,90 | US$ 57 |
| Embedding (busca) | US$ 0,00004 | US$ 0,18 | US$ 5 |
| Agente proativo | — | US$ 0,36 | US$ 11 |
| Buscas feitas pelos usuários | — | menos de US$ 0,01 | menos de US$ 1 |
| **Total** | **US$ 0,034** | **~US$ 171** | **~US$ 5.120** |

## Preços usados

| Serviço | Fornecedor | Preço |
|---|---|---|
| Transcrição | ElevenLabs (Scribe) | US$ 0,20 por hora de áudio |
| Resumo, nomes e proativo | DeepSeek v4.1 Flash, via OpenRouter | ~US$ 0,09 por milhão de tokens enviados e ~US$ 0,25 por milhão de tokens gerados |
| Embedding | Qwen3 Embedding 8B, via OpenRouter | US$ 0,01 por milhão de tokens |

*Token é a unidade de cobrança dos modelos de IA; em português, um token equivale a cerca de 2,4 letras. Uma conversa
de 10 minutos tem cerca de 3.000 tokens.*

## Sensibilidade

- **Preço da transcrição.** Cada US$ 0,01 a mais por hora de áudio soma **~US$ 250 por mês** neste cenário. Este é o
  número que mais importa negociar ou confirmar.
- **Preço dos modelos de IA.** Mesmo que os tokens custem o dobro do estimado, o total sobe menos de **US$ 4 por dia**
  (~US$ 120 por mês).
- **Duração das chamadas.** O custo é praticamente proporcional aos minutos falados: chamadas com média de 5 minutos
  custam cerca da metade.
- **Volume.** Por ser cobrado por uso, o custo cresce em linha com o número de chamadas: cerca de **US$ 1.020 por mês
  para cada 1.000 chamadas diárias** de 10 minutos.

## Limitações da estimativa

- O preço da transcrição é o valor configurado no sistema (US$ 0,20 por hora). Ele deve ser confirmado na tabela atual
  da ElevenLabs e no plano contratado.
- Os custos dos modelos de IA foram calculados a partir de poucas chamadas de teste. O OpenRouter distribui os pedidos
  entre provedores com preços diferentes, e nos testes o custo variou de US$ 0,04 a US$ 0,25 por milhão de tokens.
  Esses valores são uma ordem de grandeza, não uma cotação.
- A estimativa não inclui servidor, banco de dados, armazenamento das gravações nem impostos sobre serviços no
  exterior.
- O consumo real de cada empresa fica registrado no sistema (tabela `usage_record`) e pode ser conferido mês a mês.

## Ponto técnico em aberto

Com 5.000 chamadas por dia, o agente proativo receberia na última execução do dia o resumo de todas as chamadas
(cerca de 1,3 milhão de tokens). Isso provavelmente passa do limite do modelo e precisa de ajuste técnico antes de
atender esse volume. O impacto no custo é pequeno: o valor estimado acima já considera esse volume.

## Proposta de planos (tiers)

*Proposta inicial para discussão. Câmbio considerado: **R$ 5,50 por US$ 1**, mais ~3,5% de IOF sobre serviços pagos no
exterior.*

### Base de custo

O custo é praticamente proporcional aos **minutos de áudio processados**: US$ 0,034 por chamada de 10 minutos dá
**US$ 0,0034 por minuto**, ou seja, **~R$ 0,019 por minuto** (~R$ 0,02 com IOF). Por isso os planos são limitados
por minutos de chamada processados no mês, e não por número de chamadas.

### Planos sugeridos

| | Gratuito | Básico | Intermediário | Avançado |
|---|---|---|---|---|
| **Preço mensal** | **R$ 0** | **R$ 149** | **R$ 699** | **R$ 3.290** |
| Minutos de chamada por mês | 300 | 3.000 | 15.000 | 75.000 |
| Equivale a (chamadas de 10 min) | ~30 | ~300 (~14/dia útil) | ~1.500 (~70/dia útil) | ~7.500 (~340/dia útil) |
| Minuto excedente | bloqueia | R$ 0,06 | R$ 0,05 | R$ 0,045 |
| Agentes automáticos por chamada | 1 (resumo padrão) | 10 | 20 | 30 |
| Agentes proativos | 1 (assuntos do dia) | 10 | 20 | 30 |
| Busca por assunto | sim | sim | sim | sim |
| Identificação de nomes | sim | sim | sim | sim |
| Validade | 30 dias (teste) | mensal | mensal | mensal |

A busca por assunto fica liberada em todos os planos, sempre limitada aos últimos 3 meses (100 dias), o limite atual
da plataforma. O custo da busca é desprezível. Os agentes custam ~R$ 0,002 por execução numa chamada de 10 min;
o impacto de muitos agentes na margem está na tabela abaixo.

### Margem estimada (franquia toda usada)

O cenário típico considera a franquia de minutos toda usada com o resumo e a identificação de nomes em cada chamada
(a base desta estimativa). O pior caso soma todos os agentes do plano ligados em todas as chamadas.

| Plano | Preço | Custo típico | Margem típica | Custo no pior caso | Margem no pior caso |
|---|---|---|---|---|---|
| Gratuito | R$ 0 | ~R$ 6 | custo de aquisição | ~R$ 7 | custo de aquisição |
| Básico | R$ 149 | ~R$ 58 | ~61% | ~R$ 73 | ~51% |
| Intermediário | R$ 699 | ~R$ 290 | ~58% | ~R$ 370 | ~47% |
| Avançado | R$ 3.290 | ~R$ 1.450 | ~56% | ~R$ 2.060 | ~37% |

Na prática a margem tende a ser maior, porque a maioria dos clientes não usa a franquia inteira. O minuto excedente
(R$ 0,045 a R$ 0,06) fica entre 2,2 e 3 vezes o custo, o que protege contra clientes que estouram a franquia.

### Volumes acima do Avançado

O cenário desta estimativa (5.000 chamadas de 10 min por dia, ~1,5 milhão de minutos por mês, custo de ~R$ 29 mil) fica
fora dos planos e deve ser negociado como **contrato sob medida**, com preço por minuto em torno de **R$ 0,035 a
R$ 0,04** (margem de ~45%) e, se possível, negociação de volume direto com a ElevenLabs, que responde por 98% do custo.

### Pontos de atenção

- **Câmbio:** cada R$ 0,50 de alta no dólar aumenta o custo em ~9%. Vale revisar os preços a cada trimestre ou
  indexar o excedente ao dólar.
- **Impostos:** a margem acima é bruta. Ainda saem impostos sobre a venda (Simples/Lucro Presumido) e sobre
  serviços importados (PIS/COFINS-importação, ISS), conforme o regime da empresa.
- **Plano gratuito:** limitar a 1 uso por empresa (CNPJ) para evitar abuso.
- **Implementação:** hoje a plataforma registra o consumo (`usage_record`), mas **não aplica limites**. Os planos
  exigem desenvolvimento: plano por empresa, contagem de minutos no mês, bloqueio ou cobrança de excedente e limites
  de agentes automáticos e proativos.

### Teoria dos agentes liberados
Dá para liberar os agentes, mas cobrar cada execução à parte não compensa: pelos números da própria estimativa, o custo dos agentes é pequeno demais.

O custo dos agentes, usando a própria estimativa:
- Uma execução de agente numa chamada de 10 min custa cerca de US$ 0,0004 (~R$ 0,002). Um minuto de transcrição custa ~R$ 0,02, ou seja, uma execução vale uns 0,1 minuto.
- No seu cenário, com poucos minutos e muitos agentes: plano Básico, 3.000 min (~300 chamadas), com 20 agentes automáticos em cada chamada.
  - Isso dá 6.000 execuções, ~R$ 13 por mês.
  - Com 50 agentes seriam ~R$ 33, contra uma mensalidade de R$ 149.
- Os proativos também são baratos: 6 execuções por dia, ~R$ 2 a R$ 10 por mês cada um, conforme o volume de chamadas.