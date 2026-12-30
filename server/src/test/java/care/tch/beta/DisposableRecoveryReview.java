package care.tch.beta;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static care.tch.beta.DisposableActivationCoordinator.*;
import static care.tch.beta.DisposableActivationJournal.*;
import static care.tch.beta.RecoveryReconciliationContract.*;

/** Disposable review quarantine only; does not settle an external action or authorize retry. */
final class DisposableRecoveryReview {
    enum ReceiptState { MISSING, UNKNOWN, NOT_SENT, ACKNOWLEDGED }
    record Review(Attempt attempt, Claim reviewer, Snapshot source, ReceiptState receiptState, Instant reviewedAt) {
        @Override public String toString() { return "Review[redacted]"; }
    }
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final DisposableRecoveryAttempts attempts;
    DisposableRecoveryReview(DatabaseRoleFixture fixture, String scope) {
        attempts = new DisposableRecoveryAttempts(fixture, scope);
        jdbc = new JdbcTemplate(fixture.admin); jdbc.setQueryTimeout(5);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(fixture.admin)); transactions.setTimeout(5);
    }
    Review park(Intent intent, UUID attemptId, Claim claimant, Snapshot source) {
        if (intent == null || claimant == null || source == null || !intent.operationId().equals(claimant.operationId())) throw rejected();
        try {
            return transactions.execute(status -> {
                jdbc.queryForObject("SELECT set_config('tch.coordinator_worker', ?, true)", String.class, claimant.workerId().toString());
                jdbc.queryForObject("SELECT set_config('tch.coordinator_generation', ?, true)", String.class, Long.toString(claimant.generation()));
                var rows = jdbc.queryForList("SELECT generation FROM tch_recovery_probe.coordinator_claim WHERE operation_id = ? AND worker_id = ? AND generation = ? AND lease_until > clock_timestamp() FOR UPDATE",
                    intent.operationId(), claimant.workerId(), claimant.generation());
                if (rows.size() != 1) throw rejected();
                var existing = read(intent, attemptId);
                if (existing != null) {
                    if (!existing.reviewer().equals(claimant) || !existing.source().equals(source)) throw rejected();
                    return existing;
                }
                if (attempts.read(intent, attemptId).checkpoint().phase() != source.phase()) throw rejected();
                jdbc.update("INSERT INTO tch_recovery_probe.activation_review (attempt_id, reviewer_worker, reviewer_generation, source_revision) VALUES (?, ?, ?, ?)",
                    attemptId, claimant.workerId(), claimant.generation(), source.revision());
                return read(intent, attemptId);
            });
        } catch (Exception failure) { throw rejected(); }
    }
    Review read(Intent intent, UUID attemptId) {
        var attempt = attempts.read(intent, attemptId);
        try {
            var rows = jdbc.query("SELECT reviewer_worker, reviewer_generation, source_revision, receipt_state, reviewed_at FROM tch_recovery_probe.activation_review WHERE attempt_id = ?",
                (rs, row) -> new Review(attempt, new Claim(intent.operationId(), rs.getObject("reviewer_worker", UUID.class), rs.getLong("reviewer_generation")),
                    new Snapshot(attempt.checkpoint().phase(), rs.getLong("source_revision")), ReceiptState.valueOf(rs.getString("receipt_state")), rs.getTimestamp("reviewed_at").toInstant()), attemptId);
            if (rows.size() > 1) throw rejected(); return rows.isEmpty() ? null : rows.getFirst();
        } catch (Exception failure) { throw rejected(); }
    }
    @Override public String toString() { return "DisposableRecoveryReview[redacted]"; }
}
