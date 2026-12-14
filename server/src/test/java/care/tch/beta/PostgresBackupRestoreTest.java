package care.tch.beta;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;

/** Synthetic logical restore drill inside disposable PostgreSQL; no local/RDS data. */
class PostgresBackupRestoreTest extends PostgresIntegrationTest {
    @Test void logicalBackupRestoresCoreProfilePhotoOwnerMembershipAndMigrationHistory() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String schema = "backup_probe_" + suffix, restoredDatabase = "restore_probe_" + suffix;
        String dump = "/tmp/tch_backup_probe_" + suffix + ".dump";
        var source = dataSource(POSTGRES.getDatabaseName(), schema);
        var jdbc = new JdbcTemplate(source);
        try {
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("1").load().migrate();
            UUID owner = UUID.randomUUID(), child = UUID.randomUUID();
            OffsetDateTime occurred = OffsetDateTime.parse("2026-01-15T09:30:00-05:00");
            byte[] photo = {0, 1, 42, -1};
            jdbc.update("INSERT INTO caregiver_account VALUES (?, ?, ?, ?, ?)", owner, "restore@example.test", "Fictional restore caregiver", "synthetic-hash", occurred);
            jdbc.update("INSERT INTO child_profile (id, owner_id, display_name, time_zone, care_summary, photo, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                child, owner, "Fictional restore child", "America/New_York", "Synthetic restore drill only", photo, occurred);
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("2").load().migrate();

            execute("pg_dump", "--username=" + POSTGRES.getUsername(), "--dbname=" + POSTGRES.getDatabaseName(),
                "--schema=" + schema, "--format=custom", "--file=" + dump);
            execute("createdb", "--username=" + POSTGRES.getUsername(), "--template=template0", restoredDatabase);
            execute("pg_restore", "--username=" + POSTGRES.getUsername(), "--dbname=" + restoredDatabase,
                "--no-owner", "--exit-on-error", dump);

            var restoredSource = dataSource(restoredDatabase, schema);
            var restored = new JdbcTemplate(restoredSource);
            assertThat(restored.queryForObject("SELECT display_name FROM child_profile WHERE id = ?", String.class, child)).isEqualTo("Fictional restore child");
            assertThat(restored.queryForObject("SELECT photo FROM child_profile WHERE id = ?", byte[].class, child)).containsExactly(photo);
            assertThat(restored.queryForObject("SELECT updated_at FROM child_profile WHERE id = ?", OffsetDateTime.class, child).toInstant()).isEqualTo(occurred.toInstant());
            assertThat(restored.queryForObject("SELECT role FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", String.class, child, owner)).isEqualTo("OWNER");
            assertThat(restored.queryForObject("SELECT email FROM caregiver_account WHERE id = ?", String.class, owner)).isEqualTo("restore@example.test");
            var history = Flyway.configure().dataSource(restoredSource).schemas(schema).defaultSchema(schema).target("2").load();
            history.validate();
            assertThat(history.info().applied()).filteredOn(item -> item.getVersion() != null)
                .extracting(item -> item.getVersion().toString()).containsExactly("1", "2");
        } finally {
            // Names are generated here; only this container's test schema/database are removed.
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            execute("dropdb", "--username=" + POSTGRES.getUsername(), "--if-exists", restoredDatabase);
            // Archive stays only in the disposable container and disappears with it.
        }
    }

    private DriverManagerDataSource dataSource(String database, String schema) {
        URI base = URI.create(POSTGRES.getJdbcUrl().substring("jdbc:".length()));
        String url = "jdbc:" + base.resolve("/" + database + "?currentSchema=" + schema);
        return new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private void execute(String... command) throws Exception {
        // Only ephemeral container credentials; never a developer database or AWS secret.
        var arguments = new ArrayList<String>();
        arguments.add("env"); arguments.add("PGPASSWORD=" + POSTGRES.getPassword());
        arguments.addAll(Arrays.asList(command));
        var result = POSTGRES.execInContainer(arguments.toArray(String[]::new));
        assertThat(result.getExitCode()).as("%s: %s", command[0], result.getStderr()).isZero();
    }
}
