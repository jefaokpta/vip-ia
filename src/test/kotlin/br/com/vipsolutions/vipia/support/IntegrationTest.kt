package br.com.vipsolutions.vipia.support

import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc

/**
 * Base dos testes que usam o contexto Spring + H2. Um único contexto é compartilhado (cache do Spring), então
 * cada teste começa limpando as tabelas.
 *
 * As propriedades abaixo são fixadas aqui porque o ./tests.sh carrega o .env e variáveis como AUTH_JWT_SECRET
 * (mesmo vazias) têm precedência sobre o application.yml de teste.
 */
@SpringBootTest(
    properties = [
        "auth.jwt.secret=" + TestTokens.SECRET,
        "aws.s3.region=us-east-1",
        "aws.s3.recordings.bucket=recordings-bucket-test",
        "elevenlabs.api-key=test-elevenlabs-key",
        "spring.ai.openai.api-key=test-openrouter-key",
    ]
)
@AutoConfigureMockMvc
abstract class IntegrationTest {

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var mockMvc: MockMvc

    @BeforeEach
    fun cleanDatabase() {
        jdbcTemplate.execute("DELETE FROM call_chunk")
        jdbcTemplate.execute("DELETE FROM embedding_job")
        jdbcTemplate.execute("DELETE FROM embedding_config")
        jdbcTemplate.execute("DELETE FROM proactive_run")
        jdbcTemplate.execute("DELETE FROM agent_run")
        jdbcTemplate.execute("DELETE FROM company_agent_auto")
        jdbcTemplate.execute("DELETE FROM company_agent_defaults")
        jdbcTemplate.execute("DELETE FROM llm_model")
        jdbcTemplate.execute("DELETE FROM platform_prompt")
        jdbcTemplate.execute("DELETE FROM llm_price_limit")
        jdbcTemplate.execute("DELETE FROM agent")
        jdbcTemplate.execute("DELETE FROM usage_record")
        jdbcTemplate.execute("DELETE FROM transcription")
    }
}
