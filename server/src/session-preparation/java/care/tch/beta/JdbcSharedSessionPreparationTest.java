package care.tch.beta;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in repository proof only: no Boot context, servlet filter, production principal or hosted profile. */
class JdbcSharedSessionPreparationTest {
    static final String SECURITY_CONTEXT = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
    DatabaseRoleFixture fixture;
    DataSource sessionSource;

    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture();
        fixture.bootstrap();
        // Uses the dependency's PostgreSQL schema only in this disposable database.
        // No copy, application migration, version assignment or feeding table.
        var owner = DatabaseRoleFixture.owner(fixture.login("tch_migrator", "tch_sessions"));
        new ResourceDatabasePopulator(new ClassPathResource("org/springframework/session/jdbc/schema-postgresql.sql")).execute(owner);
        new JdbcTemplate(owner).execute("GRANT SELECT, INSERT, UPDATE, DELETE ON tch_sessions.spring_session, tch_sessions.spring_session_attributes TO tch_session_runtime");
        sessionSource = fixture.login("tch_session_runtime", "tch_sessions");
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    private JdbcIndexedSessionRepository nodeImplementation() {
        var repository = new JdbcIndexedSessionRepository(new JdbcTemplate(sessionSource), new TransactionTemplate(new DataSourceTransactionManager(sessionSource)));
        repository.setTableName("tch_sessions.SPRING_SESSION");
        repository.setDefaultMaxInactiveInterval(Duration.ofMinutes(30));
        return repository;
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> node() {
        // JdbcSession is package-private. Expose the public Session interface only;
        // every save below uses a session created/read by that same repository.
        return (FindByIndexNameSessionRepository<Session>) (FindByIndexNameSessionRepository<?>) nodeImplementation();
    }

    @Test void newRepositoryRestoresMinimalContextAndCsrfWithoutCredentials() {
        var first = node(); var session = first.createSession();
        String actor = UUID.randomUUID().toString();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        // A fixture string UUID, not AccountStore.Caregiver (which holds passwordHash).
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of(new SimpleGrantedAuthority("ROLE_CAREGIVER"))));
        session.setAttribute(SECURITY_CONTEXT, context);
        session.setAttribute("probeCsrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "fictional-csrf-probe"));
        first.save(session);

        var replacement = node(); var restored = replacement.findById(session.getId());
        assertThat(restored).isNotNull();
        SecurityContext storedContext = restored.getAttribute(SECURITY_CONTEXT);
        assertThat(storedContext.getAuthentication().getPrincipal()).isEqualTo(actor);
        assertThat(storedContext.getAuthentication().getCredentials()).isNull();
        assertThat(storedContext.getAuthentication().getAuthorities()).extracting("authority").containsExactly("ROLE_CAREGIVER");
        DefaultCsrfToken csrf = restored.getAttribute("probeCsrf");
        assertThat(csrf.getToken()).isEqualTo("fictional-csrf-probe");
        assertThat(replacement.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, actor)).containsKey(session.getId());
    }

    @Test void changingSessionIdInvalidatesOldLookupOnAnotherRepository() {
        var first = node(); var second = node(); var session = first.createSession();
        session.setAttribute("probeActor", "fictional-actor"); first.save(session);
        String oldId = session.getId();
        var rotating = second.findById(oldId); String newId = rotating.changeSessionId(); second.save(rotating);
        assertThat(first.findById(oldId)).isNull();
        assertThat(first.findById(newId)).isNotNull();
        assertThat(first.findById(newId).<String>getAttribute("probeActor")).isEqualTo("fictional-actor");
    }

    @Test void deleteRemovesAttributesAndAStaleSaveCannotRecreateDeletedSession() {
        var first = node(); var second = node(); var session = first.createSession();
        session.setAttribute("probeActor", "fictional-actor"); first.save(session);
        var stale = second.findById(session.getId());
        first.deleteById(session.getId());
        stale.setAttribute("probeActor", "fictional-stale-change"); second.save(stale);
        assertThat(second.findById(session.getId())).isNull();
        var jdbc = new JdbcTemplate(sessionSource);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session_attributes", Integer.class)).isZero();
    }

    @Test void expiredSessionCannotRestoreEvenBeforeScheduledCleanup() {
        var first = node(); var session = first.createSession();
        session.setLastAccessedTime(Instant.now().minus(Duration.ofHours(1)));
        session.setMaxInactiveInterval(Duration.ofMinutes(30));
        first.save(session);
        assertThat(node().findById(session.getId())).isNull();
    }

    @Test void cleanupDeletesExpiredRowsAndRetainsActiveSessions() {
        var first = node(); var expired = first.createSession(); var active = first.createSession();
        expired.setAttribute("probeActor", "fictional-expired");
        expired.setLastAccessedTime(Instant.now().minus(Duration.ofHours(1)));
        expired.setMaxInactiveInterval(Duration.ofMinutes(30));
        first.save(expired); first.save(active);
        nodeImplementation().cleanUpExpiredSessions();
        assertThat(node().findById(active.getId())).isNotNull();
        assertThat(new JdbcTemplate(sessionSource).queryForObject("SELECT count(*) FROM spring_session_attributes", Integer.class)).isZero();
        assertThat(new JdbcTemplate(sessionSource).queryForObject("SELECT count(*) FROM spring_session", Integer.class)).isEqualTo(1);
    }

    @Test void independentAttributeChangesArePreservedAcrossRepositories() {
        var first = node(); var second = node(); var session = first.createSession();
        session.setAttribute("probeA", "initial-a"); session.setAttribute("probeB", "initial-b"); first.save(session);
        var left = first.findById(session.getId()); var right = second.findById(session.getId());
        left.setAttribute("probeA", "changed-a"); right.setAttribute("probeB", "changed-b");
        first.save(left); second.save(right);
        var restored = node().findById(session.getId());
        assertThat(restored.<String>getAttribute("probeA")).isEqualTo("changed-a");
        assertThat(restored.<String>getAttribute("probeB")).isEqualTo("changed-b");
    }
}
