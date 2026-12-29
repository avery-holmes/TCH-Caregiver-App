package care.tch.beta;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

class ProviderBoundaryPreparationTest {
    DatabaseRoleFixture fixture;
    DisposableActivationJournal journal;
    DisposableActivationCoordinator coordinator;
    DisposableActivationCoordinator.Claim claim;
    Intent intent;
    final Clock clock = Clock.systemUTC();
    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); fixture.migrateV2(); fixture.bindLoginSlots();
        DatabaseRoleFixture.runProposal(fixture.admin, "credential-recovery-journal.proposal.sql", "DISPOSABLE_TEST");
        DatabaseRoleFixture.runProposal(fixture.admin, "coordinator-ownership.proposal.sql", "DISPOSABLE_TEST");
        journal = new DisposableActivationJournal(fixture, "DISPOSABLE_TEST");
        coordinator = new DisposableActivationCoordinator(fixture, "DISPOSABLE_TEST", clock);
        intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), fixture.database, "tch_app_login_a",
            "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + UUID.randomUUID().toString().replace("-", "") + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
        journal.register(intent); claim = coordinator.claim(intent, UUID.randomUUID()).orElseThrow();
        assertThat(coordinator.checkpoint(intent, claim, journal.read(intent), Phase.APPLYING)).isTrue();
    }
    @AfterEach void clean() { if (fixture != null) fixture.close(); }

    class FixtureTransport implements Transport {
        final AtomicInteger descriptions = new AtomicInteger();
        public Description describe(DescribeRequest request, CallContext context) {
            context.check(); descriptions.incrementAndGet(); assertThat(request.secretId()).isEqualTo(intent.binding().secretArn());
            return new Description(intent.binding().secretArn(), null, Map.of(intent.expectedCurrent().toString(), List.of("AWSCURRENT"), intent.pendingVersion().toString(), List.of("AWSPENDING")), clock.instant());
        }
        public VersionPage listVersions(ListRequest request, CallContext context) {
            context.check(); assertThat(request.secretId()).isEqualTo(intent.binding().secretArn());
            return new VersionPage(intent.binding().secretArn(), List.of(intent.expectedCurrent().toString(), intent.pendingVersion().toString()), null, clock.instant());
        }
    }
    @Test void boundedMetadataContractAndFreshSqlProofCanRecordVerifiedRecovery() throws Exception {
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot()); var budget = Budget.defaults()) {
            activation.commit();
            var proof = new DisposableCredentialProbe(fixture, intent, Map.of(intent.pendingRead(), activation), clock);
            var transport = new FixtureTransport();
            var source = new CredentialMetadataAdapter(intent, transport, (request, context) -> { context.check(); return proof.probe(request); }, clock);
            var collected = coordinator.collect(intent, claim, source, budget).orElseThrow();
            assertThat(transport.descriptions).hasValue(2);
            assertThat(coordinator.decision(collected).action()).isEqualTo(Action.RECORD_VERIFIED);
            assertThat(coordinator.recordVerifiedOutcome(collected)).isTrue();
        }
    }
    @Test void cancellationStopsLaterStagesAndLeavesJournalUnchangedThenNewCollectionCanRecover() throws Exception {
        var started = new CountDownLatch(1); var stopped = new CountDownLatch(1); var release = new CountDownLatch(1);
        var caller = Executors.newSingleThreadExecutor();
        try (var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot());
             var cancelled = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(3))) {
            activation.commit(); var transport = new FixtureTransport();
            var blocking = new CredentialMetadataAdapter(intent, transport, (request, context) -> {
                started.countDown(); try { release.await(); return null; } finally { stopped.countDown(); }
            }, clock);
            var result = caller.submit(() -> coordinator.collect(intent, claim, blocking, cancelled));
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue(); cancelled.cancel();
            assertThat(result.get(2, TimeUnit.SECONDS)).isEmpty(); assertThat(stopped.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(transport.descriptions).hasValue(1); // no after-probe metadata read
            assertThat(journal.read(intent)).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.APPLYING, 1));
            assertThat(coordinator.renew(claim)).isTrue();
            var proof = new DisposableCredentialProbe(fixture, intent, Map.of(intent.pendingRead(), activation), clock);
            var fresh = new CredentialMetadataAdapter(intent, transport, (request, context) -> proof.probe(request), clock);
            try (var retryBudget = Budget.defaults()) {
                var recovered = coordinator.collect(intent, claim, fresh, retryBudget).orElseThrow();
                assertThat(coordinator.recordVerifiedOutcome(recovered)).isTrue();
            }
        } finally { release.countDown(); caller.shutdownNow(); assertThat(caller.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); }
    }

    @Test void sdkMetadataAndAcknowledgedFixtureCommitRequireFreshProofAndSingleOwnedCheckpoint() throws Exception {
        var attempt = new RecoveryReconciliationContract.Attempt(UUID.randomUUID(), intent, claim, journal.read(intent), clock.instant());
        try (var sdk = new OfflineSecretsManagerFixture(intent);
             var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot()); var budget = Budget.defaults()) {
            activation.commit();
            var receipt = new RecoveryReconciliationContract.Receipt(attempt, RecoveryReconciliationContract.Completion.ACKNOWLEDGED, clock.instant());
            assertThat(RecoveryReconciliationContract.reconcile(attempt, receipt, null, clock.instant()))
                .isEqualTo(RecoveryReconciliationContract.Resolution.COLLECT_FRESH_EVIDENCE);
            var proof = new DisposableCredentialProbe(fixture, intent, Map.of(intent.pendingRead(), activation), clock);
            var adapter = new CredentialMetadataAdapter(intent, new AwsReadOnlyMetadataAdapter(intent.binding(), sdk.client, clock),
                (request, context) -> proof.probe(request), clock);
            var collected = coordinator.collect(intent, claim, adapter, budget).orElseThrow();
            assertThat(RecoveryReconciliationContract.reconcile(attempt, receipt, collected, clock.instant()))
                .isEqualTo(RecoveryReconciliationContract.Resolution.RECORD_VERIFIED);
            assertThat(journal.read(intent)).isEqualTo(attempt.checkpoint()); // pure contract made no write
            assertThat(coordinator.recordVerifiedOutcome(collected)).isTrue();
            assertThat(coordinator.recordVerifiedOutcome(collected)).isFalse(); // original revision cannot advance twice
            assertThat(journal.read(intent)).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.VERIFIED, 2));
        }
    }

    @Test void paginatedLoopbackHttpAndFreshPostgresProofRecordVerifiedCheckpoint() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var pages = new AtomicInteger(); var handlers = Executors.newFixedThreadPool(2);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(handlers);
        server.createContext("/metadata", exchange -> {
            try (exchange) {
                var request = json.readTree(exchange.getRequestBody().readNBytes(8193));
                var response = json.createObjectNode().put("ARN", intent.binding().secretArn());
                if ("DescribeSecret".equals(exchange.getRequestHeaders().getFirst("X-TCH-Metadata-Operation"))) {
                    var stages = response.putObject("VersionIdsToStages");
                    stages.putArray(intent.expectedCurrent().toString()).add("AWSCURRENT"); stages.putArray(intent.pendingVersion().toString()).add("AWSPENDING");
                } else {
                    pages.incrementAndGet();
                    boolean second = request.hasNonNull("NextToken");
                    response.putArray("Versions").addObject().put("VersionId", (second ? intent.pendingVersion() : intent.expectedCurrent()).toString());
                    if (!second) response.put("NextToken", "fixture-page-two");
                }
                byte[] bytes = json.writeValueAsBytes(response); exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        var endpoint = java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/metadata");
        var transport = new LoopbackMetadataTransport(endpoint, intent.binding(), clock);
        try (transport; var activation = DisposableCredentialActivation.begin(fixture, "DISPOSABLE_TEST", intent.binding().slot()); var budget = Budget.defaults()) {
            activation.commit(); var proof = new DisposableCredentialProbe(fixture, intent, Map.of(intent.pendingRead(), activation), clock);
            var adapter = new CredentialMetadataAdapter(intent, transport, (request, context) -> proof.probe(request), clock);
            var collected = coordinator.collect(intent, claim, adapter, budget).orElseThrow();
            assertThat(pages).hasValue(2); assertThat(collected.observation().returnedVersion()).isEqualTo(intent.pendingRead());
            assertThat(coordinator.recordVerifiedOutcome(collected)).isTrue();
            assertThat(journal.read(intent)).isEqualTo(new DisposableActivationJournal.Snapshot(Phase.VERIFIED, 2));
        } finally {
            transport.close(); server.stop(0); handlers.shutdownNow();
            assertThat(handlers.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); assertThat(transport.awaitStopped(Duration.ofSeconds(2))).isTrue();
        }
    }
}
