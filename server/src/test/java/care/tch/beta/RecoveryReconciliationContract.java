package care.tch.beta;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static care.tch.beta.DisposableActivationCoordinator.*;
import static care.tch.beta.DisposableActivationJournal.*;

/** Pure recovery proposal; contains no dispatcher, retry, credentials or journal writer. */
final class RecoveryReconciliationContract {
    enum Completion { ACKNOWLEDGED, NOT_SENT, UNKNOWN }
    enum Resolution { COLLECT_FRESH_EVIDENCE, RECORD_VERIFIED, RECORD_PROMOTED, REVIEW }

    // Correlation metadata only. Constructing this is never permission to perform an external action.
    record Attempt(UUID attemptId, Intent intent, Claim owner, Snapshot checkpoint, Instant preparedAt) {
        Attempt {
            if (attemptId == null || intent == null || owner == null || checkpoint == null || preparedAt == null
                || !intent.operationId().equals(owner.operationId()) || owner.workerId() == null || owner.generation() < 1
                || checkpoint.revision() < 0 || checkpoint.phase() != Phase.APPLYING && checkpoint.phase() != Phase.PROMOTING) throw rejected();
        }
        VersionRead pinnedRead() { return intent.pendingRead(); }
        Promotion guardedPromotion() { return checkpoint.phase() == Phase.PROMOTING
            ? new Promotion(intent.binding().secretArn(), "AWSCURRENT", intent.pendingVersion(), intent.expectedCurrent()) : null; }
        @Override public String toString() { return "Attempt[redacted]"; }
    }
    record Receipt(Attempt attempt, Completion completion, Instant receivedAt) {
        @Override public String toString() { return "Receipt[redacted]"; }
    }

    static Resolution reconcile(Attempt expected, Receipt receipt, Collected fresh, Instant now) {
        if (expected == null || now == null || !recent(expected.preparedAt(), now)) return Resolution.REVIEW;
        if (receipt == null) return Resolution.COLLECT_FRESH_EVIDENCE;
        if (!expected.equals(receipt.attempt()) || receipt.completion() == null || !recent(receipt.receivedAt(), now)
            || receipt.receivedAt().isBefore(expected.preparedAt())) return Resolution.REVIEW;
        // An ambiguous call can still be running. Read observations alone do not fence that call.
        // NOT_SENT is also only a transport report: it does not prove the database was never changed.
        if (receipt.completion() != Completion.ACKNOWLEDGED || fresh == null) return Resolution.COLLECT_FRESH_EVIDENCE;
        if (!expected.intent().equals(fresh.intent()) || !expected.owner().equals(fresh.claim())
            || !expected.checkpoint().equals(fresh.snapshot()) || fresh.observation() == null
            || fresh.observation().observedAt() == null || fresh.observation().observedAt().isBefore(receipt.receivedAt())) return Resolution.REVIEW;
        // ACK alone proves neither login nor label state; use independently collected post-receipt evidence.
        return switch (decide(fresh.intent(), fresh.snapshot().phase(), fresh.observation(), now).action()) {
            case RECORD_VERIFIED -> Resolution.RECORD_VERIFIED;
            case RECORD_PROMOTED -> Resolution.RECORD_PROMOTED;
            default -> Resolution.REVIEW;
        };
    }
    private static boolean recent(Instant measured, Instant now) {
        return measured != null && !measured.isAfter(now) && Duration.between(measured, now).compareTo(Duration.ofSeconds(30)) <= 0;
    }
    private RecoveryReconciliationContract() { }
}
