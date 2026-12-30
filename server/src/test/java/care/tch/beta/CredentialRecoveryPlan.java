package care.tch.beta;

import java.util.Set;
import java.util.UUID;
import java.time.Duration;
import java.time.Instant;

/** Metadata-only protocol rehearsal. No SDK, secret value, SQL execution or runtime bean. */
final class CredentialRecoveryPlan {
    enum Phase { PLANNED, APPLYING, VERIFIED, PROMOTING, PROMOTED, REVIEW_REQUIRED }
    enum Evidence { CONFIRMED_NOT_APPLIED, PINNED_LOGIN_VERIFIED, UNKNOWN }
    enum Action { APPLY_PINNED, RETRY_APPLY_PINNED, RECORD_VERIFIED, PROMOTE_PINNED,
        RETRY_PROMOTION_PINNED, RECORD_PROMOTED, DONE, REVIEW }

    record Binding(UUID targetId, String database, String slot, String secretArn) {
        Binding {
            if (targetId == null || database == null || !database.matches("tch_role_probe_[a-f0-9]{32}")
                || slot == null || !Set.of("tch_app_login_a", "tch_app_login_b", "tch_session_login_a", "tch_session_login_b").contains(slot)
                || secretArn == null || !secretArn.matches("arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-[a-f0-9]{32}-ABCDEF")) throw rejected();
        }
        @Override public String toString() { return "Binding[redacted]"; }
    }
    record Intent(UUID operationId, Binding binding, UUID expectedCurrent, UUID pendingVersion) {
        Intent {
            if (operationId == null || binding == null || expectedCurrent == null || pendingVersion == null
                || expectedCurrent.equals(pendingVersion)) throw rejected();
        }
        VersionRead pendingRead() { return new VersionRead(binding.secretArn(), pendingVersion); }
        @Override public String toString() { return "Intent[redacted]"; }
    }
    // Proposed GetSecretValue request always supplies VersionId; no implicit AWSCURRENT/latest.
    record VersionRead(String secretId, UUID versionId) {
        @Override public String toString() { return "VersionRead[redacted]"; }
    }
    record Promotion(String secretId, String versionStage, UUID moveToVersionId, UUID removeFromVersionId) {
        @Override public String toString() { return "Promotion[redacted]"; }
    }
    record Observation(Binding binding, VersionRead returnedVersion, UUID currentLabel, UUID pendingLabel, Evidence evidence, Instant observedAt) {
        @Override public String toString() { return "Observation[redacted]"; }
    }
    record Decision(Action action, VersionRead read, Promotion promotion) {}

    static Decision decide(Intent intent, Phase phase, Observation observed) {
        return decide(intent, phase, observed, Instant.now());
    }
    static Decision decide(Intent intent, Phase phase, Observation observed, Instant now) {
        if (intent == null || phase == null || observed == null || !intent.binding().equals(observed.binding())
            || !intent.pendingRead().equals(observed.returnedVersion()) || observed.evidence() == null
            || now == null || observed.observedAt() == null || observed.observedAt().isAfter(now)
            || Duration.between(observed.observedAt(), now).compareTo(Duration.ofSeconds(30)) > 0) return review();
        boolean expectedLabels = intent.expectedCurrent().equals(observed.currentLabel())
            && intent.pendingVersion().equals(observed.pendingLabel());
        boolean promotedLabels = intent.pendingVersion().equals(observed.currentLabel())
            && (observed.pendingLabel() == null || intent.pendingVersion().equals(observed.pendingLabel()));
        boolean verified = observed.evidence() == Evidence.PINNED_LOGIN_VERIFIED;
        Action action = switch (phase) {
            case PLANNED -> expectedLabels && observed.evidence() == Evidence.CONFIRMED_NOT_APPLIED ? Action.APPLY_PINNED : Action.REVIEW;
            case APPLYING -> !expectedLabels ? Action.REVIEW : verified ? Action.RECORD_VERIFIED
                : observed.evidence() == Evidence.CONFIRMED_NOT_APPLIED ? Action.RETRY_APPLY_PINNED : Action.REVIEW;
            case VERIFIED -> expectedLabels && verified ? Action.PROMOTE_PINNED : Action.REVIEW;
            case PROMOTING -> !verified ? Action.REVIEW : promotedLabels ? Action.RECORD_PROMOTED
                : expectedLabels ? Action.RETRY_PROMOTION_PINNED : Action.REVIEW;
            case PROMOTED -> promotedLabels && verified ? Action.DONE : Action.REVIEW;
            case REVIEW_REQUIRED -> Action.REVIEW;
        };
        if (action == Action.REVIEW) return review();
        Promotion promotion = action == Action.PROMOTE_PINNED || action == Action.RETRY_PROMOTION_PINNED
            ? new Promotion(intent.binding().secretArn(), "AWSCURRENT", intent.pendingVersion(), intent.expectedCurrent()) : null;
        return new Decision(action, intent.pendingRead(), promotion);
    }
    private static Decision review() { return new Decision(Action.REVIEW, null, null); }
    static IllegalStateException rejected() { return new IllegalStateException("Disposable credential recovery rejected"); }
}
