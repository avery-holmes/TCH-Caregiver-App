package care.tch.beta;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.Transferable;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Real pgJDBC verify-full conformance against a separate disposable TLS server. */
class DatabaseTlsPreparationTest {
    @TempDir static Path directory;
    static PostgreSQLContainer<?> postgres;
    static Path trusted, untrusted;

    @BeforeAll static void startTlsDatabase() throws Exception {
        trusted = material("server", true); untrusted = material("untrusted", false);
        postgres = new PostgreSQLContainer<>("postgres:17.12-bookworm")
            .withCopyToContainer(Transferable.of(Files.readAllBytes(trusted), 0644), "/tmp/tch-db.crt")
            .withCopyToContainer(Transferable.of(Files.readAllBytes(directory.resolve("server.key")), 0600), "/tmp/tch-db.key")
            .withCommand("bash", "-c", "chown postgres:postgres /tmp/tch-db.key /tmp/tch-db.crt && chmod 600 /tmp/tch-db.key && exec docker-entrypoint.sh postgres -c ssl=on -c ssl_cert_file=/tmp/tch-db.crt -c ssl_key_file=/tmp/tch-db.key");
        postgres.start();
        assertThat(postgres.getHost()).isIn("localhost", "127.0.0.1");
    }
    @AfterAll static void stop() { if (postgres != null) postgres.stop(); }

    static Path material(String name, boolean exportKey) throws Exception {
        Path store = directory.resolve(name + ".p12"); String password = UUID.randomUUID().toString().replace("-", "");
        String suffix = System.getProperty("os.name").startsWith("Windows") ? ".exe" : "";
        // Only DNS localhost is in the certificate, so 127.0.0.1 tests a genuine
        // hostname mismatch against the same reachable PostgreSQL listener.
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool" + suffix).toString(),
            "-genkeypair", "-alias", name, "-keyalg", "RSA", "-keysize", "2048", "-validity", "2", "-dname", "CN=localhost",
            "-ext", "SAN=DNS:localhost", "-ext", "BC=ca:true", "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass", password, "-noprompt")
            .redirectErrorStream(true).redirectOutput(directory.resolve(name + ".log").toFile()).start();
        boolean done = process.waitFor(30, TimeUnit.SECONDS); if (!done) process.destroyForcibly();
        assertThat(done).as("Temporary database TLS material generated").isTrue(); assertThat(process.exitValue()).isZero();
        var keys = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(store)) { keys.load(input, password.toCharArray()); }
        Path certificate = directory.resolve(name + ".crt");
        Files.writeString(certificate, pem("CERTIFICATE", keys.getCertificate(name).getEncoded()), StandardCharsets.US_ASCII);
        if (exportKey) Files.writeString(directory.resolve(name + ".key"), pem("PRIVATE KEY", keys.getKey(name, password.toCharArray()).getEncoded()), StandardCharsets.US_ASCII);
        return certificate;
    }
    static String pem(String kind, byte[] bytes) {
        return "-----BEGIN " + kind + "-----\n" + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(bytes) + "\n-----END " + kind + "-----\n";
    }
    static String url(String host, Path root) {
        return "jdbc:postgresql://" + host + ":" + postgres.getMappedPort(5432) + "/" + postgres.getDatabaseName()
            + "?sslmode=verify-full&sslrootcert=" + URLEncoder.encode(root.toAbsolutePath().toString(), StandardCharsets.UTF_8) + "&connectTimeout=5&socketTimeout=5";
    }
    @Test void approvedTrustAndMatchingHostnameEstablishAnEncryptedConnection() throws Exception {
        try (var connection = DriverManager.getConnection(url("localhost", trusted), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement(); var result = statement.executeQuery("SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()")) {
            assertThat(result.next()).isTrue(); assertThat(result.getBoolean(1)).isTrue();
        }
    }
    @Test void wrongTrustIsRejected() {
        SQLException failure = assertThrows(SQLException.class, () -> DriverManager.getConnection(url("localhost", untrusted), postgres.getUsername(), postgres.getPassword()));
        assertThat(failure.getSQLState()).startsWith("08");
    }
    @Test void matchingTrustDoesNotBypassHostnameVerification() {
        SQLException failure = assertThrows(SQLException.class, () -> DriverManager.getConnection(url("127.0.0.1", trusted), postgres.getUsername(), postgres.getPassword()));
        assertThat(failure.getSQLState()).startsWith("08");
    }
}
