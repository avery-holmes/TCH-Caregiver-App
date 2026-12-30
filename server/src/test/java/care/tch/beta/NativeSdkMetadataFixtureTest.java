package care.tch.beta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static care.tch.beta.BoundedCredentialProviders.*;
import static care.tch.beta.CredentialMetadataAdapter.*;
import static care.tch.beta.CredentialRecoveryPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NativeSdkMetadataFixtureTest {
    @TempDir static Path directory;
    static KeyStore keys, wrongHost;
    static TrustManager[] trusted, untrusted;
    final ObjectMapper json = new ObjectMapper();
    final Clock clock = Clock.systemUTC();
    final Intent intent = new Intent(UUID.randomUUID(), new Binding(UUID.randomUUID(), "tch_role_probe_" + "a".repeat(32), "tch_app_login_a",
        "arn:aws:secretsmanager:us-east-1:000000000000:secret:tch-probe-" + "b".repeat(32) + "-ABCDEF"), UUID.randomUUID(), UUID.randomUUID());
    final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    final List<String> operations = new CopyOnWriteArrayList<>();
    final AtomicInteger redirected = new AtomicInteger();
    final List<Boolean> signed = new CopyOnWriteArrayList<>(), cookies = new CopyOnWriteArrayList<>();
    HttpsServer server; ExecutorService handlers;
    volatile String mode = "";

    @BeforeAll static void certificates() throws Exception {
        keys = generate("valid", "SAN=DNS:localhost,IP:127.0.0.1"); wrongHost = generate("wrong-host", "SAN=DNS:wrong.invalid");
        trusted = trust(keys); untrusted = trust(null);
    }
    static KeyStore generate(String name, String san) throws Exception {
        Path store = directory.resolve(name + ".p12"); String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable).toString(), "-genkeypair", "-alias", "fixture",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "2", "-dname", "CN=fixture", "-ext", san,
            "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass", "fixture-only", "-noprompt")
            .redirectErrorStream(true).redirectOutput(directory.resolve(name + ".log").toFile()).start();
        boolean ended = process.waitFor(30, TimeUnit.SECONDS); if (!ended) process.destroyForcibly();
        assertThat(ended).isTrue(); assertThat(process.exitValue()).isZero();
        var result = KeyStore.getInstance("PKCS12"); try (var input = Files.newInputStream(store)) { result.load(input, "fixture-only".toCharArray()); } return result;
    }
    static TrustManager[] trust(KeyStore source) throws Exception {
        var store = KeyStore.getInstance("PKCS12"); store.load(null, null); if (source != null) store.setCertificateEntry("fixture", source.getCertificate("fixture"));
        var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()); managers.init(store); return managers.getTrustManagers();
    }
    @BeforeEach void start() throws Exception { start(keys); }
    void start(KeyStore store) throws Exception {
        var managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); managers.init(store, "fixture-only".toCharArray());
        var tls = SSLContext.getInstance("TLS"); tls.init(managers.getKeyManagers(), null, null);
        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0); handlers = Executors.newFixedThreadPool(2);
        server.setExecutor(handlers); server.setHttpsConfigurator(new HttpsConfigurator(tls));
        server.createContext("/redirected", exchange -> { redirected.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.createContext("/", exchange -> {
            try (exchange) {
                String operation = exchange.getRequestHeaders().getFirst("X-Amz-Target"); operations.add(operation);
                signed.add(exchange.getRequestHeaders().getFirst("Authorization").startsWith("AWS4-HMAC-SHA256 Credential=AKIDTCHLOCALTESTONLY/"));
                cookies.add(exchange.getRequestHeaders().containsKey("Cookie"));
                var request = json.readTree(exchange.getRequestBody().readNBytes(8193));
                var response = json.createObjectNode().put("ARN", intent.binding().secretArn());
                if (operation.endsWith("DescribeSecret")) {
                    var stages = response.putObject("VersionIdsToStages"); stages.putArray(intent.expectedCurrent().toString()).add("AWSCURRENT"); stages.putArray(intent.pendingVersion().toString()).add("AWSPENDING");
                } else {
                    boolean next = request.has("NextToken"); response.putArray("Versions").addObject().put("VersionId", (next ? intent.pendingVersion() : intent.expectedCurrent()).toString());
                    if (!next) response.put("NextToken", "fictional-native-cursor");
                }
                byte[] body = mode.startsWith("huge") ? new byte[65537] : mode.equals("throttle")
                    ? json.writeValueAsBytes(Map.of("__type", "ThrottlingException", "message", "fictional")) : json.writeValueAsBytes(response);
                exchange.getResponseHeaders().set("Content-Type", "application/x-amz-json-1.1"); exchange.getResponseHeaders().set("Set-Cookie", "fixture=fictional");
                if (mode.equals("redirect")) { exchange.getResponseHeaders().set("Location", "/redirected"); exchange.sendResponseHeaders(307, -1); return; }
                if (mode.equals("headers")) { entered.countDown(); awaitRelease(); }
                exchange.sendResponseHeaders(mode.equals("throttle") ? 429 : 200, mode.equals("body") || mode.equals("huge-chunked") ? 0 : body.length);
                var output = exchange.getResponseBody();
                if (mode.equals("body")) { output.write(body, 0, 1); output.flush(); entered.countDown(); awaitRelease(); output.write(body, 1, body.length - 1); }
                else output.write(body);
            } catch (java.io.IOException ignored) { /* expected when bounded native requests close */ }
        }); server.start();
    }
    private void awaitRelease() { try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); } }
    private URI endpoint() { return URI.create("https://127.0.0.1:" + server.getAddress().getPort() + "/"); }
    @AfterEach void stop() throws Exception { release.countDown(); server.stop(0); handlers.shutdownNow(); assertThat(handlers.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); }

    @Test void realNativeTlsAndSdkPaginationKeepFictionalIdentityAndNoCookies() {
        try (var transport = new NativeSdkMetadataFixture(intent.binding(), endpoint(), trusted, clock); var budget = Budget.defaults(); var runner = new BoundedCredentialProviders(1)) {
            var adapter = new CredentialMetadataAdapter(intent, transport, (request, context) -> new CredentialEvidenceCollector.Probe(intent.binding(), intent.pendingRead(), true, clock.instant()), clock);
            assertThat(CredentialEvidenceCollector.collect(intent, runner.bind(adapter, budget), clock)).isPresent();
            assertThat(operations).hasSize(4); assertThat(signed).containsOnly(true); assertThat(cookies).containsOnly(false);
        }
    }
    @ParameterizedTest @ValueSource(strings = {"headers", "body"})
    void directNativeTimeoutBoundsHeadersAndBody(String phase) throws Exception {
        mode = phase;
        try (var transport = new NativeSdkMetadataFixture(intent.binding(), endpoint(), trusted, clock); var budget = new Budget(Duration.ofSeconds(3), Duration.ofMillis(900))) {
            assertThrows(IllegalStateException.class, () -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall()));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue(); assertThat(release.getCount()).isEqualTo(1); assertThat(operations).hasSize(1);
        }
    }
    @ParameterizedTest @ValueSource(strings = {"redirect", "throttle", "huge-fixed", "huge-chunked"})
    void nativeFailureDoesNotRetryFollowRedirectOrExceedBodyBudget(String fault) {
        mode = fault;
        try (var transport = new NativeSdkMetadataFixture(intent.binding(), endpoint(), trusted, clock); var budget = Budget.defaults()) {
            var error = assertThrows(IllegalStateException.class, () -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall()));
            assertThat(error).hasMessage("Read-only metadata unavailable").hasNoCause(); assertThat(operations).hasSize(1); assertThat(redirected).hasValue(0);
        }
    }
    @ParameterizedTest @ValueSource(strings = {"untrusted", "wrong-host"})
    void normalTlsVerificationRejectsInvalidTrustAndHostname(String fault) throws Exception {
        TrustManager[] managers = untrusted;
        if (fault.equals("wrong-host")) { server.stop(0); handlers.shutdownNow(); assertThat(handlers.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); start(wrongHost); managers = trust(wrongHost); }
        try (var transport = new NativeSdkMetadataFixture(intent.binding(), endpoint(), managers, clock); var budget = Budget.defaults()) {
            assertThrows(IllegalStateException.class, () -> transport.describe(new DescribeRequest(intent.binding().secretArn()), budget.startCall())); assertThat(operations).isEmpty();
        }
    }
    @ParameterizedTest @ValueSource(strings = {"https://example.invalid:443/", "http://127.0.0.1:1234/", "https://127.0.0.1:1234/?x=1"})
    void remoteOrAmbiguousEndpointIsRejectedBeforeClientCreation(String url) {
        assertThrows(IllegalStateException.class, () -> new NativeSdkMetadataFixture(intent.binding(), URI.create(url), trusted, clock)); assertThat(operations).isEmpty();
    }
}
