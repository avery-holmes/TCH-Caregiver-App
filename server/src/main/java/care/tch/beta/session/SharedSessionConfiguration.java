package care.tch.beta.session;

import care.tch.beta.AccountStore.Caregiver;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.IndexResolver;
import org.springframework.session.Session;
import org.springframework.session.config.annotation.web.http.EnableSpringHttpSession;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.session.web.http.*;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("shared-session")
@ConditionalOnProperty(name = "tch.sessions.enabled", havingValue = "true")
@EnableSpringHttpSession
@EnableScheduling
public class SharedSessionConfiguration {
    @Bean @Primary @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource applicationDataSource(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }
    @Bean(destroyMethod = "close") HikariDataSource sessionDataSource(Environment env) {
        var config = new HikariConfig();
        config.setJdbcUrl(env.getRequiredProperty("tch.sessions.datasource.url"));
        config.setUsername(env.getRequiredProperty("tch.sessions.datasource.username"));
        config.setPassword(env.getRequiredProperty("tch.sessions.datasource.password"));
        config.setPoolName("tch-shared-sessions"); config.setMaximumPoolSize(3); config.setMinimumIdle(0);
        config.setConnectionTimeout(1500); config.setValidationTimeout(1000); config.setInitializationFailTimeout(-1);
        return new HikariDataSource(config);
    }
    @Bean @Primary DataSourceTransactionManager transactionManager(@Qualifier("applicationDataSource") DataSource source) {
        return new DataSourceTransactionManager(source);
    }
    @Bean JdbcIndexedSessionRepository sessionRepository(@Qualifier("sessionDataSource") DataSource sessions,
            @Qualifier("applicationDataSource") DataSource application, Environment env) {
        var applicationJdbc = new JdbcTemplate(application); applicationJdbc.setQueryTimeout(5);
        var sessionJdbc = new JdbcTemplate(sessions); sessionJdbc.setQueryTimeout(5);
        SessionDatabaseChecks.restricted(applicationJdbc, "tch_sessions"); SessionDatabaseChecks.restricted(sessionJdbc, "public"); SessionDatabaseChecks.schema(sessionJdbc);
        // Resolve the account projection before exposing the session filter. No hash is selected.
        applicationJdbc.queryForList("SELECT id, email, display_name FROM public.caregiver_account WHERE false");
        var repository = new JdbcIndexedSessionRepository(sessionJdbc, new TransactionTemplate(new DataSourceTransactionManager(sessions)));
        repository.setTableName("tch_sessions.SPRING_SESSION");
        repository.setDefaultMaxInactiveInterval(DurationStyle.detectAndParse(env.getProperty("server.servlet.session.timeout", "30m")));
        repository.setIndexResolver(actorIndex());
        repository.setConversionService(new SessionAttributeCodec(id -> applicationJdbc.query(
            "SELECT id, email, display_name FROM public.caregiver_account WHERE id = ?",
            (rs, row) -> new Caregiver(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("display_name"), ""), id).stream().findFirst().orElse(null)));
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
    @Bean HttpSessionIdResolver httpSessionIdResolver(Environment env) {
        var cookie = new DefaultCookieSerializer();
        cookie.setCookieName("JSESSIONID"); cookie.setCookiePath("/"); cookie.setUseHttpOnlyCookie(true);
        cookie.setUseSecureCookie(env.getProperty("server.servlet.session.cookie.secure", Boolean.class, true)); cookie.setSameSite("Strict");
        var resolver = new CookieHttpSessionIdResolver(); resolver.setCookieSerializer(cookie); return resolver;
    }
    @Bean FilterRegistrationBean<SessionRepositoryFilter<?>> sharedSessionFilterRegistration(SessionRepositoryFilter<?> filter) {
        var registration = new FilterRegistrationBean<SessionRepositoryFilter<?>>(filter);
        registration.setOrder(SessionRepositoryFilter.DEFAULT_ORDER); registration.setName("springSessionRepositoryFilter");
        return registration;
    }
    @Bean SessionMaintenance sessionMaintenance(JdbcIndexedSessionRepository repository) { return new SessionMaintenance(repository); }
    static final class SessionMaintenance {
        private final JdbcIndexedSessionRepository repository;
        SessionMaintenance(JdbcIndexedSessionRepository repository) { this.repository = repository; }
        @Scheduled(fixedDelayString = "${tch.sessions.cleanup-interval-ms:60000}", initialDelayString = "${tch.sessions.cleanup-interval-ms:60000}")
        public void cleanExpired() { repository.cleanUpExpiredSessions(); }
    }
}
