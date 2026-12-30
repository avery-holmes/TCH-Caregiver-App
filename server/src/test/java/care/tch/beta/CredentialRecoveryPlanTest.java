package care.tch.beta;

import java.util.UUID;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialRecoveryPlanTest {
    static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32),
        "tch_app_login_a", "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());

    @ParameterizedTest(name = "{0} / {1} / {2} -> {3}")
    @CsvSource({
        "PLANNED, CONFIRMED_NOT_APPLIED, ORIGINAL, APPLY_PINNED",
        "APPLYING, PINNED_LOGIN_VERIFIED, ORIGINAL, RECORD_VERIFIED",
        "APPLYING, CONFIRMED_NOT_APPLIED, ORIGINAL, RETRY_APPLY_PINNED",
        "APPLYING, UNKNOWN, ORIGINAL, REVIEW",
        "VERIFIED, PINNED_LOGIN_VERIFIED, ORIGINAL, PROMOTE_PINNED",
        "PROMOTING, PINNED_LOGIN_VERIFIED, ORIGINAL, RETRY_PROMOTION_PINNED",
        "PROMOTING, PINNED_LOGIN_VERIFIED, PROMOTED, RECORD_PROMOTED",
        "PROMOTED, PINNED_LOGIN_VERIFIED, PROMOTED, DONE",
        "VERIFIED, PINNED_LOGIN_VERIFIED, DRIFT, REVIEW",
        "VERIFIED, UNKNOWN, ORIGINAL, REVIEW",
        "PLANNED, PINNED_LOGIN_VERIFIED, ORIGINAL, REVIEW",
        "REVIEW_REQUIRED, PINNED_LOGIN_VERIFIED, ORIGINAL, REVIEW"
    })
    void recoveryUsesFreshEvidenceAndNeverInfersSuccessFromTimeout(Phase phase, Evidence evidence, String labels, Action expected) {
        UUID current = labels.equals("PROMOTED") ? intent.pendingVersion() : labels.equals("DRIFT") ? UUID.randomUUID() : intent.expectedCurrent();
        UUID pending = labels.equals("PROMOTED") ? null : intent.pendingVersion();
        var observed = new Observation(intent.binding(), intent.pendingRead(), current, pending, evidence, NOW);
        var decision = decide(intent, phase, observed, NOW);
        assertThat(decision.action()).isEqualTo(expected);
        if (expected == Action.REVIEW) { assertThat(decision.read()).isNull(); assertThat(decision.promotion()).isNull(); }
        else assertThat(decision.read()).isEqualTo(new VersionRead(intent.binding().secretArn(), intent.pendingVersion()));
        if (expected == Action.PROMOTE_PINNED || expected == Action.RETRY_PROMOTION_PINNED) {
            assertThat(decision.promotion()).isEqualTo(new Promotion(intent.binding().secretArn(), "AWSCURRENT", intent.pendingVersion(), intent.expectedCurrent()));
        } else assertThat(decision.promotion()).isNull();
    }

    @ParameterizedTest(name = "reject changed {0} before any recovery action")
    @ValueSource(strings = {"target", "returned-version", "pending-label"})
    void metadataDriftNeverSubstitutesLatestOrAnotherTarget(String changed) {
        var binding = changed.equals("target") ? new Binding(UUID.randomUUID(), intent.binding().database(), intent.binding().slot(), intent.binding().secretArn()) : intent.binding();
        var returned = changed.equals("returned-version") ? new VersionRead(intent.binding().secretArn(), UUID.randomUUID()) : intent.pendingRead();
        var pending = changed.equals("pending-label") ? UUID.randomUUID() : intent.pendingVersion();
        var decision = decide(intent, Phase.VERIFIED, new Observation(binding, returned, intent.expectedCurrent(), pending, Evidence.PINNED_LOGIN_VERIFIED, NOW), NOW);
        assertThat(decision.action()).isEqualTo(Action.REVIEW); assertThat(decision.read()).isNull(); assertThat(decision.promotion()).isNull();
    }

    @Test void rehearsalRejectsHostedBindingsAndDiagnosticsContainNoIntentValues() {
        var failure = assertThrows(IllegalStateException.class, () -> new Binding(UUID.randomUUID(), "hosted_beta", "tch_app_login_a", intent.binding().secretArn()));
        assertThat(failure.getMessage()).isEqualTo("Disposable credential recovery rejected"); assertThat(failure.getCause()).isNull();
        assertThat(intent.toString()).isEqualTo("Intent[redacted]");
        assertThat(intent.binding().toString()).isEqualTo("Binding[redacted]");
        assertThat(intent.pendingRead().toString()).isEqualTo("VersionRead[redacted]");
    }

    @ParameterizedTest(name = "reject evidence aged {0} seconds")
    @ValueSource(ints = {-1, 31})
    void staleOrFutureDatedEvidenceCannotAuthorizePromotion(int age) {
        var observed = new Observation(intent.binding(), intent.pendingRead(), intent.expectedCurrent(), intent.pendingVersion(), Evidence.PINNED_LOGIN_VERIFIED, NOW.minusSeconds(age));
        var decision = decide(intent, Phase.VERIFIED, observed, NOW);
        assertThat(decision.action()).isEqualTo(Action.REVIEW); assertThat(decision.promotion()).isNull();
    }
}
