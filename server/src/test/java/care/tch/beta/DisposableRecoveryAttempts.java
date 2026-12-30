package care.tch.beta;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static care.tch.beta.DisposableActivationCoordinator.*;
import static care.tch.beta.DisposableActivationJournal.*;
import static care.tch.beta.RecoveryReconciliationContract.*;

/** Disposable append-only correlation store, no action/credentials/automatic retry. */
final class DisposableRecoveryAttempts {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final DisposableActivationJournal journal;
    DisposableRecoveryAttempts(DatabaseRoleFixture fixture, String scope) {
        journal = new DisposableActivationJournal(fixture, scope);
        jdbc = new JdbcTemplate(fixture.admin); jdbc.setQueryTimeout(5);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(fixture.admin)); transactions.setTimeout(5);
    }
    Attempt prepare(Intent intent, Claim claim, Snapshot checkpoint, UUID id) {
        journal.read(intent);
        if (checkpoint == null || id == null || claim == null || !intent.operationId().equals(claim.operationId())) throw rejected();
        return owned(claim, () -> {
            jdbc.update("INSERT INTO tch_recovery_probe.activation_attempt (attempt_id, operation_id, worker_id, generation, operation_revision, phase) VALUES (?, ?, ?, ?, ?, ?)",
                id, intent.operationId(), claim.workerId(), claim.generation(), checkpoint.revision(), checkpoint.phase().name());
            return read(intent, id);
        });
    }
    Attempt read(Intent intent, UUID id) {
        journal.read(intent);
        try {
            var rows = jdbc.query("SELECT worker_id, generation, operation_revision, phase, prepared_at FROM tch_recovery_probe.activation_attempt WHERE attempt_id = ? AND operation_id = ?",
                (rs, row) -> new Attempt(id, intent, new Claim(intent.operationId(), rs.getObject("worker_id", UUID.class), rs.getLong("generation")),
                    new Snapshot(Phase.valueOf(rs.getString("phase")), rs.getLong("operation_revision")), rs.getTimestamp("prepared_at").toInstant()), id, intent.operationId());
            if (rows.size() != 1) throw rejected(); return rows.getFirst();
        } catch (Exception failure) { throw rejected(); }
    }
    Receipt record(Attempt expected, Claim claim, Completion completion) {
        if (expected == null || claim == null || completion == null || !expected.owner().equals(claim)) throw rejected();
        return owned(claim, () -> {
            if (!expected.equals(read(expected.intent(), expected.attemptId()))) throw rejected();
            jdbc.update("INSERT INTO tch_recovery_probe.activation_receipt (attempt_id, completion) VALUES (?, ?)", expected.attemptId(), completion.name());
            return receipt(expected);
        });
    }
    Receipt receipt(Attempt expected) {
        if (expected == null || !expected.equals(read(expected.intent(), expected.attemptId()))) throw rejected();
        try {
            var rows = jdbc.query("SELECT completion, received_at FROM tch_recovery_probe.activation_receipt WHERE attempt_id = ?",
                (rs, row) -> new Receipt(expected, Completion.valueOf(rs.getString("completion")), rs.getTimestamp("received_at").toInstant()), expected.attemptId());
            if (rows.size() > 1) throw rejected(); return rows.isEmpty() ? null : rows.getFirst();
        } catch (Exception failure) { throw rejected(); }
    }
    private <T> T owned(Claim claim, Supplier<T> work) {
        try {
            return transactions.execute(status -> {
                jdbc.queryForObject("SELECT set_config('tch.coordinator_worker', ?, true)", String.class, claim.workerId().toString());
                jdbc.queryForObject("SELECT set_config('tch.coordinator_generation', ?, true)", String.class, Long.toString(claim.generation()));
                return work.get();
            });
        } catch (Exception failure) { throw rejected(); }
    }
    @Override public String toString() { return "DisposableRecoveryAttempts[redacted]"; }
}
