package care.tch.beta;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.CredentialEvidenceCollector.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

class CredentialEvidenceCollectorTest {
    static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32),
        "tch_app_login_a", "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());

    class FixtureSources implements Sources {
        final List<String> calls = new ArrayList<>();
        String fault = "";
        int labelReads;
        public Labels labels(Binding binding) throws Exception {
            calls.add("labels"); labelReads++;
            if (fault.equals("unavailable-labels")) throw new Exception("fictional-private-provider-detail");
            UUID current = fault.equals("label-drift") && labelReads == 2 ? UUID.randomUUID() : intent.expectedCurrent();
            return new Labels(intent.binding(), current, intent.pendingVersion(), labelReads == 1 ? NOW.minusSeconds(10) : NOW);
        }
        public Version version(VersionRead request) {
            calls.add("version"); assertThat(request).isEqualTo(intent.pendingRead());
            var returned = fault.equals("wrong-version") ? new VersionRead(request.secretId(), UUID.randomUUID()) : request;
            var binding = fault.equals("wrong-target") ? new Binding(UUID.randomUUID(), intent.binding().database(), intent.binding().slot(), intent.binding().secretArn()) : intent.binding();
            Instant at = fault.equals("stale-version") ? NOW.minusSeconds(31) : fault.equals("future-version") ? NOW.plusSeconds(1) : NOW.minusSeconds(5);
            return new Version(binding, returned, at);
        }
        public Probe probe(Intent requested) throws Exception {
            calls.add("probe"); assertThat(requested).isEqualTo(intent);
            if (fault.equals("unavailable-db")) throw new Exception("fictional-private-provider-detail");
            return new Probe(intent.binding(), intent.pendingRead(), !fault.equals("failed-login"), NOW.minusSeconds(2));
        }
    }

    @Test void collectionBracketsPinnedReadAndFreshProbeAndKeepsOldestTimestamp() {
        var source = new FixtureSources();
        var evidence = collect(intent, source, clock).orElseThrow();
        assertThat(source.calls).containsExactly("labels", "version", "probe", "labels");
        assertThat(evidence.observedAt()).isEqualTo(NOW.minusSeconds(10));
        assertThat(evidence.returnedVersion()).isEqualTo(intent.pendingRead());
        assertThat(decide(intent, Phase.APPLYING, evidence, NOW).action()).isEqualTo(Action.RECORD_VERIFIED);
        assertThat(decide(intent, Phase.APPLYING, evidence, NOW.plusSeconds(21)).action()).isEqualTo(Action.REVIEW);
    }

    @ParameterizedTest(name = "collection rejects {0} without fabricating non-application evidence")
    @ValueSource(strings = {"unavailable-labels", "wrong-version", "wrong-target", "stale-version", "future-version", "unavailable-db", "failed-login", "label-drift"})
    void unavailableIncoherentOrStaleEvidenceCannotProduceAnObservation(String fault) {
        var source = new FixtureSources(); source.fault = fault;
        var result = collect(intent, source, clock);
        assertThat(result).isEmpty();
        assertThat(result.toString()).doesNotContain("fictional-private-provider-detail");
        if (fault.equals("wrong-version") || fault.equals("wrong-target")) assertThat(source.calls).doesNotContain("probe");
    }
}
