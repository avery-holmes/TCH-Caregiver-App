package care.tch.beta;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import org.postgresql.PGConnection;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Test-only transaction rehearsal. No caller-supplied password, URL or hosted target. */
final class DisposableCredentialActivation implements AutoCloseable {
    private static final Map<String, String> GROUPS = Map.of(
        "tch_app_login_a", "tch_runtime", "tch_app_login_b", "tch_runtime",
        "tch_session_login_a", "tch_session_runtime", "tch_session_login_b", "tch_session_runtime");
    private final Connection transaction;
    private final String url, slot;
    private final char[] password;
    private boolean committed, closed;

    private DisposableCredentialActivation(Connection transaction, String url, String slot, char[] password) {
        this.transaction = transaction; this.url = url; this.slot = slot; this.password = password;
    }

    static DisposableCredentialActivation begin(DatabaseRoleFixture fixture, String scope, String slot) {
        if (!"DISPOSABLE_TEST".equals(scope) || slot == null || !GROUPS.containsKey(slot)
            || !fixture.database.matches("tch_role_probe_[a-f0-9]{32}")) throw rejected();
        Connection connection = null;
        char[] password = null;
        try {
            connection = fixture.admin.getConnection(); connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SET LOCAL lock_timeout = '3s'");
                statement.execute("SET LOCAL statement_timeout = '5s'");
                statement.execute("SELECT pg_advisory_xact_lock(73420129)");
                try (var row = statement.executeQuery("SELECT current_database()")) {
                    if (!row.next() || !fixture.database.equals(row.getString(1))) throw rejected();
                }
            }
            // Bind identifiers as values for catalog checks; ALTER uses only the fixed allowlist.
            try (var check = connection.prepareStatement("SELECT NOT (rolcanlogin OR rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls OR rolinherit) AND rolconfig IS NULL FROM pg_roles WHERE rolname = ?")) {
                check.setString(1, slot);
                try (var row = check.executeQuery()) { if (!row.next() || !row.getBoolean(1)) throw rejected(); }
            }
            try (var check = connection.prepareStatement("SELECT count(*) = 1 AND bool_and(parent.rolname = ? AND m.inherit_option AND NOT m.set_option AND NOT m.admin_option) FROM pg_auth_members m JOIN pg_roles child ON child.oid = m.member JOIN pg_roles parent ON parent.oid = m.roleid WHERE child.rolname = ?")) {
                check.setString(1, GROUPS.get(slot)); check.setString(2, slot);
                try (var row = check.executeQuery()) { if (!row.next() || !row.getBoolean(1)) throw rejected(); }
            }
            // Generated ephemeral material only. Driver handles SCRAM and SQL quoting;
            // no plaintext password interpolation, home-grown crypto or secret fetching.
            password = (UUID.randomUUID().toString() + "'\\;").toCharArray();
            char[] driverPassword = password.clone();
            try { connection.unwrap(PGConnection.class).alterUserPassword(slot, driverPassword, "scram-sha-256"); }
            finally { Arrays.fill(driverPassword, '\0'); }
            try (var statement = connection.createStatement()) { statement.execute("ALTER ROLE " + slot + " LOGIN"); }
            String schema = GROUPS.get(slot).equals("tch_runtime") ? "public" : "tch_sessions";
            String url = ((DriverManagerDataSource) fixture.adminSource(schema)).getUrl();
            return new DisposableCredentialActivation(connection, url, slot, password);
        } catch (Exception failure) {
            if (password != null) Arrays.fill(password, '\0');
            if (connection != null) {
                try { connection.rollback(); } catch (SQLException ignored) { /* no driver diagnostics */ }
                try { connection.close(); } catch (SQLException ignored) { /* no driver diagnostics */ }
            }
            throw rejected();
        }
    }

    void commit() {
        if (closed || committed) throw rejected();
        try { transaction.commit(); committed = true; } catch (SQLException failure) { throw rejected(); }
    }

    Connection connect() {
        if (closed || !committed) throw rejected();
        try { return DriverManager.getConnection(url, slot, new String(password)); }
        catch (SQLException failure) { throw rejected(); }
    }

    @Override public void close() {
        if (closed) return;
        closed = true; Arrays.fill(password, '\0');
        try { if (!committed) transaction.rollback(); }
        catch (SQLException failure) { throw rejected(); }
        finally { try { transaction.close(); } catch (SQLException failure) { throw rejected(); } }
    }
    @Override public String toString() { return "DisposableCredentialActivation[redacted]"; }
    private static IllegalStateException rejected() { return new IllegalStateException("Disposable credential activation rejected"); }
}
