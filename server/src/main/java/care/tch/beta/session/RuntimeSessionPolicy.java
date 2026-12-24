package care.tch.beta.session;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Runs before datasource/server bean creation; this increment permits loopback only. */
@Configuration(proxyBeanMethods = false)
public class RuntimeSessionPolicy {
    @Bean static BeanFactoryPostProcessor runtimeSessionGate(Environment environment) {
        return factory -> validate(environment);
    }

    public static void validate(Environment env) {
        var profiles = Set.copyOf(Arrays.asList(env.getActiveProfiles().length == 0 ? env.getDefaultProfiles() : env.getActiveProfiles()));
        require((profiles.contains("local") || profiles.contains("test"))
            && Set.of("local", "test", "shared-session", "https-local").containsAll(profiles), "Only explicit local/test profiles are supported; hosted and mixed hosted profiles remain blocked");
        boolean enabled = env.getProperty("tch.sessions.enabled", Boolean.class, false);
        require(!env.getProperty("tch.readiness.enabled", Boolean.class, false) || enabled, "Readiness requires explicitly enabled shared-session runtime");
        require(enabled == profiles.contains("shared-session"), "Shared sessions require both the shared-session profile and enabled flag; no implicit memory fallback");
        require("none".equals(env.getProperty("server.forward-headers-strategy", "none")), "Forwarded headers are not trusted by this local increment");
        if (enabled || profiles.contains("https-local")) {
            require(Set.of("127.0.0.1", "::1").contains(env.getProperty("server.address", "")), "Shared-session and TLS preparation must bind a literal loopback address");
        }
        if (profiles.contains("https-local")) {
            require(env.getProperty("server.ssl.enabled", Boolean.class, false), "The HTTPS preparation profile requires TLS");
        }
        if (env.getProperty("server.ssl.enabled", Boolean.class, false)) {
            require(env.getProperty("server.servlet.session.cookie.secure", Boolean.class, false), "TLS requires Secure session cookies");
            var protocols = Arrays.stream(env.getProperty("server.ssl.enabled-protocols", "").split(",")).map(String::trim).toList();
            require(!protocols.isEmpty() && Set.of("TLSv1.2", "TLSv1.3").containsAll(protocols), "Only reviewed TLS protocol settings are supported");
        }
        if (!enabled) return;
        require(env.getProperty("tch.sessions.schema-reviewed", Boolean.class, false), "Shared sessions require reviewed schema/role preparation");
        require(!env.getProperty("spring.flyway.enabled", Boolean.class, true)
            && "never".equals(env.getProperty("spring.sql.init.mode", ""))
            && "never".equals(env.getProperty("spring.session.jdbc.initialize-schema", "")), "Runtime schema initialization and Flyway must be disabled for restricted shared-session connections");
        require(env.getProperty("server.servlet.session.cookie.http-only", Boolean.class, true)
            && "strict".equalsIgnoreCase(env.getProperty("server.servlet.session.cookie.same-site", "strict")), "Preserve HttpOnly and Strict SameSite session cookies");
        require(env.getProperty("tch.sessions.cleanup-interval-ms", Long.class, 60000L) >= 60000L, "Session cleanup must not run more than once per minute");
        var timeout = DurationStyle.detectAndParse(env.getProperty("server.servlet.session.timeout", "30m"));
        require(!timeout.isZero() && !timeout.isNegative(), "Session idle timeout must be positive");
        String application = localDatabase(env.getRequiredProperty("spring.datasource.url"));
        String session = localDatabase(env.getRequiredProperty("tch.sessions.datasource.url"));
        require(application.equals(session), "Application and session connections must target the same reviewed synthetic database");
        require(!env.getRequiredProperty("spring.datasource.username").equals(env.getRequiredProperty("tch.sessions.datasource.username")), "Application and session connections require separate login identities");
    }

    private static String localDatabase(String value) {
        try {
            require(value.startsWith("jdbc:postgresql://"), "Invalid local PostgreSQL configuration");
            URI uri = URI.create(value.substring(5));
            require(uri.getHost() != null && Set.of("localhost", "127.0.0.1", "[::1]", "::1").contains(uri.getHost())
                && uri.getUserInfo() == null && uri.getFragment() == null, "Invalid local PostgreSQL configuration");
            require(uri.getPath() != null && uri.getPath().matches("/[A-Za-z0-9_]+"), "Invalid local PostgreSQL configuration");
            if (uri.getRawQuery() != null) for (String part : uri.getRawQuery().split("&")) {
                String key = URLDecoder.decode(part.split("=", 2)[0], StandardCharsets.UTF_8);
                require(Set.of("currentSchema", "sslmode", "sslrootcert", "connectTimeout", "socketTimeout", "ApplicationName").contains(key), "Invalid local PostgreSQL configuration");
            }
            String host = uri.getHost().equals("localhost") ? "127.0.0.1" : uri.getHost();
            return host + ":" + (uri.getPort() == -1 ? 5432 : uri.getPort()) + uri.getPath();
        } catch (Exception failure) {
            // Never include a URL or underlying binding/parser error in diagnostics.
            throw new IllegalStateException("Shared-session databases require reviewed loopback PostgreSQL URLs without inline credentials/options");
        }
    }
    private static void require(boolean value, String reason) { if (!value) throw new IllegalStateException(reason); }
}
