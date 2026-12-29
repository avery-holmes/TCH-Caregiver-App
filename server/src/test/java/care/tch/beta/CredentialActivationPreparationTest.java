package care.tch.beta;

import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialActivationPreparationTest {
    DatabaseRoleFixture fixture;
    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); fixture.bindLoginSlots();
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    @Test void generatedScramPasswordAndLoginCommitTogetherThenFreshConnectionIsRestricted() throws Exception {
        try (var activation = begin("tch_app_login_a")) {
            assertThat(activation.toString()).isEqualTo("DisposableCredentialActivation[redacted]");
            assertThrows(IllegalStateException.class, activation::connect);
            assertThat(enabled()).isFalse();
            activation.commit();
            try (var fresh = activation.connect(); var statement = fresh.createStatement()) {
                try (var row = statement.executeQuery("SELECT current_user, count(*) FROM caregiver_account")) {
                    assertThat(row.next()).isTrue(); assertThat(row.getString(1)).isEqualTo("tch_app_login_a"); assertThat(row.getInt(2)).isZero();
                }
                assertThrows(SQLException.class, () -> statement.execute("SET ROLE tch_schema_owner"));
            }
            assertThat(scram()).isTrue();
            assertThrows(IllegalStateException.class, activation::commit);
        }
    }

    @Test void closingBeforeCommitRollsBackPasswordAndLogin() {
        try (var activation = begin("tch_app_login_a")) { assertThat(enabled()).isFalse(); }
        assertThat(enabled()).isFalse();
        assertThat(passwordIsNull()).isTrue();
    }

    @ParameterizedTest(name = "reject activation scope {0}")
    @ValueSource(strings = {"NOT_APPROVED", "HOSTED"})
    void unmarkedTargetsStayDisabled(String scope) {
        assertRejected(() -> DisposableCredentialActivation.begin(fixture, scope, "tch_app_login_a"));
        assertThat(enabled()).isFalse(); assertThat(passwordIsNull()).isTrue();
    }

    @Test void arbitraryOrMigrationSlotIsNotAcceptedByRuntimeActivation() {
        for (String slot : new String[]{"tch_app_login_a; SELECT 1", "tch_migration_login_a"}) {
            assertRejected(() -> begin(slot));
        }
        assertThat(enabled()).isFalse(); assertThat(passwordIsNull()).isTrue();
    }

    @Test void permissionDriftIsRejectedBeforePasswordOrLoginChanges() {
        new JdbcTemplate(fixture.admin).execute("GRANT tch_session_runtime TO tch_app_login_a WITH INHERIT TRUE");
        assertRejected(() -> begin("tch_app_login_a"));
        assertThat(enabled()).isFalse(); assertThat(passwordIsNull()).isTrue();
    }

    @Test void alreadyActiveSlotIsRefusedWithoutBreakingExistingCredential() throws Exception {
        var active = fixture.activateTestSlot("tch_app_login_a", "public");
        assertRejected(() -> begin("tch_app_login_a"));
        try (var connection = active.getConnection()) { assertThat(connection.isValid(2)).isTrue(); }
    }

    @Test void sessionActivationDoesNotGrantCareDataAccess() throws Exception {
        try (var activation = begin("tch_session_login_b")) {
            activation.commit();
            try (var connection = activation.connect(); var statement = connection.createStatement()) {
                try (var row = statement.executeQuery("SELECT current_user")) { assertThat(row.next()).isTrue(); assertThat(row.getString(1)).isEqualTo("tch_session_login_b"); }
                assertThrows(SQLException.class, () -> statement.execute("SELECT * FROM public.caregiver_account"));
            }
        }
    }

    private DisposableCredentialActivation begin(String slot) { return DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", slot); }
    private boolean enabled() { return new JdbcTemplate(fixture.admin).queryForObject("SELECT rolcanlogin FROM pg_roles WHERE rolname = 'tch_app_login_a'", Boolean.class); }
    private boolean scram() { return catalog("SELECT rolpassword LIKE 'SCRAM-SHA-256$%' FROM pg_authid WHERE rolname = 'tch_app_login_a'"); }
    private boolean passwordIsNull() { return catalog("SELECT rolpassword IS NULL FROM pg_authid WHERE rolname = 'tch_app_login_a'"); }
    private boolean catalog(String query) {
        // Superuser observation stays in this JVM's disposable container; return only a boolean.
        var pg = PostgresIntegrationTest.POSTGRES;
        return new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())).queryForObject(query, Boolean.class);
    }
    private void assertRejected(org.junit.jupiter.api.function.Executable action) {
        var failure = assertThrows(IllegalStateException.class, action);
        assertThat(failure.getMessage()).isEqualTo("Disposable credential activation rejected");
        assertThat(failure.getCause()).isNull(); assertThat(failure.getSuppressed()).isEmpty();
    }
}
