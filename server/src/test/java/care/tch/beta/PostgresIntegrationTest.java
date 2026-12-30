package care.tch.beta;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/** One disposable PostgreSQL instance for this test JVM; never uses a developer database. */
@SpringBootTest(properties = {
    "server.servlet.session.cookie.secure=false", "tch.auth-attempt-limit=1000"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
abstract class PostgresIntegrationTest {
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.12-bookworm")
        .withCommand("postgres", "-c", "lock_timeout=10000", "-c", "statement_timeout=15000");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry properties) {
        // Start once, without per-class @Container lifecycle stopping a cached Spring context.
        POSTGRES.start();
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
