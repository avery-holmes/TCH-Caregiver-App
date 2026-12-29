package care.tch.beta;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** PostgreSQL-backed metadata journal in the generated fixture only; never installed by startup. */
final class DisposableActivationJournal {
    record Snapshot(Phase phase, long revision) {}
    private final JdbcTemplate jdbc;
    private final String database;

    DisposableActivationJournal(DatabaseRoleFixture fixture, String scope) {
        if (!"DISPOSABLE_TEST".equals(scope)) throw rejected();
        database = fixture.database;
        jdbc = new JdbcTemplate(fixture.admin); jdbc.setQueryTimeout(5);
        try { if (!database.equals(jdbc.queryForObject("SELECT current_database()", String.class))) throw rejected(); }
        catch (Exception failure) { throw rejected(); }
    }

    Snapshot register(Intent intent) {
        checkTarget(intent);
        try {
            jdbc.update("""
                INSERT INTO tch_recovery_probe.activation_operation
                    (operation_id, target_id, database_name, slot, secret_arn, expected_current, pending_version, phase)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PLANNED') ON CONFLICT (operation_id) DO NOTHING
                """, intent.operationId(), intent.binding().targetId(), database, intent.binding().slot(), intent.binding().secretArn(), intent.expectedCurrent(), intent.pendingVersion());
            return read(intent);
        } catch (Exception failure) { throw rejected(); }
    }

    Snapshot read(Intent intent) {
        checkTarget(intent);
        try {
            var rows = jdbc.query("SELECT operation_id, target_id, database_name, slot, secret_arn, expected_current, pending_version, phase, revision FROM tch_recovery_probe.activation_operation WHERE operation_id = ?", (rs, row) -> {
                var binding = new Binding(rs.getObject("target_id", UUID.class), rs.getString("database_name"), rs.getString("slot"), rs.getString("secret_arn"));
                var stored = new Intent(rs.getObject("operation_id", UUID.class), binding, rs.getObject("expected_current", UUID.class), rs.getObject("pending_version", UUID.class));
                if (!intent.equals(stored)) throw rejected();
                return new Snapshot(Phase.valueOf(rs.getString("phase")), rs.getLong("revision"));
            }, intent.operationId());
            if (rows.size() != 1) throw rejected();
            return rows.getFirst();
        } catch (Exception failure) { throw rejected(); }
    }

    boolean advance(Intent intent, Snapshot expected, Phase next) {
        checkTarget(intent);
        if (expected == null || next == null) throw rejected();
        try {
            return jdbc.update("""
                UPDATE tch_recovery_probe.activation_operation SET phase = ?, revision = revision + 1
                WHERE operation_id = ? AND phase = ? AND revision = ? AND target_id = ? AND database_name = ?
                    AND slot = ? AND secret_arn = ? AND expected_current = ? AND pending_version = ?
                """, next.name(), intent.operationId(), expected.phase().name(), expected.revision(), intent.binding().targetId(), database,
                intent.binding().slot(), intent.binding().secretArn(), intent.expectedCurrent(), intent.pendingVersion()) == 1;
        } catch (Exception failure) { throw rejected(); }
    }
    private void checkTarget(Intent intent) {
        if (intent == null || !database.equals(intent.binding().database())) throw rejected();
    }
    @Override public String toString() { return "DisposableActivationJournal[redacted]"; }
}
