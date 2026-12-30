package care.tch.beta;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static care.tch.beta.DisposableActivationCoordinator.*;
import static care.tch.beta.DisposableActivationJournal.*;
import static care.tch.beta.RecoveryReconciliationContract.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecoveryReconciliationContractTest {
    static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32), "tch_app_login_a",
        "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
    final Claim owner = new Claim(intent.operationId(), UUID.randomUUID(), 1);
    private Attempt attempt(Phase phase) { return new Attempt(UUID.randomUUID(), intent, owner, new Snapshot(phase, 1), NOW.minusSeconds(3)); }
    private Collected evidence(Attempt attempt, Instant at, boolean promoted) {
        return new Collected(intent, owner, attempt.checkpoint(), new Observation(intent.binding(), intent.pendingRead(),
            promoted ? intent.pendingVersion() : intent.expectedCurrent(), intent.pendingVersion(), Evidence.PINNED_LOGIN_VERIFIED, at));
    }

    @ParameterizedTest @EnumSource(value = Phase.class, names = {"APPLYING", "PROMOTING"})
    void acknowledgedAttemptStillNeedsIndependentPostReceiptProof(Phase phase) {
        var attempt = attempt(phase); var receipt = new Receipt(attempt, Completion.ACKNOWLEDGED, NOW.minusSeconds(2));
        assertThat(reconcile(attempt, receipt, null, NOW)).isEqualTo(Resolution.COLLECT_FRESH_EVIDENCE);
        assertThat(reconcile(attempt, receipt, evidence(attempt, NOW.minusSeconds(1), phase == Phase.PROMOTING), NOW))
            .isEqualTo(phase == Phase.APPLYING ? Resolution.RECORD_VERIFIED : Resolution.RECORD_PROMOTED);
        assertThat(attempt.pinnedRead()).isEqualTo(intent.pendingRead());
        assertThat(attempt.guardedPromotion()).isEqualTo(phase == Phase.PROMOTING
            ? new Promotion(intent.binding().secretArn(), "AWSCURRENT", intent.pendingVersion(), intent.expectedCurrent()) : null);
    }
    @ParameterizedTest @EnumSource(value = Completion.class, names = {"UNKNOWN", "NOT_SENT"})
    void transportReportsNeverGrantRetryOrVerifiedCheckpoint(Completion completion) {
        var attempt = attempt(Phase.APPLYING);
        assertThat(reconcile(attempt, null, evidence(attempt, NOW, false), NOW)).isEqualTo(Resolution.COLLECT_FRESH_EVIDENCE);
        assertThat(reconcile(attempt, new Receipt(attempt, completion, NOW.minusSeconds(2)), evidence(attempt, NOW, false), NOW))
            .isEqualTo(Resolution.COLLECT_FRESH_EVIDENCE);
    }
    @ParameterizedTest(name = "recovery rejects {0}")
    @ValueSource(strings = {"attempt-id", "intent", "owner", "revision", "pre-receipt-proof", "future-proof", "labels", "unverified", "pre-attempt-receipt", "stale-receipt"})
    void correlationOwnershipCausalityAndEvidenceMustAllMatch(String fault) {
        var attempt = attempt(Phase.APPLYING); var receipt = new Receipt(attempt, Completion.ACKNOWLEDGED, NOW.minusSeconds(2));
        var fresh = evidence(attempt, NOW.minusSeconds(1), false);
        switch (fault) {
            case "attempt-id" -> receipt = new Receipt(new Attempt(UUID.randomUUID(), intent, owner, attempt.checkpoint(), attempt.preparedAt()), Completion.ACKNOWLEDGED, NOW.minusSeconds(2));
            case "intent" -> fresh = new Collected(new Intent(UUID.randomUUID(), intent.binding(), intent.expectedCurrent(), intent.pendingVersion()), owner, fresh.snapshot(), fresh.observation());
            case "owner" -> fresh = new Collected(intent, new Claim(intent.operationId(), UUID.randomUUID(), 2), fresh.snapshot(), fresh.observation());
            case "revision" -> fresh = new Collected(intent, owner, new Snapshot(Phase.APPLYING, 2), fresh.observation());
            case "pre-receipt-proof" -> fresh = evidence(attempt, NOW.minusSeconds(3), false);
            case "future-proof" -> fresh = evidence(attempt, NOW.plusSeconds(1), false);
            case "labels" -> fresh = evidence(attempt, NOW, true);
            case "unverified" -> fresh = new Collected(intent, owner, fresh.snapshot(), new Observation(intent.binding(), intent.pendingRead(), intent.expectedCurrent(), intent.pendingVersion(), Evidence.CONFIRMED_NOT_APPLIED, NOW));
            case "pre-attempt-receipt" -> receipt = new Receipt(attempt, Completion.ACKNOWLEDGED, NOW.minusSeconds(4));
            case "stale-receipt" -> receipt = new Receipt(attempt, Completion.ACKNOWLEDGED, NOW.minusSeconds(31));
            default -> throw new AssertionError();
        }
        assertThat(reconcile(attempt, receipt, fresh, NOW)).isEqualTo(Resolution.REVIEW);
    }
    @Test void onlyInFlightWriteAheadPhasesCanBeCorrelatedAndOldAttemptCannotBeReused() {
        assertThrows(IllegalStateException.class, () -> attempt(Phase.PLANNED));
        assertThrows(IllegalStateException.class, () -> attempt(Phase.VERIFIED));
        var attempt = attempt(Phase.APPLYING);
        assertThat(reconcile(attempt, new Receipt(attempt, Completion.ACKNOWLEDGED, NOW), evidence(attempt, NOW, false), NOW.plusSeconds(31)))
            .isEqualTo(Resolution.REVIEW);
    }
}
