package care.tch.beta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.LinkedHashMap;
import javax.net.ssl.SSLContext;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.assertj.core.api.Assertions.assertThat;

/** Disposable database and actual application startup for HTTP/TLS proofs. */
abstract class SharedSessionHttpFixture {
    final ObjectMapper json = new ObjectMapper();
    final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    DatabaseRoleFixture fixture;
    DataSource owner;
    DriverManagerDataSource application, sessions;

    @BeforeEach void prepare() throws Exception {
        fixture = new DatabaseRoleFixture(); fixture.bootstrap(); owner = fixture.migrateV2();
        var sessionOwner = DatabaseRoleFixture.owner(fixture.login("tch_migrator", "tch_sessions"));
        new ResourceDatabasePopulator(new ClassPathResource("org/springframework/session/jdbc/schema-postgresql.sql")).execute(sessionOwner);
        new JdbcTemplate(sessionOwner).execute("GRANT SELECT, INSERT, UPDATE, DELETE ON tch_sessions.spring_session, tch_sessions.spring_session_attributes TO tch_session_runtime");
        application = (DriverManagerDataSource) fixture.login("tch_runtime", "public");
        sessions = (DriverManagerDataSource) fixture.login("tch_session_runtime", "tch_sessions");
    }
    @AfterEach void clean() {
        for (var context : contexts.reversed()) context.close();
        if (fixture != null) fixture.close();
    }

    record Node(ConfigurableApplicationContext context, int port, String scheme) {}
    record Browser(HttpClient http, CookieManager cookies) implements AutoCloseable {
        @Override public void close() { http.close(); }
    }
    Node node() { return node(Map.of()); }
    Node node(Map<String, String> overrides) {
        // Actual BetaApplication and generated fixture values; no test-only bean wiring.
        var settings = new LinkedHashMap<String, String>();
        settings.put("spring.profiles.active", "test,shared-session");
        settings.put("server.port", "0"); settings.put("server.address", "127.0.0.1");
        settings.put("spring.main.banner-mode", "off"); settings.put("logging.level.root", "WARN");
        settings.put("spring.flyway.enabled", "false"); settings.put("spring.sql.init.mode", "never");
        settings.put("server.servlet.session.cookie.secure", "false"); settings.put("server.forward-headers-strategy", "none");
        settings.put("tch.auth-attempt-limit", "1000"); settings.put("tch.sessions.enabled", "true"); settings.put("tch.sessions.schema-reviewed", "true");
        settings.put("spring.datasource.url", application.getUrl()); settings.put("spring.datasource.username", application.getUsername()); settings.put("spring.datasource.password", application.getPassword());
        settings.put("tch.sessions.datasource.url", sessions.getUrl()); settings.put("tch.sessions.datasource.username", sessions.getUsername()); settings.put("tch.sessions.datasource.password", sessions.getPassword());
        settings.putAll(overrides);
        var context = new SpringApplicationBuilder(BetaApplication.class).logStartupInfo(false)
            .run(settings.entrySet().stream().map(e -> "--" + e.getKey() + "=" + e.getValue()).toArray(String[]::new));
        contexts.add(context);
        return new Node(context, ((ServletWebServerApplicationContext) context).getWebServer().getPort(), context.getEnvironment().getProperty("server.ssl.enabled", Boolean.class, false) ? "https" : "http");
    }
    Browser browser() {
        return browser(null);
    }
    Browser browser(SSLContext tls) {
        var jar = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        var builder = HttpClient.newBuilder().cookieHandler(jar).connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER);
        if (tls != null) builder.sslContext(tls);
        return new Browser(builder.build(), jar);
    }

    String childBody() { return "{\"displayName\":\"Fictional HTTP child\",\"birthDate\":null,\"timeZone\":\"UTC\",\"careSummary\":\"Synthetic session proof\"}"; }
    void login(Browser browser, Node node, String email, JsonNode csrf) throws Exception {
        String registration = json.createObjectNode().put("email", email).put("displayName", "Fictional HTTP caregiver").put("password", "fictional-http-passphrase").toString();
        assertThat(post(browser, node, "/api/session/register", registration, csrf).statusCode()).isEqualTo(201);
        assertThat(send(browser, node, "POST", "/api/session/login", "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=fictional-http-passphrase", "application/x-www-form-urlencoded", csrf).statusCode()).isEqualTo(200);
    }
    URI uri(Node node, String path) { return URI.create(node.scheme + "://127.0.0.1:" + node.port + path); }
    HttpResponse<String> get(Browser browser, Node node, String path) throws Exception { return send(browser, node, "GET", path, "", "application/json", null); }
    HttpResponse<String> post(Browser browser, Node node, String path, String body, JsonNode csrf) throws Exception { return send(browser, node, "POST", path, body, "application/json", csrf); }
    HttpResponse<String> send(Browser browser, Node node, String method, String path, String body, String contentType, JsonNode csrf) throws Exception {
        var request = HttpRequest.newBuilder(uri(node, path)).timeout(Duration.ofSeconds(10)).header("Content-Type", contentType).method(method, HttpRequest.BodyPublishers.ofString(body));
        if (csrf != null) request.header(csrf.get("headerName").asText(), csrf.get("token").asText());
        return browser.http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
    JsonNode csrf(Browser browser, Node node) throws Exception {
        var response = get(browser, node, "/api/session/csrf"); assertThat(response.statusCode()).isEqualTo(200); return json.readTree(response.body());
    }
    String cookie(Browser browser) { return browser.cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("JSESSIONID")).map(c -> c.getValue()).findFirst().orElseThrow(); }
}
