package care.tch.sessionprobe;

import care.tch.beta.*;
import care.tch.beta.AccountStore.Caregiver;
import java.time.Duration;
import java.util.UUID;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.session.config.annotation.web.http.EnableSpringHttpSession;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.IndexResolver;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.HttpSessionIdResolver;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit imports reuse real routes/security; no component scan or production bean edits. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EnableSpringHttpSession
@Import({SecurityConfig.class, SessionController.class, AccountStore.class, ChildProfiles.class,
    ChildPhotos.class, CareCircles.class, CareCircleAccess.class, ApiErrors.class})
public class HttpSessionProbeConfiguration {
    @Bean @Primary DataSource applicationDataSource(Environment env) { return source(env, "probe.application"); }
    @Bean DataSource sessionDataSource(Environment env) { return source(env, "probe.session"); }
    private DataSource source(Environment env, String prefix) {
        return new DriverManagerDataSource(env.getRequiredProperty(prefix + ".url"), env.getRequiredProperty(prefix + ".user"), env.getRequiredProperty(prefix + ".password"));
    }
    @Bean @Primary DataSourceTransactionManager transactionManager(@Qualifier("applicationDataSource") DataSource source) {
        return new DataSourceTransactionManager(source);
    }
    @Bean JdbcIndexedSessionRepository sessionRepository(@Qualifier("sessionDataSource") DataSource sessions,
            @Qualifier("applicationDataSource") DataSource application) {
        var repository = new JdbcIndexedSessionRepository(new JdbcTemplate(sessions), new TransactionTemplate(new DataSourceTransactionManager(sessions)));
        repository.setTableName("tch_sessions.SPRING_SESSION");
        repository.setDefaultMaxInactiveInterval(Duration.ofMinutes(30));
        repository.setIndexResolver(actorIndex());
        repository.setConversionService(new SessionAttributeCodec(id -> new JdbcTemplate(application).query(
            "SELECT id, email, display_name FROM public.caregiver_account WHERE id = ?",
            (rs, row) -> new Caregiver(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("display_name"), ""), id)
            .stream().findFirst().orElse(null)));
        return repository;
    }
    private static <S extends Session> IndexResolver<S> actorIndex() {
        return session -> {
            SecurityContext context = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
            if (context != null && context.getAuthentication() != null && context.getAuthentication().getPrincipal() instanceof Caregiver account) {
                return Map.of(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, account.id().toString());
            }
            return Map.of();
        };
    }
    @Bean HttpSessionIdResolver httpSessionIdResolver() {
        var cookie = new DefaultCookieSerializer();
        cookie.setCookieName("JSESSIONID"); cookie.setCookiePath("/");
        cookie.setUseHttpOnlyCookie(true); cookie.setUseSecureCookie(false); cookie.setSameSite("Strict");
        // Secure=false is exclusively for these loopback HTTP tests, never hosted config.
        var resolver = new CookieHttpSessionIdResolver(); resolver.setCookieSerializer(cookie); return resolver;
    }
}
