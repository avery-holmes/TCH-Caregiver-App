package care.tch.beta;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static care.tch.beta.DisposableActivationCoordinator.*;
import static care.tch.beta.RecoveryReconciliationContract.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UncertainRecoveryReviewPreparationTest {
    DatabaseRoleFixture fixture;
    DisposableActivationJournal journal;
    DisposableActivationCoordinator coordinator;
    DisposableRecoveryAttempts attempts;
    DisposableRecoveryReview reviews;
    JdbcTemplate jdbc;
    Intent intent; Claim claim;
    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); fixture.bindLoginSlots();
        for (var script : List.of("credential-recovery-journal.proposal.sql", "coordinator-ownership.proposal.sql", "recovery-attempts.proposal.sql", "recovery-review.proposal.sql")) {
            DatabaseRoleFixture.runProposal(fixture.admin, script, "DISPOSABLE_TEST");
        }
        jdbc = new JdbcTemplate(fixture.admin); jdbc.setQueryTimeout(6);
        journal = new DisposableActivationJournal(fixture, "DISPOSABLE_TEST"); coordinator = new DisposableActivationCoordinator(fixture, "DISPOSABLE_TEST", Clock.systemUTC());
        attempts = new DisposableRecoveryAttempts(fixture, "DISPOSABLE_TEST"); reviews = new DisposableRecoveryReview(fixture, "DISPOSABLE_TEST");
        intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_a",
            "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + UUID.randomUUID().toString().replace("-", "") + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
        journal.register(intent); claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }
    private Attempt allocate() { return attempts.prepare(intent, claim, journal.read(intent), UUID.randomUUID()); }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void terminatedDatabaseSessionPreservesOnlyCommittedAttemptAndUnknownReceipt(boolean commit) throws Exception {
        UUID id = UUID.randomUUID(); var source = journal.read(intent);
        try (var victim = fixture.admin.getConnection()) {
            victim.setAutoCommit(false);
            int pid;
            try (var query = victim.createStatement(); var result = query.executeQuery("SELECT pg_backend_pid()")) { result.next(); pid = result.getInt(1); }
            try (var settings = victim.prepareStatement("SELECT set_config('tch.coordinator_worker', ?, true), set_config('tch.coordinator_generation', ?, true)")) {
                settings.setString(1, claim.workerId().toString()); settings.setString(2, Long.toString(claim.generation())); settings.execute();
            }
            try (var insert = victim.prepareStatement("INSERT INTO tch_recovery_probe.activation_attempt (attempt_id, operation_id, worker_id, generation, operation_revision, phase) VALUES (?, ?, ?, ?, ?, 'APPLYING')")) {
                insert.setObject(1, id); insert.setObject(2, intent.operationId()); insert.setObject(3, claim.workerId()); insert.setLong(4, claim.generation()); insert.setLong(5, source.revision()); insert.executeUpdate();
            }
            try (var receipt = victim.prepareStatement("INSERT INTO tch_recovery_probe.activation_receipt (attempt_id, completion) VALUES (?, 'UNKNOWN')")) { receipt.setObject(1, id); receipt.executeUpdate(); }
            if (commit) victim.commit();
            // Kill only this generated fixture connection, never the container/server or a developer session.
            assertThat(jdbc.queryForObject("SELECT pg_terminate_backend(?, 5000)", Boolean.class, pid)).isTrue();
        }
        var restartedStore = new DisposableRecoveryAttempts(fixture, "DISPOSABLE_TEST");
        if (!commit) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_attempt", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_receipt", Integer.class)).isZero();
            assertThat(journal.read(intent)).isEqualTo(source); return;
        }
        var original = restartedStore.read(intent, id); var receipt = restartedStore.receipt(original);
        assertThat(receipt.completion()).isEqualTo(Completion.UNKNOWN);
        assertThat(coordinator.release(claim)).isTrue(); var successor = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThrows(IllegalStateException.class, () -> reviews.park(intent, id, claim, source));
        var review = reviews.park(intent, id, successor, source);
        assertThat(review.receiptState()).isEqualTo(DisposableRecoveryReview.ReceiptState.UNKNOWN);
        assertThat(review.reviewer()).isEqualTo(successor); assertThat(review.attempt()).isEqualTo(original);
        assertThat(reviews.park(intent, id, successor, source)).isEqualTo(review);
        assertThat(new DisposableRecoveryReview(fixture, "DISPOSABLE_TEST").read(intent, id)).isEqualTo(review);
        assertThat(restartedStore.receipt(original)).isEqualTo(receipt);
        assertThat(journal.read(intent)).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.REVIEW_REQUIRED, source.revision() + 1));
        assertThrows(IllegalStateException.class, () -> restartedStore.prepare(intent, successor, source, UUID.randomUUID()));
    }
    @ParameterizedTest @ValueSource(strings = {"MISSING", "UNKNOWN", "NOT_SENT", "ACKNOWLEDGED"})
    void diagnosticReceiptStateIsPreservedWithoutClaimingCompletion(String state) {
        var attempt = allocate(); var source = journal.read(intent);
        if (!state.equals("MISSING")) attempts.record(attempt, claim, Completion.valueOf(state));
        var original = attempts.receipt(attempt); var review = reviews.park(intent, attempt.attemptId(), claim, source);
        assertThat(review.receiptState().name()).isEqualTo(state); assertThat(attempts.receipt(attempt)).isEqualTo(original);
        assertThat(journal.read(intent).phase()).isEqualTo(Phase.REVIEW_REQUIRED);
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE tch_recovery_probe.activation_review SET receipt_state = 'ACKNOWLEDGED' WHERE attempt_id = ?", attempt.attemptId()));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM tch_recovery_probe.activation_review WHERE attempt_id = ?", attempt.attemptId()));
        assertThat(coordinator.claim(intent, UUID.randomUUID())).isEmpty();
    }
    @Test void staleCheckpointCannotParkAnOperation() {
        var attempt = allocate(); var stale = journal.read(intent);
        assertThat(coordinator.checkpoint(intent, claim, stale, Phase.APPLYING)).isTrue();
        assertThrows(IllegalStateException.class, () -> reviews.park(intent, attempt.attemptId(), claim, stale));
        assertThat(reviews.read(intent, attempt.attemptId())).isNull(); assertThat(journal.read(intent).phase()).isEqualTo(Phase.APPLYING);
    }
    @ParameterizedTest @ValueSource(strings = {"tch_runtime", "tch_session_runtime", "tch_migrator"})
    void restrictedDatabaseLoginsCannotReadOrInsertRecoveryReviews(String role) {
        var login = new JdbcTemplate(fixture.login(role, "public"));
        assertThrows(DataAccessException.class, () -> login.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_review", Integer.class));
        assertThrows(DataAccessException.class, () -> login.update("INSERT INTO tch_recovery_probe.activation_review (attempt_id, reviewer_worker, reviewer_generation, source_revision) VALUES (?, ?, 1, 1)", UUID.randomUUID(), claim.workerId()));
    }
    @Test void reviewAndQuarantineCheckpointRollbackTogether() {
        var attempt = allocate(); attempts.record(attempt, claim, Completion.UNKNOWN); var source = journal.read(intent);
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(fixture.admin));
        transactions.executeWithoutResult(status -> { reviews.park(intent, attempt.attemptId(), claim, source); status.setRollbackOnly(); });
        assertThat(reviews.read(intent, attempt.attemptId())).isNull(); assertThat(journal.read(intent)).isEqualTo(source);
        assertThat(attempts.receipt(attempt).completion()).isEqualTo(Completion.UNKNOWN);
    }
    @Test void concurrentParkingProducesOneReviewAndOneCheckpointAdvance() throws Exception {
        var attempt = allocate(); var source = journal.read(intent); var ready = new CountDownLatch(2); var release = new CountDownLatch(1); var callers = Executors.newFixedThreadPool(2);
        java.util.concurrent.Callable<DisposableRecoveryReview.Review> work = () -> { ready.countDown(); if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("Review gate"); return reviews.park(intent, attempt.attemptId(), claim, source); };
        try {
            var first = callers.submit(work); var second = callers.submit(work); assertThat(ready.await(3, TimeUnit.SECONDS)).isTrue(); release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_review", Integer.class)).isEqualTo(1);
            assertThat(journal.read(intent)).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.REVIEW_REQUIRED, source.revision() + 1));
        } finally { release.countDown(); callers.shutdownNow(); assertThat(callers.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); }
    }
}
