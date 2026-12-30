package care.tch.beta;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static care.tch.beta.CredentialEvidenceCollector.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CoordinatorOwnershipPreparationTest {
    DatabaseRoleFixture fixture;
    DisposableActivationJournal journal;
    DisposableActivationCoordinator coordinator;
    Intent intent;
    JdbcTemplate jdbc;
    final MutableClock clock = new MutableClock();
    static final class MutableClock extends Clock {
        Instant now = Instant.now();
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
    }

    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); fixture.bindLoginSlots();
        DatabaseRoleFixture.runProposal(fixture.admin, "credential-recovery-journal.proposal.sql", "DISPOSABLE_TEST");
        DatabaseRoleFixture.runProposal(fixture.admin, "coordinator-ownership.proposal.sql", "DISPOSABLE_TEST");
        jdbc = new JdbcTemplate(fixture.admin);
        journal = new DisposableActivationJournal(fixture, "DISPOSABLE_TEST");
        coordinator = reopened();
        intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_a",
            "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + UUID.randomUUID().toString().replace("-", "") + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
        journal.register(intent);
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    @Test void concurrentWorkersGetExactlyOneClaim() throws Exception {
        var ready = new CountDownLatch(2); var go = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Boolean> work = () -> {
                ready.countDown(); if (!go.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Rehearsal gate timed out");
                return reopened().claim(intent, UUID.randomUUID()).isPresent();
            };
            var one = pool.submit(work); var two = pool.submit(work);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue(); go.countDown();
            assertThat(java.util.List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        } finally { go.countDown(); pool.shutdownNow(); assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue(); }
    }

    @Test void takeoverIncrementsGenerationAndStaleWorkerCannotRenewReleaseOrWrite() throws Exception {
        UUID worker = UUID.randomUUID();
        var old = coordinator.claim(intent, worker).orElseThrow();
        assertThat(coordinator.renew(old)).isTrue();
        assertThat(reopened().claim(intent, UUID.randomUUID())).isEmpty();
        expire();
        // Reusing the same worker identity still requires a new generation.
        var replacement = reopened().claim(intent, worker).orElseThrow();
        assertThat(replacement.generation()).isEqualTo(old.generation() + 1);
        assertThat(coordinator.renew(old)).isFalse(); assertThat(coordinator.release(old)).isFalse();
        assertRejected(() -> coordinator.checkpoint(intent, old, journal.read(intent), Phase.APPLYING));
        try (var connection = fixture.admin.getConnection()) {
            connection.setAutoCommit(false);
            try (var context = connection.prepareStatement("SELECT set_config('tch.coordinator_worker', ?, true), set_config('tch.coordinator_generation', ?, true)")) {
                context.setString(1, old.workerId().toString()); context.setString(2, Long.toString(old.generation())); context.execute();
            }
            try (var update = connection.prepareStatement("UPDATE tch_recovery_probe.activation_operation SET phase = 'APPLYING', revision = revision + 1 WHERE operation_id = ?")) {
                update.setObject(1, intent.operationId()); assertThrows(java.sql.SQLException.class, update::executeUpdate);
            } finally { connection.rollback(); }
        }
        assertThat(coordinator.checkpoint(intent, replacement, journal.read(intent), Phase.APPLYING)).isTrue();
        assertThat(coordinator.release(replacement)).isTrue();
        assertThat(coordinator.renew(replacement)).isFalse();
    }

    @Test void databaseRejectsLegacyUnclaimedAndExpiredUpdates() {
        assertRejected(() -> journal.advance(intent, journal.read(intent), Phase.APPLYING));
        var claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        expire();
        assertRejected(() -> coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING));
        assertThat(journal.read(intent).phase()).isEqualTo(Phase.PLANNED);
    }

    @Test void freshPinnedDatabaseProbeAllowsVerifiedCheckpointButEvidenceCannotBeReusedLater() throws Exception {
        var claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot())) {
            activation.commit();
            var source = new FixtureSources(activation);
            var collected = coordinator.collect(intent, claim, source).orElseThrow();
            assertThat(source.probes).isEqualTo(1);
            assertThat(coordinator.decision(collected).action()).isEqualTo(Action.RECORD_VERIFIED);
            assertThat(coordinator.recordVerifiedOutcome(collected)).isTrue();
            assertRejected(() -> coordinator.decision(collected)); // phase/revision changed
            var fresh = coordinator.collect(intent, claim, source).orElseThrow();
            clock.now = clock.now.plusSeconds(31); // evidence clock, not the authoritative DB lease clock
            assertThat(coordinator.decision(fresh).action()).isEqualTo(Action.REVIEW);
            assertRejected(() -> coordinator.recordVerifiedOutcome(fresh));
            assertThat(journal.read(intent).phase()).isEqualTo(Phase.VERIFIED);
        }
    }

    @Test void claimLostDuringReadOnlyProbeDiscardsTheCollectedEvidence() throws Exception {
        var claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot())) {
            activation.commit();
            var source = new FixtureSources(activation);
            source.afterProbe = () -> { expire(); assertThat(reopened().claim(intent, UUID.randomUUID())).isPresent(); };
            assertRejected(() -> coordinator.collect(intent, claim, source));
            assertThat(journal.read(intent).phase()).isEqualTo(Phase.APPLYING);
        }
    }

    @Test void evidenceCollectedByPreviousOwnerCannotAdvanceAfterTakeover() throws Exception {
        var old = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, old, journal.read(intent), Phase.APPLYING)).isTrue();
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot())) {
            activation.commit(); var source = new FixtureSources(activation);
            var oldEvidence = coordinator.collect(intent, old, source).orElseThrow();
            expire(); var replacement = reopened().claim(intent, UUID.randomUUID()).orElseThrow();
            assertRejected(() -> coordinator.recordVerifiedOutcome(oldEvidence));
            var recollected = reopened().collect(intent, replacement, source).orElseThrow();
            assertThat(coordinator.recordVerifiedOutcome(recollected)).isTrue();
            assertThat(source.probes).isEqualTo(2);
        }
    }

    @Test void applicationAndSessionCredentialsCannotReadClaims() throws Exception {
        coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        for (String slot : new String[]{"tch_app_login_b", "tch_session_login_b"}) {
            var source = fixture.activateTestSlot(slot, slot.startsWith("tch_session") ? "tch_sessions" : "public");
            DatabaseRolePreparationTest.denied(source, "SELECT * FROM tch_recovery_probe.coordinator_claim");
        }
    }

    @Test void newProbeRejectsPermissionDriftInsteadOfReusingAnEarlierConnection() throws Exception {
        var claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot())) {
            activation.commit(); var source = new FixtureSources(activation);
            assertThat(coordinator.collect(intent, claim, source)).isPresent();
            new JdbcTemplate(DatabaseRoleFixture.owner(fixture.admin)).execute("GRANT USAGE ON SCHEMA tch_sessions TO tch_app_login_a");
            assertThat(coordinator.collect(intent, claim, source)).isEmpty();
            assertThat(source.probes).isEqualTo(2);
            assertThat(journal.read(intent).phase()).isEqualTo(Phase.APPLYING);
        }
    }

    class FixtureSources implements Sources {
        final DisposableCredentialProbe proof;
        int probes;
        Runnable afterProbe = () -> {};
        FixtureSources(DisposableCredentialActivation activation) {
            proof = new DisposableCredentialProbe(fixture, intent, java.util.Map.of(intent.pendingRead(), activation), clock);
        }
        public Labels labels(Binding binding) { return new Labels(intent.binding(), intent.expectedCurrent(), intent.pendingVersion(), clock.instant()); }
        public Version version(VersionRead request) {
            assertThat(request).isEqualTo(intent.pendingRead()); return new Version(intent.binding(), request, clock.instant());
        }
        public Probe probe(Intent request) throws Exception {
            assertThat(request).isEqualTo(intent); probes++;
            var result = proof.probe(request);
            afterProbe.run();
            return result;
        }
    }
    private DisposableActivationCoordinator reopened() { return new DisposableActivationCoordinator(fixture, "DISPOSABLE_TEST", clock); }
    private void expire() { jdbc.update("UPDATE tch_recovery_probe.coordinator_claim SET lease_until = clock_timestamp() - interval '1 second' WHERE operation_id = ?", intent.operationId()); }
    private void assertRejected(org.junit.jupiter.api.function.Executable work) {
        var failure = assertThrows(IllegalStateException.class, work);
        assertThat(failure.getMessage()).isEqualTo("Disposable credential recovery rejected"); assertThat(failure.getCause()).isNull();
    }
}
