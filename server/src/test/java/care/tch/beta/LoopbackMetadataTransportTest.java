package care.tch.beta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LoopbackMetadataTransportTest {
    static final String TOKEN = "opaque +/=\"next";
    final ObjectMapper json = new ObjectMapper();
    final Clock clock = Clock.systemUTC();
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32), "tch_app_login_a",
        "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
    final List<Request> requests = new CopyOnWriteArrayList<>();
    final AtomicInteger redirected = new AtomicInteger();
    final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    volatile String mode = "happy";
    HttpServer server;
    ExecutorService handlers;
    LoopbackMetadataTransport transport;
    record Request(String operation, JsonNode body, String authorization, String cookie) {
        @Override public String toString() { return "Request[redacted]"; }
    }
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        handlers = Executors.newFixedThreadPool(2);
        server.setExecutor(handlers); server.createContext("/metadata", this::handle);
        server.createContext("/redirected", exchange -> { redirected.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.start(); transport = new LoopbackMetadataTransport(endpoint(), intent.binding(), clock);
    }
    @AfterEach void stop() throws Exception {
        release.countDown(); if (transport != null) transport.close();
        if (server != null) server.stop(0);
        if (handlers != null) { handlers.shutdownNow(); assertThat(handlers.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); }
        if (transport != null) assertThat(transport.awaitStopped(Duration.ofSeconds(2))).isTrue();
    }
    private URI endpoint() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/metadata"); }

    @Test void realLoopbackRequestsPreservePaginationPinsAndReadOnlyProjection() {
        var probes = new AtomicInteger();
        var adapter = new CredentialMetadataAdapter(intent, transport, (request, context) -> {
            probes.incrementAndGet(); return new CredentialEvidenceCollector.Probe(intent.binding(), intent.pendingRead(), true, clock.instant());
        }, clock);
        try (var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            var evidence = CredentialEvidenceCollector.collect(intent, runner.bind(adapter, budget), clock).orElseThrow();
            assertThat(evidence.returnedVersion()).isEqualTo(intent.pendingRead()); assertThat(probes).hasValue(1);
            assertThat(requests.stream().map(Request::operation)).containsExactly("DescribeSecret", "ListSecretVersionIds", "ListSecretVersionIds", "DescribeSecret");
            assertThat(requests.get(1).body().has("NextToken")).isFalse(); assertThat(requests.get(2).body().get("NextToken").asText()).isEqualTo(TOKEN);
            for (var request : requests) {
                assertThat(request.authorization()).isNull(); assertThat(request.cookie()).isNull();
                assertThat(request.body().get("SecretId").asText()).isEqualTo(intent.binding().secretArn());
            }
        }
    }

    @ParameterizedTest(name = "native wait bounds stalled {0} without an outer executor timeout")
    @ValueSource(strings = {"headers", "body"})
    void nativeDeadlineCoversHeadersAndCompleteBody(String phase) throws Exception {
        mode = "stalled-" + phase;
        try (var budget = new Budget(Duration.ofSeconds(3), Duration.ofMillis(800))) {
            assertUnavailable(() -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall()));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue(); assertThat(release.getCount()).isEqualTo(1);
        }
    }

    @Test void nativeCancellationStopsWaitWithoutRelyingOnOuterFutureInterruption() throws Exception {
        mode = "stalled-body"; var caller = Executors.newSingleThreadExecutor();
        try (var budget = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(3))) {
            var result = caller.submit(() -> assertUnavailable(() -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall())));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue(); budget.cancel(); result.get(2, TimeUnit.SECONDS);
            assertThat(release.getCount()).isEqualTo(1);
        } finally { release.countDown(); caller.shutdownNow(); assertThat(caller.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); }
    }

    @Test void redirectIsNotFollowed() {
        mode = "redirect";
        try (var budget = Budget.defaults()) { assertUnavailable(() -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall())); }
        assertThat(redirected).hasValue(0); assertThat(requests).hasSize(1);
    }
    @ParameterizedTest(name = "reject bounded HTTP/JSON failure {0} without retry or payload diagnostics")
    @ValueSource(strings = {"status", "type", "encoded", "duplicate-key", "trailing", "unknown-field", "huge-fixed", "huge-chunked"})
    void invalidResponsesDoNotBecomeMetadata(String fault) {
        mode = fault;
        try (var budget = Budget.defaults()) { assertUnavailable(() -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall())); }
        assertThat(requests).hasSize(1);
    }
    @ParameterizedTest(name = "reject endpoint {0} before sending a request")
    @ValueSource(strings = {"http://example.invalid:1234/metadata", "http://localhost:1234/metadata", "http://127.0.0.1:1234/metadata?unexpected=value"})
    void onlyTheLiteralLoopbackFixtureEndpointIsAccepted(String url) {
        assertUnavailable(() -> new LoopbackMetadataTransport(URI.create(url), intent.binding(), clock));
        assertThat(requests).isEmpty();
    }

    private void handle(HttpExchange exchange) throws java.io.IOException {
        try (exchange) {
            var input = json.readTree(exchange.getRequestBody().readNBytes(8193));
            String operation = exchange.getRequestHeaders().getFirst("X-TCH-Metadata-Operation");
            requests.add(new Request(operation, input, exchange.getRequestHeaders().getFirst("Authorization"), exchange.getRequestHeaders().getFirst("Cookie")));
            if (!exchange.getRequestMethod().equals("POST") || !List.of("DescribeSecret", "ListSecretVersionIds").contains(operation)) { exchange.sendResponseHeaders(400, -1); return; }
            if (mode.equals("redirect")) { exchange.getResponseHeaders().set("Location", "/redirected"); exchange.sendResponseHeaders(302, -1); return; }
            byte[] body = response(operation, input);
            exchange.getResponseHeaders().set("Content-Type", mode.equals("type") ? "text/html" : "application/json");
            if (mode.equals("encoded")) exchange.getResponseHeaders().set("Content-Encoding", "gzip");
            if (mode.equals("stalled-headers")) { entered.countDown(); awaitRelease(); }
            exchange.sendResponseHeaders(mode.equals("status") ? 503 : 200, mode.equals("stalled-body") || mode.equals("huge-chunked") ? 0 : body.length);
            var output = exchange.getResponseBody();
            if (mode.equals("stalled-body")) { output.write(body, 0, 1); output.flush(); entered.countDown(); awaitRelease(); output.write(body, 1, body.length - 1); }
            else output.write(body);
        } catch (java.io.IOException ignored) { /* expected after fixture cancellation/limit rejection; never log request/response bytes */ }
    }
    private byte[] response(String operation, JsonNode input) throws java.io.IOException {
        var root = json.createObjectNode().put("ARN", intent.binding().secretArn());
        if (operation.equals("DescribeSecret")) {
            var stages = root.putObject("VersionIdsToStages"); stages.putArray(intent.expectedCurrent().toString()).add("AWSCURRENT"); stages.putArray(intent.pendingVersion().toString()).add("AWSPENDING");
        } else {
            boolean second = input.hasNonNull("NextToken");
            if (second && !input.get("NextToken").asText().equals(TOKEN)) throw new java.io.IOException("Invalid fixture cursor");
            root.putArray("Versions").addObject().put("VersionId", (second ? intent.pendingVersion() : intent.expectedCurrent()).toString());
            if (!second) root.put("NextToken", TOKEN);
        }
        if (mode.equals("unknown-field")) root.put("SecretString", "fictional-private-response");
        String encoded = json.writeValueAsString(root);
        if (mode.equals("duplicate-key")) encoded = "{\"ARN\":" + json.writeValueAsString(intent.binding().secretArn()) + "," + encoded.substring(1);
        if (mode.equals("trailing")) encoded += " {}";
        if (mode.startsWith("huge-")) encoded = " ".repeat(65537);
        return encoded.getBytes(StandardCharsets.UTF_8);
    }
    private void awaitRelease() {
        try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }
    private void assertUnavailable(org.junit.jupiter.api.function.Executable work) {
        var error = assertThrows(IllegalStateException.class, work);
        assertThat(error.getMessage()).isEqualTo("Loopback metadata unavailable"); assertThat(error.getCause()).isNull(); assertThat(error.getSuppressed()).isEmpty();
    }
}
