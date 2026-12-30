package care.tch.beta;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Read-only evidence protocol. Sources contain metadata/proof, never a password. */
final class CredentialEvidenceCollector {
    interface Sources {
        Labels labels(Binding binding) throws Exception;
        Version version(VersionRead request) throws Exception;
        Probe probe(Intent intent) throws Exception;
    }
    record Labels(Binding binding, UUID current, UUID pending, Instant observedAt) {
        @Override public String toString() { return "Labels[redacted]"; }
    }
    record Version(Binding binding, VersionRead returned, Instant observedAt) {
        @Override public String toString() { return "Version[redacted]"; }
    }
    record Probe(Binding binding, VersionRead credentialVersion, boolean verified, Instant observedAt) {
        @Override public String toString() { return "Probe[redacted]"; }
    }

    static Optional<Observation> collect(Intent intent, Sources sources, Clock clock) {
        try {
            var before = sources.labels(intent.binding());
            if (!intent.binding().equals(before.binding())) return Optional.empty();
            var version = sources.version(intent.pendingRead());
            if (!intent.binding().equals(version.binding()) || !intent.pendingRead().equals(version.returned())) return Optional.empty();
            var proof = sources.probe(intent);
            if (!intent.binding().equals(proof.binding()) || !intent.pendingRead().equals(proof.credentialVersion()) || !proof.verified()) return Optional.empty();
            var after = sources.labels(intent.binding());
            if (!intent.binding().equals(after.binding()) || !java.util.Objects.equals(before.current(), after.current())
                || !java.util.Objects.equals(before.pending(), after.pending())) return Optional.empty();
            var times = List.of(before.observedAt(), version.observedAt(), proof.observedAt(), after.observedAt());
            Instant now = clock.instant();
            if (times.stream().anyMatch(time -> time.isAfter(now) || Duration.between(time, now).compareTo(Duration.ofSeconds(30)) > 0)) return Optional.empty();
            Instant oldest = times.stream().min(Instant::compareTo).orElseThrow();
            return Optional.of(new Observation(intent.binding(), version.returned(), after.current(), after.pending(), Evidence.PINNED_LOGIN_VERIFIED, oldest));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); return Optional.empty();
        } catch (Exception failure) {
            // Unavailable/failed login never means confirmed non-application; no cause/value leaves this boundary.
            return Optional.empty();
        }
    }
}
