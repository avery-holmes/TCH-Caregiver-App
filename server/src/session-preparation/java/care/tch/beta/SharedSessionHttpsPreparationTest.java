package care.tch.beta;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Real TLS, normal certificate/hostname validation, temporary fixture-only trust. */
class SharedSessionHttpsPreparationTest extends SharedSessionHttpFixture {
    @TempDir Path tlsDirectory;

    @Test void trustedLoopbackTlsSupportsSecureCookieCrossNodeLoginAndLogout() throws Exception {
        Path store = tlsDirectory.resolve("loopback.p12");
        String password = UUID.randomUUID().toString().replace("-", "");
        String suffix = System.getProperty("os.name").startsWith("Windows") ? ".exe" : "";
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool" + suffix).toString(),
            "-genkeypair", "-alias", "loopback", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
            "-dname", "CN=localhost", "-ext", "SAN=DNS:localhost,IP:127.0.0.1", "-storetype", "PKCS12",
            "-keystore", store.toString(), "-storepass", password, "-noprompt")
            .redirectErrorStream(true).redirectOutput(tlsDirectory.resolve("keytool.log").toFile()).start();
        boolean ended = process.waitFor(30, TimeUnit.SECONDS);
        if (!ended) process.destroyForcibly();
        assertThat(ended).as("Temporary TLS certificate creation completed").isTrue();
        assertThat(process.exitValue()).as("Temporary TLS certificate creation succeeded").isZero();
        var keys = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(store)) { keys.load(input, password.toCharArray()); }
        var trust = KeyStore.getInstance("PKCS12"); trust.load(null, null);
        trust.setCertificateEntry("loopback", keys.getCertificate("loopback"));
        var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()); managers.init(trust);
        var tls = SSLContext.getInstance("TLS"); tls.init(null, managers.getTrustManagers(), null);
        var settings = Map.of("spring.profiles.active", "test,shared-session,https-local",
            "server.ssl.key-store", store.toUri().toString(), "server.ssl.key-store-password", password,
            "server.servlet.session.cookie.secure", "true");
        Node first = node(settings), second = node(settings);
        try (var untrusted = HttpClient.newHttpClient(); Browser client = browser(tls)) {
            assertThrows(SSLHandshakeException.class, () -> untrusted.send(HttpRequest.newBuilder(uri(first, "/api/session/csrf")).timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString()));
            var csrfResponse = get(client, first, "/api/session/csrf"); assertThat(csrfResponse.statusCode()).isEqualTo(200);
            assertThat(csrfResponse.headers().firstValue("Strict-Transport-Security")).hasValueSatisfying(value -> assertThat(value).contains("max-age="));
            assertThat(csrfResponse.headers().allValues("Set-Cookie")).anySatisfy(value -> assertThat(value).contains("JSESSIONID=", "Secure", "HttpOnly", "SameSite=Strict", "Path=/"));
            assertThat(client.cookies().getCookieStore().getCookies()).anySatisfy(cookie -> { assertThat(cookie.getName()).isEqualTo("JSESSIONID"); assertThat(cookie.getSecure()).isTrue(); });
            login(client, first, "tls-http@example.test", json.readTree(csrfResponse.body()));
            assertThat(get(client, second, "/api/session/me").statusCode()).isEqualTo(200);
            assertThat(first.context().getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).isNotEmpty();
            assertThat(post(client, second, "/api/session/logout", "", csrf(client, first)).statusCode()).isEqualTo(204);
            assertThat(get(client, first, "/api/session/me").statusCode()).isEqualTo(401);
        }
    }

    @Test void untrustedForwardedHeadersDoNotMakeLoopbackHttpSecure() throws Exception {
        Node app = node();
        try (Browser client = browser()) {
            var response = client.http().send(HttpRequest.newBuilder(uri(app, "/api/session/csrf"))
                .timeout(Duration.ofSeconds(10)).header("X-Forwarded-Proto", "https")
                .header("Forwarded", "proto=https;host=untrusted.example.test").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Strict-Transport-Security")).isEmpty();
            assertThat(response.headers().allValues("Set-Cookie")).allSatisfy(value -> assertThat(value).doesNotContain("; Secure"));
        }
    }
}
