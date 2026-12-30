package care.tch.beta;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

class PostgresMigrationTest extends PostgresIntegrationTest {
    @Test void upgradesCoreSchemaPreservingPhotoBytesAndBackfillsOwnersWithoutFeedingSchema() {
        String schema = "migration_test_" + UUID.randomUUID().toString().replace("-", "");
        String base = POSTGRES.getJdbcUrl();
        var source = new DriverManagerDataSource(base + (base.contains("?") ? "&" : "?") + "currentSchema=" + schema,
            POSTGRES.getUsername(), POSTGRES.getPassword());
        var jdbc = new JdbcTemplate(source);
        try {
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("1").load().migrate();
            UUID owner = UUID.randomUUID(), child = UUID.randomUUID();
            OffsetDateTime time = OffsetDateTime.parse("2026-01-15T09:30:00-05:00");
            jdbc.update("INSERT INTO caregiver_account VALUES (?, ?, ?, ?, ?)", owner, "migration@example.test", "Fictional caregiver", "synthetic-hash", time);
            byte[] photo = { 0, 1, -1, 42 };
            jdbc.update("INSERT INTO child_profile (id, owner_id, display_name, time_zone, care_summary, photo, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                child, owner, "Fictional child", "America/New_York", "", photo, time);
            // This test owns the V1 -> V2 boundary, even after later migrations are added.
            var flyway = Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration", "classpath:db/future-probe").target("2").load();
            flyway.migrate(); flyway.validate();
            assertThat(jdbc.queryForObject("SELECT role FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", String.class, child, owner)).isEqualTo("OWNER");
            assertThat(jdbc.queryForObject("SELECT photo FROM child_profile", byte[].class)).containsExactly(photo);
            assertThat(jdbc.queryForObject("SELECT updated_at FROM child_profile", OffsetDateTime.class).toInstant()).isEqualTo(time.toInstant());
            assertThat(flyway.info().applied()).filteredOn(item -> item.getVersion() != null)
                .extracting(item -> item.getVersion().toString()).containsExactly("1", "2");
            assertThat(flyway.info().all()).filteredOn(item -> item.getVersion() != null)
                .extracting(item -> item.getVersion().toString()).contains("900");
            assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = ? AND table_name = 'future_migration_probe'", schema)).isEmpty();
            assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = ? AND table_name LIKE '%feeding%'", schema)).isEmpty();
        } finally {
            new JdbcTemplate(new DriverManagerDataSource(base, POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }
}
