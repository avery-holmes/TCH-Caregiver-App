package care.tch.beta;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Fixed-fixture ownership and read-only collection rehearsal; no external-action executor. */
final class DisposableActivationCoordinator {
    record Claim(UUID operationId, UUID workerId, long generation) {
        @Override public String toString() { return "Claim[redacted]"; }
    }
    record Collected(Intent intent, Claim claim, DisposableActivationJournal.Snapshot snapshot, Observation observation) {}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final DisposableActivationJournal journal;
    private final Clock clock;

    DisposableActivationCoordinator(DatabaseRoleFixture fixture, String scope, Clock clock) {
        journal = new DisposableActivationJournal(fixture, scope);
        jdbc = new JdbcTemplate(fixture.admin); jdbc.setQueryTimeout(5);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(fixture.admin));
        transactions.setTimeout(5); this.clock = clock;
    }

    Optional<Claim> claim(Intent intent, UUID worker) {
        if (worker == null) throw rejected();
        journal.read(intent);
        try {
            var rows = jdbc.query("""
                INSERT INTO tch_recovery_probe.coordinator_claim AS existing (operation_id, worker_id, generation, lease_until)
                SELECT operation_id, ?, 1, clock_timestamp() + interval '30 seconds'
                FROM tch_recovery_probe.activation_operation WHERE operation_id = ? AND phase NOT IN ('PROMOTED', 'REVIEW_REQUIRED')
                ON CONFLICT (operation_id) DO UPDATE SET worker_id = EXCLUDED.worker_id,
                    generation = existing.generation + 1, lease_until = clock_timestamp() + interval '30 seconds'
                WHERE existing.worker_id IS NULL OR existing.lease_until <= clock_timestamp()
                RETURNING generation
                """, (rs, row) -> new Claim(intent.operationId(), worker, rs.getLong(1)), worker, intent.operationId());
            return rows.stream().findFirst();
        } catch (Exception failure) { throw rejected(); }
    }
    boolean renew(Claim claim) {
        return updateClaim(claim, "lease_until = clock_timestamp() + interval '30 seconds'");
    }
    boolean release(Claim claim) { return updateClaim(claim, "worker_id = NULL, lease_until = NULL"); }
    private boolean updateClaim(Claim claim, String assignment) {
        if (claim == null) throw rejected();
        try {
            return jdbc.update("UPDATE tch_recovery_probe.coordinator_claim SET " + assignment
                + " WHERE operation_id = ? AND worker_id = ? AND generation = ? AND lease_until > clock_timestamp()",
                claim.operationId(), claim.workerId(), claim.generation()) == 1;
        } catch (Exception failure) { throw rejected(); }
    }

    Optional<Collected> collect(Intent intent, Claim claim, CredentialEvidenceCollector.Sources sources) {
        try (var budget = BoundedCredentialProviders.Budget.defaults()) {
            return collect(intent, claim, BoundedCredentialProviders.Providers.adapt(sources), budget);
        }
    }
    Optional<Collected> collect(Intent intent, Claim claim, BoundedCredentialProviders.Providers sources, BoundedCredentialProviders.Budget budget) {
        if (intent == null || claim == null || !intent.operationId().equals(claim.operationId()) || budget == null) throw rejected();
        if (!budget.available()) return Optional.empty();
        try {
            requireCurrent(claim, false);
            var snapshot = journal.read(intent);
            if (!budget.available()) return Optional.empty();
            var observation = CredentialEvidenceCollector.collect(intent, BoundedCredentialProviders.SHARED.bind(sources, budget), clock);
            if (!budget.available()) return Optional.empty();
            requireCurrent(claim, false);
            if (!snapshot.equals(journal.read(intent))) throw rejected();
            if (!budget.available()) return Optional.empty();
            return observation.map(value -> new Collected(intent, claim, snapshot, value));
        } catch (Exception failure) { throw rejected(); }
    }

    Decision decision(Collected collected) {
        if (collected == null) throw rejected();
        return owned(collected.intent(), collected.claim(), () -> {
            if (!collected.snapshot().equals(journal.read(collected.intent()))) throw rejected();
            return decide(collected.intent(), collected.snapshot().phase(), collected.observation(), clock.instant());
        }, false);
    }

    boolean recordVerifiedOutcome(Collected collected) {
        if (collected == null) throw rejected();
        return owned(collected.intent(), collected.claim(), () -> {
            if (!collected.snapshot().equals(journal.read(collected.intent()))) return false;
            var action = decide(collected.intent(), collected.snapshot().phase(), collected.observation(), clock.instant()).action();
            Phase next = switch (action) {
                case RECORD_VERIFIED -> Phase.VERIFIED;
                case RECORD_PROMOTED -> Phase.PROMOTED;
                default -> throw rejected();
            };
            return journal.advance(collected.intent(), collected.snapshot(), next);
        }, true);
    }

    // Low-level write-ahead helper for this fixture; it does not execute an apply/promote action.
    boolean checkpoint(Intent intent, Claim claim, DisposableActivationJournal.Snapshot expected, Phase next) {
        return owned(intent, claim, () -> journal.advance(intent, expected, next), true);
    }
    private <T> T owned(Intent intent, Claim claim, Supplier<T> work, boolean lock) {
        if (intent == null || claim == null || !intent.operationId().equals(claim.operationId())) throw rejected();
        try {
            if (!lock) { requireCurrent(claim, false); T result = work.get(); requireCurrent(claim, false); return result; }
            return transactions.execute(status -> {
                requireCurrent(claim, true);
                jdbc.queryForObject("SELECT set_config('tch.coordinator_worker', ?, true)", String.class, claim.workerId().toString());
                jdbc.queryForObject("SELECT set_config('tch.coordinator_generation', ?, true)", String.class, Long.toString(claim.generation()));
                T result = work.get(); requireCurrent(claim, true); return result;
            });
        } catch (Exception failure) { throw rejected(); }
    }
    private void requireCurrent(Claim claim, boolean lock) {
        var rows = jdbc.query("SELECT generation FROM tch_recovery_probe.coordinator_claim WHERE operation_id = ? AND worker_id = ? AND generation = ? AND lease_until > clock_timestamp()"
            + (lock ? " FOR UPDATE" : ""), (rs, row) -> rs.getLong(1), claim.operationId(), claim.workerId(), claim.generation());
        if (rows.size() != 1) throw rejected();
    }
    @Override public String toString() { return "DisposableActivationCoordinator[redacted]"; }
}
