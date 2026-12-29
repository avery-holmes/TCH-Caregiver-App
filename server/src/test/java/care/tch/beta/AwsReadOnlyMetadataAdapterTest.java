package care.tch.beta;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.DescribeSecretRequest;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AwsReadOnlyMetadataAdapterTest {
    static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32), "tch_app_login_a",
        "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());

    @Test void sdkSerializationAndModelsComposeWithBoundedPaginationWithoutNetwork() {
        var probes = new AtomicInteger();
        try (var fixture = new OfflineSecretsManagerFixture(intent); var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            var transport = new AwsReadOnlyMetadataAdapter(intent.binding(), fixture.client, clock);
            var adapter = new CredentialMetadataAdapter(intent, transport, (request, context) -> {
                probes.incrementAndGet(); return new CredentialEvidenceCollector.Probe(intent.binding(), intent.pendingRead(), true, NOW);
            }, clock);
            var observation = CredentialEvidenceCollector.collect(intent, runner.bind(adapter, budget), clock).orElseThrow();
            assertThat(observation.returnedVersion()).isEqualTo(intent.pendingRead()); assertThat(observation.observedAt()).isEqualTo(NOW); assertThat(probes).hasValue(1);
            assertThat(fixture.requests.stream().map(OfflineSecretsManagerFixture.Request::target)).containsExactly(
                "secretsmanager.DescribeSecret", "secretsmanager.ListSecretVersionIds", "secretsmanager.ListSecretVersionIds", "secretsmanager.DescribeSecret");
            assertThat(fixture.requests.get(1).body().has("NextToken")).isFalse();
            assertThat(fixture.requests.get(2).body().get("NextToken").asText()).isEqualTo(OfflineSecretsManagerFixture.TOKEN);
            for (var request : fixture.requests) {
                assertThat(request.body().get("SecretId").asText()).isEqualTo(intent.binding().secretArn());
                if (request.target().endsWith("ListSecretVersionIds")) {
                    assertThat(request.body().get("IncludeDeprecated").asBoolean()).isTrue(); assertThat(request.body().get("MaxResults").asInt()).isEqualTo(100);
                }
            }
            assertThat(fixture.callTimeouts).hasSize(4).allSatisfy(timeout -> assertThat(timeout).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(2)));
            assertThat(fixture.attemptTimeouts).containsExactlyElementsOf(fixture.callTimeouts);
            assertThat(fixture.callTimeouts.get(2)).isLessThanOrEqualTo(fixture.callTimeouts.get(1));
        }
    }
    @ParameterizedTest(name = "SDK metadata rejects {0} without login proof")
    @ValueSource(strings = {"wrong-arn", "missing-arn", "deleted", "missing-stages", "missing-pin", "empty-last-page", "oversized-page", "throttled"})
    void providerFailureOrIncompleteMetadataCannotBecomeVerifiedEvidence(String fault) {
        var probes = new AtomicInteger();
        try (var fixture = new OfflineSecretsManagerFixture(intent); var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            fixture.fault = fault;
            var adapter = new CredentialMetadataAdapter(intent, new AwsReadOnlyMetadataAdapter(intent.binding(), fixture.client, clock), (request, context) -> {
                probes.incrementAndGet(); throw new AssertionError("Proof must not be requested");
            }, clock);
            assertThat(CredentialEvidenceCollector.collect(intent, runner.bind(adapter, budget), clock)).isEmpty(); assertThat(probes).hasValue(0);
            if (fault.equals("throttled")) assertThat(fixture.requests).hasSize(1);
        }
    }
    @Test void rejectionBeforeSdkInvocationAndSanitizedWrappedInterruption() {
        var client = mock(SecretsManagerClient.class);
        var transport = new AwsReadOnlyMetadataAdapter(intent.binding(), client, clock);
        try (var budget = Budget.defaults()) {
            assertThrows(IllegalStateException.class, () -> transport.describe(new DescribeRequest("unapproved"), budget.startCall()));
            verifyNoInteractions(client);
            when(client.describeSecret(any(DescribeSecretRequest.class))).thenThrow(SdkClientException.builder()
                .message("fictional-private-diagnostic").cause(new InterruptedException("fixture")).build());
            var failure = assertThrows(IllegalStateException.class, () -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall()));
            assertThat(failure).hasMessage("Read-only metadata unavailable").hasNoCause(); assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally { Thread.interrupted(); }
    }
}
