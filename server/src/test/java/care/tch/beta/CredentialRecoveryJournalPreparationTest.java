package care.tch.beta;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialRecoveryJournalPreparationTest {
    DatabaseRoleFixture fixture;
    DisposableActivationJournal journal;
    Intent intent;
    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); fixture.bindLoginSlots();
        DatabaseRoleFixture.runProposal(fixture.admin, "credential-recovery-journal.proposal.sql", "DISPOSABLE_TEST");
        journal = reopened();
        intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_a",
            "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + UUID.randomUUID().toString().replace("-", "") + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    @Test void sameIntentResumesItsDurableCheckpointWithoutResettingProgress() {
        var planned = journal.register(intent);
        assertThat(journal.advance(intent, planned, Phase.APPLYING)).isTrue();
        var resumed = reopened().register(intent);
        assertThat(resumed).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.APPLYING, 1));
        assertThat(journal.advance(intent, planned, Phase.APPLYING)).isFalse();
        assertThat(journal.read(intent)).isEqualTo(resumed);
    }

    @ParameterizedTest(name = "operation ID cannot be rebound to changed {0}")
    @ValueSource(strings = {"expected-current", "pending-version", "binding"})
    void operationIdCannotBeReusedWithChangedIntent(String changed) {
        var before = journal.register(intent);
        var binding = changed.equals("binding") ? new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_b", intent.binding().secretArn()) : intent.binding();
        var conflict = new Intent(intent.operationId(), binding, changed.equals("expected-current") ? UUID.randomUUID() : intent.expectedCurrent(),
            changed.equals("pending-version") ? UUID.randomUUID() : intent.pendingVersion());
        assertRejected(() -> journal.register(conflict));
        assertThat(journal.read(intent)).isEqualTo(before);
    }

    @Test void unresolvedIntentBlocksAnotherOperationOnEitherItsSecretOrItsSlot() {
        var planned = journal.register(intent);
        assertThat(journal.advance(intent, planned, Phase.REVIEW_REQUIRED)).isTrue();
        var sameSecret = new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_b", intent.binding().secretArn());
        // A different, syntactically valid synthetic ARN cannot bypass the slot constraint.
        var sameSlot = new Binding(UUID.randomUUID(), fixture.database, intent.binding().slot(),
            "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + UUID.randomUUID().toString().replace("-", "") + "-ABCDEF");
        for (Binding binding : new Binding[]{sameSecret, sameSlot}) {
            var another = new Intent(UUID.randomUUID(), binding, UUID.randomUUID(), UUID.randomUUID());
            assertRejected(() -> journal.register(another));
        }
        assertThat(journal.read(intent).phase()).isEqualTo(Phase.REVIEW_REQUIRED);
    }

    @Test void databaseRejectsSkippedPhasesAndBindingEditsEvenOutsideTheAdapter() {
        var planned = journal.register(intent);
        assertRejected(() -> journal.advance(intent, planned, Phase.PROMOTED));
        var jdbc = new JdbcTemplate(fixture.admin);
        assertThrows(RuntimeException.class, () -> jdbc.update("UPDATE tch_recovery_probe.activation_operation SET pending_version = ?, revision = revision + 1 WHERE operation_id = ?", UUID.randomUUID(), intent.operationId()));
        assertThat(journal.read(intent)).isEqualTo(planned);
    }

    @Test void concurrentCompareAndSetAllowsOnlyOneWorkerToClaimTheCheckpoint() throws Exception {
        var planned = journal.register(intent);
        var ready = new CountDownLatch(2); var go = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Boolean> work = () -> {
                var worker = reopened(); ready.countDown();
                if (!go.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Rehearsal gate timed out");
                return worker.advance(intent, planned, Phase.APPLYING);
            };
            var first = pool.submit(work); var second = pool.submit(work);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue(); go.countDown();
            assertThat(java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
            assertThat(journal.read(intent)).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.APPLYING, 1));
        } finally {
            go.countDown(); pool.shutdownNow(); assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test void lostDatabaseAndPromotionAcknowledgmentsReconcileWithoutReapplyingThePassword() throws Exception {
        var state = journal.register(intent);
        assertThat(journal.advance(intent, state, Phase.APPLYING)).isTrue(); // write-ahead checkpoint
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot())) {
            // Fixture binds one generated credential to one synthetic immutable version.
            // This map survives recreated coordinators; it is not a Secrets Manager emulator.
            var versionFixture = java.util.Map.of(intent.pendingRead(), activation);
            activation.commit(); // simulate losing the acknowledgment before recording VERIFIED
            var restarted = reopened();
            var evidence = freshObservation(versionFixture, intent.expectedCurrent(), intent.pendingVersion());
            assertThat(decide(intent, restarted.read(intent).phase(), evidence).action()).isEqualTo(Action.RECORD_VERIFIED);
            assertThat(restarted.advance(intent, restarted.read(intent), Phase.VERIFIED)).isTrue();
            var promote = decide(intent, Phase.VERIFIED, evidence).promotion();
            assertThat(promote).isEqualTo(new Promotion(intent.binding().secretArn(), "AWSCURRENT", intent.pendingVersion(), intent.expectedCurrent()));
            assertThat(restarted.advance(intent, restarted.read(intent), Phase.PROMOTING)).isTrue();
            // In-memory label observation models successful AWS promotion with a lost response;
            // there is no AWS client/call or claim of cloud persistence in this fixture.
            var promoted = freshObservation(versionFixture, intent.pendingVersion(), null);
            var recovery = decide(intent, reopened().read(intent).phase(), promoted);
            assertThat(recovery.action()).isEqualTo(Action.RECORD_PROMOTED); assertThat(recovery.promotion()).isNull();
            assertThat(restarted.advance(intent, restarted.read(intent), Phase.PROMOTED)).isTrue();
            assertThat(decide(intent, reopened().read(intent).phase(), promoted).action()).isEqualTo(Action.DONE);
            assertThat(reopened().read(intent).revision()).isEqualTo(4);
            try (var stillValid = versionFixture.get(intent.pendingRead()).connect()) { assertThat(stillValid.isValid(2)).isTrue(); }
        }
    }

    @Test void applicationAndSessionLoginsCannotReadTheRecoveryJournal() throws Exception {
        journal.register(intent);
        for (String slot : new String[]{"tch_app_login_b", "tch_session_login_b"}) {
            var runtime = fixture.activateTestSlot(slot, slot.startsWith("tch_session") ? "tch_sessions" : "public");
            DatabaseRolePreparationTest.denied(runtime, "SELECT * FROM tch_recovery_probe.activation_operation");
        }
    }

    private DisposableActivationJournal reopened() { return new DisposableActivationJournal(fixture, "DISPOSABLE_TEST"); }
    private Observation freshObservation(java.util.Map<VersionRead, DisposableCredentialActivation> versions, UUID current, UUID pending) throws Exception {
        var pinned = versions.get(intent.pendingRead()); assertThat(pinned).isNotNull();
        try (var fresh = pinned.connect(); var statement = fresh.createStatement(); var result = statement.executeQuery("SELECT current_user, count(*) FROM caregiver_account")) {
            assertThat(result.next()).isTrue(); assertThat(result.getString(1)).isEqualTo(intent.binding().slot()); assertThat(result.getInt(2)).isZero();
        }
        return new Observation(intent.binding(), intent.pendingRead(), current, pending, Evidence.PINNED_LOGIN_VERIFIED, java.time.Instant.now());
    }
    private void assertRejected(org.junit.jupiter.api.function.Executable action) {
        var failure = assertThrows(IllegalStateException.class, action);
        assertThat(failure.getMessage()).isEqualTo("Disposable credential recovery rejected");
        assertThat(failure.getCause()).isNull(); assertThat(failure.getSuppressed()).isEmpty();
    }
}
