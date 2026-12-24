package care.tch.beta;

import care.tch.beta.session.RuntimeSessionPolicy;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RuntimeSessionPolicyTest {
    MockEnvironment memory() {
        var env = new MockEnvironment().withProperty("server.address", "127.0.0.1"); env.setActiveProfiles("local"); return env;
    }
    MockEnvironment shared() {
        var env = memory().withProperty("tch.sessions.enabled", "true").withProperty("tch.sessions.schema-reviewed", "true")
            .withProperty("spring.flyway.enabled", "false").withProperty("spring.sql.init.mode", "never")
            .withProperty("spring.session.jdbc.initialize-schema", "never")
            .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/probe?currentSchema=public")
            .withProperty("tch.sessions.datasource.url", "jdbc:postgresql://127.0.0.1:5432/probe?currentSchema=tch_sessions")
            .withProperty("spring.datasource.username", "application_probe").withProperty("tch.sessions.datasource.username", "session_probe");
        env.setActiveProfiles("local", "shared-session"); return env;
    }
    @Test void memoryDefaultsAndExplicitLocalSharedSessionsPassWithoutEnablingHostedProfiles() {
        RuntimeSessionPolicy.validate(memory()); RuntimeSessionPolicy.validate(shared());
        var tls = shared().withProperty("server.ssl.enabled", "true").withProperty("server.servlet.session.cookie.secure", "true").withProperty("server.ssl.enabled-protocols", "TLSv1.3,TLSv1.2");
        tls.setActiveProfiles("local", "shared-session", "https-local"); RuntimeSessionPolicy.validate(tls);
    }
    @Test void readinessCannotBeEnabledForMemoryMode() {
        assertThrows(IllegalStateException.class, () -> RuntimeSessionPolicy.validate(memory().withProperty("tch.readiness.enabled", "true")));
    }
    static Stream<Arguments> unsafe() {
        return Stream.of(
            scenario("flag without profile", e -> e.setActiveProfiles("local")),
            scenario("profile without enable flag", e -> e.setProperty("tch.sessions.enabled", "false")),
            scenario("mixed hosted profile", e -> e.setActiveProfiles("local", "shared-session", "aws")),
            scenario("unreviewed schema", e -> e.setProperty("tch.sessions.schema-reviewed", "false")),
            scenario("runtime migrations", e -> e.setProperty("spring.flyway.enabled", "true")),
            scenario("schema auto-initialization", e -> e.setProperty("spring.session.jdbc.initialize-schema", "always")),
            scenario("forwarded-header trust", e -> e.setProperty("server.forward-headers-strategy", "framework")),
            scenario("non-loopback listener", e -> e.setProperty("server.address", "0.0.0.0")),
            scenario("remote database", e -> e.setProperty("tch.sessions.datasource.url", "jdbc:postgresql://db.example.test/probe")),
            scenario("different session database", e -> e.setProperty("tch.sessions.datasource.url", "jdbc:postgresql://localhost:5432/other_probe")),
            scenario("same login identity", e -> e.setProperty("tch.sessions.datasource.username", "application_probe")),
            scenario("inline URL credentials", e -> e.setProperty("spring.datasource.url", "jdbc:postgresql://localhost/probe?password=fictional-password")),
            scenario("non-HttpOnly cookie", e -> e.setProperty("server.servlet.session.cookie.http-only", "false")),
            scenario("insecure TLS cookie", e -> { e.setProperty("server.ssl.enabled", "true"); e.setProperty("server.servlet.session.cookie.secure", "false"); }),
            scenario("unreviewed TLS protocol", e -> { e.setProperty("server.ssl.enabled", "true"); e.setProperty("server.servlet.session.cookie.secure", "true"); e.setProperty("server.ssl.enabled-protocols", "TLSv1"); }),
            scenario("aggressive cleanup", e -> e.setProperty("tch.sessions.cleanup-interval-ms", "10"))
        );
    }
    static Arguments scenario(String label, Consumer<MockEnvironment> change) { return Arguments.of(label, change); }
    @ParameterizedTest(name = "reject {0}") @MethodSource("unsafe")
    void rejectsUnsafeSettingsWithoutExposingUrlsOrValues(String label, Consumer<MockEnvironment> change) {
        var env = shared(); change.accept(env);
        var error = assertThrows(IllegalStateException.class, () -> RuntimeSessionPolicy.validate(env));
        assertThat(error.getMessage()).doesNotContain("fictional-password", "db.example.test"); assertThat(error.getCause()).isNull();
    }
}
