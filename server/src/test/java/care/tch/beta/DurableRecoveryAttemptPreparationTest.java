package care.tch.beta;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

class DurableRecoveryAttemptPreparationTest {
    DatabaseRoleFixture fixture;
    DisposableActivationJournal journal;
    DisposableActivationCoordinator coordinator;
    DisposableRecoveryAttempts attempts;
    JdbcTemplate jdbc;
    Intent intent; Claim claim;
    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); fixture.bindLoginSlots();
        for (var script : java.util.List.of("credential-recovery-journal.proposal.sql", "coordinator-ownership.proposal.sql", "recovery-attempts.proposal.sql")) {
            DatabaseRoleFixture.runProposal(fixture.admin, script, "DISPOSABLE_TEST");
        }
        jdbc = new JdbcTemplate(fixture.admin); journal = new DisposableActivationJournal(fixture, "DISPOSABLE_TEST");
        coordinator = new DisposableActivationCoordinator(fixture, "DISPOSABLE_TEST", Clock.systemUTC());
        attempts = new DisposableRecoveryAttempts(fixture, "DISPOSABLE_TEST");
        intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_a",
            "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + UUID.randomUUID().toString().replace("-", "") + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
        journal.register(intent); claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }
    private Attempt allocate() { return attempts.prepare(intent, claim, journal.read(intent), UUID.randomUUID()); }

    @Test void metadataAndReceiptSurviveStoreReconstructionWithoutAdvancingJournal() {
        var checkpoint = journal.read(intent); var attempt = allocate();
        var reconstructed = new DisposableRecoveryAttempts(fixture, "DISPOSABLE_TEST");
        assertThat(reconstructed.read(intent, attempt.attemptId())).isEqualTo(attempt); assertThat(reconstructed.receipt(attempt)).isNull();
        var receipt = reconstructed.record(attempt, claim, Completion.ACKNOWLEDGED);
        assertThat(attempts.receipt(attempt)).isEqualTo(receipt); assertThat(receipt.receivedAt()).isAfterOrEqualTo(attempt.preparedAt());
        assertThat(journal.read(intent)).isEqualTo(checkpoint);
        assertThat(reconcile(attempt, receipt, null, Clock.systemUTC().instant())).isEqualTo(Resolution.COLLECT_FRESH_EVIDENCE);
    }
    @Test void unknownReceiptIsImmutableAndRevisionBumpCannotAllocateAnotherApply() {
        var attempt = allocate(); attempts.record(attempt, claim, Completion.UNKNOWN);
        assertThrows(IllegalStateException.class, () -> attempts.record(attempt, claim, Completion.ACKNOWLEDGED));
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE tch_recovery_probe.activation_receipt SET completion = 'ACKNOWLEDGED' WHERE attempt_id = ?", attempt.attemptId()));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM tch_recovery_probe.activation_attempt WHERE attempt_id = ?", attempt.attemptId()));
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
        assertThrows(IllegalStateException.class, this::allocate);
        assertThat(attempts.receipt(attempt).completion()).isEqualTo(Completion.UNKNOWN);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_attempt", Integer.class)).isEqualTo(1);
    }
    @Test void replacementOwnerCannotRewriteOrRepeatTheOldAttempt() {
        var attempt = allocate(); assertThat(coordinator.release(claim)).isTrue();
        var replacement = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThrows(IllegalStateException.class, () -> attempts.record(attempt, claim, Completion.ACKNOWLEDGED));
        assertThrows(IllegalStateException.class, () -> attempts.record(attempt, replacement, Completion.ACKNOWLEDGED));
        assertThrows(IllegalStateException.class, () -> attempts.prepare(intent, replacement, journal.read(intent), UUID.randomUUID()));
        assertThat(attempts.read(intent, attempt.attemptId())).isEqualTo(attempt); assertThat(attempts.receipt(attempt)).isNull();
    }
    @ParameterizedTest @EnumSource(Completion.class)
    void laterPromotionCannotBypassUnsettledApplyReceipt(Completion completion) {
        var attempt = allocate(); attempts.record(attempt, claim, completion);
        // Low-level fixture phase preparation executes no action or proof; this tests the extra DB guard.
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.VERIFIED)).isTrue();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.PROMOTING)).isTrue();
        if (completion == Completion.ACKNOWLEDGED) assertThat(allocate().checkpoint().phase()).isEqualTo(Phase.PROMOTING);
        else assertThrows(IllegalStateException.class, this::allocate);
    }
    @ParameterizedTest @ValueSource(strings = {"tch_runtime", "tch_session_runtime", "tch_migrator"})
    void applicationSessionAndMigratorIdentitiesCannotReadOrWriteAttemptMetadata(String role) {
        var login = new JdbcTemplate(fixture.login(role, "public"));
        assertThrows(DataAccessException.class, () -> login.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_attempt", Integer.class));
        assertThrows(DataAccessException.class, () -> login.update("INSERT INTO tch_recovery_probe.activation_receipt (attempt_id, completion) VALUES (?, 'UNKNOWN')", UUID.randomUUID()));
    }
    @Test void outerTransactionRollbackRemovesBothRowsAndKeepsCheckpoint() {
        var checkpoint = journal.read(intent); var transactions = new TransactionTemplate(new DataSourceTransactionManager(fixture.admin));
        transactions.executeWithoutResult(status -> { var attempt = allocate(); attempts.record(attempt, claim, Completion.NOT_SENT); status.setRollbackOnly(); });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_attempt", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_receipt", Integer.class)).isZero();
        assertThat(journal.read(intent)).isEqualTo(checkpoint);
    }
    @Test void concurrentPreparationCommitsOnlyOneAttempt() throws Exception {
        var callers = Executors.newFixedThreadPool(2); var ready = new CountDownLatch(2); var release = new CountDownLatch(1);
        java.util.concurrent.Callable<Boolean> contender = () -> {
            ready.countDown(); if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("Preparation gate");
            try { allocate(); return true; } catch (IllegalStateException duplicate) { return false; }
        };
        try {
            var first = callers.submit(contender); var second = callers.submit(contender);
            assertThat(ready.await(3, TimeUnit.SECONDS)).isTrue(); release.countDown();
            assertThat(java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_recovery_probe.activation_attempt", Integer.class)).isEqualTo(1);
        } finally { release.countDown(); callers.shutdownNow(); assertThat(callers.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); }
    }
}
