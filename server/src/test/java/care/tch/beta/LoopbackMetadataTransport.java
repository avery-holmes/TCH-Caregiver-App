package care.tch.beta;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.Semaphore;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Unsigned projection protocol for ephemeral local fixtures only; cannot target AWS/remote hosts. */
final class LoopbackMetadataTransport implements Transport, AutoCloseable {
    private static final int MAX_BODY = 65536;
    private final URI endpoint;
    private final Binding approved;
    private final Clock clock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Semaphore exchange = new Semaphore(1);
    private final AtomicReference<CompletableFuture<?>> active = new AtomicReference<>();
    private final HttpClient client;
    private final ObjectMapper json = new ObjectMapper(JsonFactory.builder()
        .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).maxStringLength(4096).maxNumberLength(16).build())
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    LoopbackMetadataTransport(URI endpoint, Binding approved, Clock clock) {
        if (endpoint == null || approved == null || clock == null || !"http".equals(endpoint.getScheme())
            || !"127.0.0.1".equals(endpoint.getHost()) || endpoint.getPort() < 1 || endpoint.getPort() > 65535
            || !"/metadata".equals(endpoint.getRawPath()) || endpoint.getRawQuery() != null || endpoint.getFragment() != null || endpoint.getUserInfo() != null) throw unavailable();
        this.endpoint = endpoint; this.approved = approved; this.clock = clock;
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(1)).followRedirects(HttpClient.Redirect.NEVER)
            .proxy(new ProxySelector() {
                public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                public void connectFailed(URI uri, SocketAddress address, java.io.IOException error) { }
            }).build();
    }

    public Description describe(DescribeRequest request, CallContext context) throws Exception {
        requireSecret(request.secretId()); Instant started = clock.instant();
        var root = send("DescribeSecret", json.createObjectNode().put("SecretId", request.secretId()), context);
        shape(root, Set.of("ARN", "VersionIdsToStages", "DeletedDate"), Set.of("ARN", "VersionIdsToStages"));
        if (root.hasNonNull("DeletedDate")) throw unavailable();
        var map = root.get("VersionIdsToStages"); if (!map.isObject() || map.size() > 100) throw unavailable();
        var stages = new HashMap<String, List<String>>();
        for (var field : map.properties()) {
            if (!field.getValue().isArray() || field.getValue().size() > 20) throw unavailable();
            var values = new ArrayList<String>(); for (var value : field.getValue()) values.add(text(value)); stages.put(field.getKey(), values);
        }
        context.check(); return new Description(text(root.get("ARN")), null, stages, started);
    }
    public VersionPage listVersions(ListRequest request, CallContext context) throws Exception {
        requireSecret(request.secretId());
        if (!request.includeDeprecated() || request.maxResults() != 100) throw unavailable();
        String token = request.nextToken();
        if (token != null && (token.isEmpty() || token.length() > 4096 || token.chars().anyMatch(Character::isISOControl))) throw unavailable();
        Instant started = clock.instant();
        var body = json.createObjectNode().put("SecretId", request.secretId()).put("IncludeDeprecated", true).put("MaxResults", 100);
        if (token != null) body.put("NextToken", token);
        var root = send("ListSecretVersionIds", body, context);
        shape(root, Set.of("ARN", "Versions", "NextToken"), Set.of("ARN", "Versions"));
        var list = root.get("Versions"); if (!list.isArray() || list.size() > 100) throw unavailable();
        var ids = new ArrayList<String>();
        for (var item : list) { shape(item, Set.of("VersionId"), Set.of("VersionId")); ids.add(text(item.get("VersionId"))); }
        String next = root.hasNonNull("NextToken") ? text(root.get("NextToken")) : null;
        context.check(); return new VersionPage(text(root.get("ARN")), ids, next, started);
    }

    private JsonNode send(String operation, ObjectNode body, CallContext context) throws Exception {
        if (closed.get() || !exchange.tryAcquire()) throw unavailable();
        CompletableFuture<HttpResponse<byte[]>> future = null;
        var subscriber = new AtomicReference<LimitedBody>();
        try {
            context.check(); byte[] bytes = json.writeValueAsBytes(body); if (bytes.length > 8192) throw unavailable();
            var request = HttpRequest.newBuilder(endpoint).timeout(context.remaining()).header("Content-Type", "application/json")
                .header("X-TCH-Metadata-Operation", operation).POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
            future = client.sendAsync(request, info -> {
                boolean accepted = info.statusCode() == 200 && info.headers().allValues("Content-Type").size() == 1
                    && info.headers().firstValue("Content-Type").orElse("").split(";", 2)[0].trim().equalsIgnoreCase("application/json")
                    && info.headers().allValues("Content-Encoding").size() <= 1
                    && info.headers().firstValue("Content-Encoding").orElse("identity").equalsIgnoreCase("identity")
                    && info.headers().firstValueAsLong("Content-Length").orElse(0) <= MAX_BODY;
                var limited = new LimitedBody(accepted, context); subscriber.set(limited); return limited;
            });
            active.set(future); if (closed.get()) throw unavailable();
            HttpResponse<byte[]> response;
            while (true) {
                context.check();
                try { response = future.get(Math.min(context.remaining().toNanos(), TimeUnit.MILLISECONDS.toNanos(50)), TimeUnit.NANOSECONDS); break; }
                catch (TimeoutException slice) { context.check(); }
            }
            context.check(); var root = json.readTree(response.body()); context.check(); return root;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); throw new InterruptedException("Loopback metadata interrupted");
        } catch (Exception failure) { throw unavailable(); }
        finally {
            if (future != null) { future.cancel(true); active.compareAndSet(future, null); }
            var limited = subscriber.get(); if (limited != null) limited.cancel(); exchange.release();
        }
    }
    private final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final boolean accepted;
        private final CallContext context;
        private Flow.Subscription subscription;
        LimitedBody(boolean accepted, CallContext context) { this.accepted = accepted; this.context = context; }
        public CompletionStage<byte[]> getBody() { return body; }
        public synchronized void onSubscribe(Flow.Subscription value) {
            subscription = value; if (!accepted || closed.get() || body.isDone()) { cancel(); return; } value.request(1);
        }
        public synchronized void onNext(List<ByteBuffer> values) {
            try {
                context.check(); if (closed.get() || body.isDone()) throw unavailable();
                for (var value : values) {
                    if (value.remaining() > MAX_BODY - bytes.size()) throw unavailable();
                    byte[] part = new byte[value.remaining()]; value.get(part); bytes.writeBytes(part);
                }
                subscription.request(1);
            } catch (Exception failure) { cancel(); }
        }
        public synchronized void onComplete() { body.complete(bytes.toByteArray()); }
        public synchronized void onError(Throwable ignored) { cancel(); }
        synchronized void cancel() { body.completeExceptionally(unavailable()); if (subscription != null) subscription.cancel(); }
    }
    private void requireSecret(String secretId) { if (!approved.secretArn().equals(secretId)) throw unavailable(); }
    private static String text(JsonNode node) { if (node == null || !node.isTextual()) throw unavailable(); return node.textValue(); }
    private static void shape(JsonNode node, Set<String> allowed, Set<String> required) {
        if (node == null || !node.isObject()) throw unavailable();
        for (var property : node.properties()) if (!allowed.contains(property.getKey())) throw unavailable();
        for (var name : required) if (!node.hasNonNull(name)) throw unavailable();
    }
    @Override public void close() { closed.set(true); var future = active.get(); if (future != null) future.cancel(true); client.shutdownNow(); }
    boolean awaitStopped(Duration timeout) throws InterruptedException { return client.awaitTermination(timeout); }
    private static IllegalStateException unavailable() { return new IllegalStateException("Loopback metadata unavailable"); }
    @Override public String toString() { return "LoopbackMetadataTransport[redacted]"; }
}
