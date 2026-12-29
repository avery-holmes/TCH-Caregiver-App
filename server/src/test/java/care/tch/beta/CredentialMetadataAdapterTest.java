package care.tch.beta;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

class CredentialMetadataAdapterTest {
    static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32), "tch_app_login_a",
        "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
    class FixtureTransport implements Transport {
        String fault = "";
        final List<String> calls = new ArrayList<>();
        public Description describe(DescribeRequest request, CallContext context) {
            calls.add("describe"); assertThat(request.secretId()).isEqualTo(intent.binding().secretArn()); context.check();
            var stages = fault.equals("ambiguous-current")
                ? Map.of(intent.expectedCurrent().toString(), List.of("AWSCURRENT"), intent.pendingVersion().toString(), List.of("AWSCURRENT", "AWSPENDING"))
                : fault.equals("missing-current") ? Map.of(intent.pendingVersion().toString(), List.of("AWSPENDING"))
                : Map.of(intent.expectedCurrent().toString(), List.of("AWSCURRENT"), intent.pendingVersion().toString(), List.of("AWSPENDING"));
            Instant at = fault.equals("stale-metadata") ? NOW.minusSeconds(31) : fault.equals("future-metadata") ? NOW.plusSeconds(1) : NOW.minusSeconds(10);
            return new Description(fault.equals("wrong-arn") ? "untrusted-metadata-arn" : intent.binding().secretArn(), fault.equals("deleted") ? NOW.plusSeconds(100) : null, stages, at);
        }
        public VersionPage listVersions(ListRequest request, CallContext context) {
            calls.add("list"); assertThat(request.secretId()).isEqualTo(intent.binding().secretArn()); assertThat(request.includeDeprecated()).isTrue();
            assertThat(request.maxResults()).isEqualTo(100); if (!fault.equals("nonadvancing-page")) assertThat(request.nextToken()).isNull(); assertThat(context.remaining()).isPositive();
            var versions = fault.equals("nonadvancing-page") && request.nextToken() != null ? List.<String>of()
                : fault.equals("version-without-value") ? List.of(intent.expectedCurrent().toString())
                : fault.equals("duplicate-versions") ? List.of(intent.pendingVersion().toString(), intent.pendingVersion().toString())
                : List.of(intent.expectedCurrent().toString(), intent.pendingVersion().toString());
            return new VersionPage(intent.binding().secretArn(), versions, fault.equals("nonadvancing-page") ? "fictional-private-next-token" : null, NOW.minusSeconds(5));
        }
    }
    private CredentialMetadataAdapter adapter(FixtureTransport transport) {
        return new CredentialMetadataAdapter(intent, transport, (requested, context) -> {
            transport.calls.add("probe"); assertThat(requested).isEqualTo(intent);
            return new CredentialEvidenceCollector.Probe(intent.binding(), intent.pendingRead(), true, NOW.minusSeconds(2));
        }, clock);
    }
    @Test void readOnlyMetadataContractsKeepPinsAndOldestProviderTime() {
        var transport = new FixtureTransport();
        try (var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            var result = CredentialEvidenceCollector.collect(intent, runner.bind(adapter(transport), budget), clock).orElseThrow();
            assertThat(result.returnedVersion()).isEqualTo(intent.pendingRead()); assertThat(result.observedAt()).isEqualTo(NOW.minusSeconds(10));
            assertThat(transport.calls).containsExactly("describe", "list", "probe", "describe");
            assertThat(decide(intent, Phase.APPLYING, result, NOW).action()).isEqualTo(Action.RECORD_VERIFIED);
        }
    }
    @ParameterizedTest(name = "metadata contract rejects {0}")
    @ValueSource(strings = {"wrong-arn", "deleted", "ambiguous-current", "missing-current", "version-without-value", "nonadvancing-page", "duplicate-versions", "stale-metadata", "future-metadata"})
    void incompleteOrMismatchedMetadataCannotProduceLoginEvidence(String fault) {
        var transport = new FixtureTransport(); transport.fault = fault;
        try (var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            assertThat(CredentialEvidenceCollector.collect(intent, runner.bind(adapter(transport), budget), clock)).isEmpty();
            assertThat(transport.calls).doesNotContain("probe");
        }
    }
}
