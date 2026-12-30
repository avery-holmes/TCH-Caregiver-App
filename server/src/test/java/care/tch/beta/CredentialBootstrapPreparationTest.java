package care.tch.beta;

import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialBootstrapPreparationTest {
    DatabaseRoleFixture fixture;
    @BeforeEach void prepare() throws Exception { fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    @Test void freshSlotsStayDisabledAndHaveOnlyIntendedMembershipOptions() throws Exception {
        fixture.bindLoginSlots(); var jdbc = new JdbcTemplate(fixture.admin);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname LIKE 'tch_%_login_%' AND (rolcanlogin OR rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname LIKE 'tch_%_login_%'", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT pg_has_role('tch_app_login_a','tch_runtime','USAGE') AND NOT pg_has_role('tch_app_login_a','tch_runtime','SET') AND NOT pg_has_role('tch_app_login_a','tch_schema_owner','SET')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT pg_has_role('tch_migration_login_a','tch_migrator','USAGE') AND pg_has_role('tch_migration_login_a','tch_schema_owner','SET') AND NOT pg_has_role('tch_migration_login_a','tch_schema_owner','USAGE')", Boolean.class)).isTrue();
        assertThrows(SQLException.class, fixture::bindLoginSlots);
    }

    @Test void unmarkedBindingCreatesNoSlots() throws Exception {
        assertThrows(SQLException.class, () -> DatabaseRoleFixture.runProposal(fixture.admin, "bind-login-slots.proposal.sql", "NOT_APPROVED"));
        assertThat(new JdbcTemplate(fixture.admin).queryForObject("SELECT count(*) FROM pg_roles WHERE rolname LIKE 'tch_%_login_%'", Integer.class)).isZero();
    }

    @Test void failureAfterFirstBindingsRollsBackAllNewRoles() {
        fixture.removeTestGrantAuthority();
        assertThrows(SQLException.class, fixture::bindLoginSlots);
        assertThat(new JdbcTemplate(fixture.admin).queryForObject("SELECT count(*) FROM pg_roles WHERE rolname LIKE 'tch_%_login_%'", Integer.class)).isZero();
    }

    @Test void rotationPreservesGrantsButDisablingLoginDoesNotTerminateExistingConnections() throws Exception {
        fixture.bindLoginSlots();
        var first = fixture.activateTestSlot("tch_app_login_a", "public");
        try (var old = first.getConnection()) {
            var replacement = fixture.activateTestSlot("tch_app_login_b", "public");
            assertThat(new JdbcTemplate(replacement).queryForObject("SELECT count(*) FROM caregiver_account", Integer.class)).isZero();
            new JdbcTemplate(fixture.admin).execute("ALTER ROLE tch_app_login_a NOLOGIN");
            assertThrows(SQLException.class, first::getConnection);
            try (var statement = old.createStatement(); var result = statement.executeQuery("SELECT 1")) {
                assertThat(result.next()).isTrue(); assertThat(result.getInt(1)).isEqualTo(1);
            }
            DatabaseRolePreparationTest.denied(replacement, "SET ROLE tch_schema_owner");
        }
    }

    @Test void sessionAndMigrationSlotsRetainSeparateAuthority() throws Exception {
        fixture.bindLoginSlots();
        var session = fixture.activateTestSlot("tch_session_login_a", "tch_sessions");
        DatabaseRolePreparationTest.denied(session, "SELECT * FROM public.caregiver_account");
        var migrator = fixture.activateTestSlot("tch_migration_login_a", "public");
        DatabaseRolePreparationTest.denied(migrator, "CREATE TABLE public.unowned_slot_probe (id int)");
        var owner = new JdbcTemplate(DatabaseRoleFixture.owner(migrator));
        owner.execute("CREATE TABLE public.slot_owner_probe (id int)");
        assertThat(owner.queryForObject("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid = 'public.slot_owner_probe'::regclass", String.class)).isEqualTo("tch_schema_owner");
    }
}
