package care.tch.beta;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Only the JVM's Testcontainers instance; no environment/developer/hosted URL. */
final class DatabaseRoleFixture implements AutoCloseable {
    static final List<String> SLOTS = List.of("tch_app_login_a", "tch_app_login_b", "tch_session_login_a", "tch_session_login_b", "tch_migration_login_a", "tch_migration_login_b");
    final String database = "tch_role_probe_" + UUID.randomUUID().toString().replace("-", "");
    final DataSource admin;
    private final JdbcTemplate cluster;
    private final String bootstrapUser = "probe_bootstrap_" + UUID.randomUUID().toString().replace("-", "");
    private final String bootstrapPassword = UUID.randomUUID().toString().replace("-", "");
    private final List<String> loginRoles = new ArrayList<>();
    private boolean ownsRoles;

    DatabaseRoleFixture() {
        var postgres = PostgresIntegrationTest.POSTGRES;
        postgres.start();
        cluster = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        cluster.execute("CREATE ROLE " + bootstrapUser + " LOGIN NOSUPERUSER NOCREATEDB CREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '" + bootstrapPassword + "'");
        cluster.execute("CREATE DATABASE " + database + " OWNER " + bootstrapUser + " TEMPLATE template0");
        admin = adminSource("public");
    }

    DataSource adminSource(String schema) {
        var postgres = PostgresIntegrationTest.POSTGRES;
        URI base = URI.create(postgres.getJdbcUrl().substring("jdbc:".length()));
        return new DriverManagerDataSource("jdbc:" + base.resolve("/" + database + "?currentSchema=" + schema), bootstrapUser, bootstrapPassword);
    }

    void bootstrap() throws Exception {
        runProposal(admin, "bootstrap-roles.proposal.sql", "DISPOSABLE_TEST");
        ownsRoles = true;
    }

    void bindLoginSlots() throws Exception {
        runProposal(admin, "bind-login-slots.proposal.sql", "DISPOSABLE_TEST");
        loginRoles.addAll(SLOTS);
    }

    DriverManagerDataSource activateTestSlot(String slot, String schema) {
        if (!SLOTS.contains(slot) || !loginRoles.contains(slot)) throw new IllegalArgumentException("Unexpected disposable login slot");
        String password = UUID.randomUUID().toString().replace("-", "");
        // TEST ONLY, generated ephemeral password; not a production secret loader.
        new JdbcTemplate(admin).execute("ALTER ROLE " + slot + " LOGIN PASSWORD '" + password + "'");
        return new DriverManagerDataSource(((DriverManagerDataSource) adminSource(schema)).getUrl(), slot, password);
    }

    void removeTestGrantAuthority() {
        var postgres = PostgresIntegrationTest.POSTGRES;
        var superuser = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        superuser.execute("REVOKE ADMIN OPTION FOR tch_session_runtime FROM " + bootstrapUser);
    }

    static void runProposal(DataSource source, String name, String scope) throws Exception {
        String sql = new ClassPathResource("operations/" + name).getContentAsString(StandardCharsets.UTF_8);
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (var marker = connection.prepareStatement("SELECT set_config('tch.bootstrap_scope', ?, true)")) {
                    marker.setString(1, scope); marker.execute();
                }
                // JDBC executes the complete PostgreSQL dollar-quoted script, not a
                // naive semicolon splitter. The caller owns a single atomic transaction.
                try (var statement = connection.createStatement()) { statement.execute(sql); }
                connection.commit();
            } catch (Exception failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    DataSource login(String group, String schema) {
        if (!List.of("tch_migrator", "tch_runtime", "tch_session_runtime").contains(group)) throw new IllegalArgumentException("Unexpected probe role");
        String login = "probe_login_" + UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString().replace("-", "");
        // Generated hex identifiers/passwords exist only in this disposable container.
        var jdbc = new JdbcTemplate(admin);
        jdbc.execute("CREATE ROLE " + login + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '" + password + "'");
        loginRoles.add(login);
        jdbc.execute("GRANT " + group + " TO " + login + " WITH INHERIT TRUE");
        jdbc.execute("GRANT " + group + " TO " + login + " WITH SET TRUE");
        return new DriverManagerDataSource(((DriverManagerDataSource) adminSource(schema)).getUrl(), login, password);
    }

    static DataSource owner(DataSource migrator) {
        return new DelegatingDataSource(migrator) {
            @Override public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection();
                try (var statement = connection.createStatement()) { statement.execute("SET ROLE tch_schema_owner"); }
                catch (SQLException failure) { connection.close(); throw failure; }
                return connection;
            }
        };
    }

    DataSource migrateV2() throws Exception {
        DataSource owner = owner(login("tch_migrator", "public"));
        Flyway.configure().dataSource(owner).defaultSchema("public").schemas("public").target("2").cleanDisabled(true).load().migrate();
        runProposal(owner, "grant-runtime-v2.proposal.sql", "DISPOSABLE_TEST");
        return owner;
    }

    @Override public void close() {
        // Generated database name, fixed container connection, and roles created by
        // this fixture only. No cleanup command accepts caller/environment paths.
        if (!database.matches("tch_role_probe_[a-f0-9]{32}")) throw new IllegalStateException("Unexpected probe database");
        cluster.execute("DROP DATABASE " + database + " WITH (FORCE)");
        for (String login : loginRoles) cluster.execute("DROP ROLE " + login);
        if (ownsRoles) for (String role : List.of("tch_migrator", "tch_runtime", "tch_session_runtime", "tch_schema_owner")) cluster.execute("DROP ROLE " + role);
        cluster.execute("DROP ROLE " + bootstrapUser);
    }
}
