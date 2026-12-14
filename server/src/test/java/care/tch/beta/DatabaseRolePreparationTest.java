package care.tch.beta;

import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Real PostgreSQL logins test the proposal, not simulated SET ROLE as superuser. */
class DatabaseRolePreparationTest {
    DatabaseRoleFixture fixture;
    @BeforeEach void create() { fixture = new DatabaseRoleFixture(); }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    @Test void unmarkedBootstrapFailsWithoutCreatingAnyRoles() throws Exception {
        assertThrows(SQLException.class, () -> DatabaseRoleFixture.runProposal(fixture.admin, "bootstrap-roles.proposal.sql", "NOT_APPROVED"));
        assertThat(new JdbcTemplate(fixture.admin).queryForObject("SELECT count(*) FROM pg_roles WHERE rolname LIKE 'tch_%'", Integer.class)).isZero();
    }

    @Test void repeatedBootstrapRefusesToReconcileExistingRoles() throws Exception {
        fixture.bootstrap();
        assertThrows(SQLException.class, fixture::bootstrap);
        var roles = new JdbcTemplate(fixture.admin).queryForList("SELECT rolname FROM pg_roles WHERE rolname LIKE 'tch_%' AND (rolcanlogin OR rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)", String.class);
        assertThat(roles).isEmpty();
    }

    @Test void realMigratorMustExplicitlySelectOwnerAndOwnsBoundedMigrations() throws Exception {
        assertThat(new JdbcTemplate(fixture.admin).queryForObject("SELECT rolsuper FROM pg_roles WHERE rolname = current_user", Boolean.class)).isFalse();
        fixture.bootstrap();
        DataSource migrator = fixture.login("tch_migrator", "public");
        denied(migrator, "CREATE TABLE public.unowned_probe (id int)");
        fixture.migrateV2();
        var jdbc = new JdbcTemplate(fixture.admin);
        assertThat(jdbc.queryForList("SELECT DISTINCT pg_get_userbyid(relowner) FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind = 'r'", String.class)).containsExactly("tch_schema_owner");
        assertThat(jdbc.queryForList("SELECT version FROM public.flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank", String.class)).containsExactly("1", "2");
    }

    @Test void runtimeSupportsExistingWritesAndTransactionsWithoutMigrationPrivileges() throws Exception {
        fixture.bootstrap(); fixture.migrateV2();
        var runtime = new JdbcTemplate(fixture.login("tch_runtime", "public"));
        UUID caregiver = UUID.randomUUID(), child = UUID.randomUUID();
        runtime.update("INSERT INTO caregiver_account VALUES (?, 'roles@example.test', 'Fictional role caregiver', 'synthetic-hash', now())", caregiver);
        runtime.update("INSERT INTO child_profile (id, owner_id, display_name, time_zone, care_summary, updated_at) VALUES (?, ?, 'Fictional role child', 'UTC', '', now())", child, caregiver);
        runtime.update("INSERT INTO care_circle_membership VALUES (?, ?, 'OWNER', now())", child, caregiver);
        assertThat(runtime.update("UPDATE child_profile SET photo = ?, revision = revision + 1 WHERE id = ?", new byte[]{1, 2}, child)).isEqualTo(1);
        UUID recipient = UUID.randomUUID(), invitation = UUID.randomUUID();
        runtime.update("INSERT INTO caregiver_account VALUES (?, 'recipient@example.test', 'Fictional recipient', 'synthetic-hash', now())", recipient);
        runtime.update("INSERT INTO care_circle_invitation (id, child_id, recipient_id, invited_by, role, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, 'VIEWER', ?, now(), now() + interval '1 day')", invitation, child, recipient, caregiver, "a".repeat(64));
        assertThat(runtime.update("UPDATE care_circle_invitation SET revoked_at = now() WHERE id = ?", invitation)).isEqualTo(1);
        assertThat(runtime.update("DELETE FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", child, caregiver)).isEqualTo(1);
        assertThat(runtime.queryForObject("SELECT display_name FROM child_profile WHERE id = ?", String.class, child)).isEqualTo("Fictional role child");

        UUID rolledBack = UUID.randomUUID();
        try (var connection = runtime.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("INSERT INTO caregiver_account VALUES ('" + rolledBack + "', 'rollback-role@example.test', 'Fictional rollback', 'synthetic-hash', now())");
                SQLException failure = assertThrows(SQLException.class, () -> statement.execute("INSERT INTO care_circle_membership VALUES ('" + UUID.randomUUID() + "', '" + rolledBack + "', 'VIEWER', now())"));
                assertThat(failure.getSQLState()).isEqualTo("23503");
            } finally { connection.rollback(); }
        }
        assertThat(runtime.queryForObject("SELECT count(*) FROM caregiver_account WHERE id = ?", Integer.class, rolledBack)).isZero();
    }

    @ParameterizedTest(name = "runtime cannot {0}")
    @CsvSource(delimiter = '|', value = {
        "create application tables|CREATE TABLE public.unreviewed_probe (id int)",
        "create schemas|CREATE SCHEMA unreviewed_probe",
        "create temporary tables|CREATE TEMP TABLE temporary_probe (id int)",
        "alter application tables|ALTER TABLE public.child_profile ADD COLUMN unreviewed_probe int",
        "truncate care data|TRUNCATE public.child_profile CASCADE",
        "read migration history|SELECT * FROM public.flyway_schema_history",
        "assume the schema owner|SET ROLE tch_schema_owner",
        "assume the session role|SET ROLE tch_session_runtime"
    })
    void runtimeCannotPerformPrivilegedOperations(String description, String sql) throws Exception {
        fixture.bootstrap(); fixture.migrateV2();
        denied(fixture.login("tch_runtime", "public"), sql);
    }

    @Test void futureObjectsAndFunctionsAreNotGrantedAutomatically() throws Exception {
        fixture.bootstrap(); var owner = new JdbcTemplate(fixture.migrateV2());
        owner.execute("CREATE TABLE public.future_acl_probe (id int)");
        owner.execute("CREATE FUNCTION public.future_acl_probe_fn() RETURNS int LANGUAGE sql AS 'SELECT 1'");
        var runtime = fixture.login("tch_runtime", "public");
        denied(runtime, "SELECT * FROM public.future_acl_probe");
        denied(runtime, "SELECT public.future_acl_probe_fn()");
    }

    @Test void sessionRoleCannotReadCareDataAndRuntimeCannotReadSessionData() throws Exception {
        fixture.bootstrap(); var owner = new JdbcTemplate(fixture.migrateV2());
        owner.execute("CREATE TABLE tch_sessions.isolation_probe (id int)");
        owner.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON tch_sessions.isolation_probe TO tch_session_runtime");
        var sessions = fixture.login("tch_session_runtime", "tch_sessions");
        new JdbcTemplate(sessions).update("INSERT INTO isolation_probe VALUES (1)");
        denied(sessions, "SELECT * FROM public.caregiver_account");
        denied(sessions, "SET ROLE tch_runtime");
        denied(fixture.login("tch_runtime", "public"), "SELECT * FROM tch_sessions.isolation_probe");
    }

    static void denied(DataSource source, String sql) throws Exception {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            var failure = assertThrows(SQLException.class, () -> statement.execute(sql));
            assertThat(failure.getSQLState()).isEqualTo("42501");
        }
    }
}
