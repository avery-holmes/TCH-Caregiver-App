package care.tch.beta;

import care.tch.sessionprobe.HttpSessionProbeConfiguration;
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

/** Two actual loopback servers, existing routes/security, disposable restricted DB roles. */
class SharedSessionHttpPreparationTest {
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

    record Node(ConfigurableApplicationContext context, int port) {}
    record Browser(HttpClient http, CookieManager cookies) implements AutoCloseable {
        @Override public void close() { http.close(); }
    }
    Node node() {
        // Explicit generated fixture values override environment/configuration. No
        // developer/Compose/hosted DB URL or OS-process secret arguments are used.
        var context = new SpringApplicationBuilder(HttpSessionProbeConfiguration.class).profiles("test").logStartupInfo(false).run(
            "--server.port=0", "--server.address=127.0.0.1", "--spring.main.banner-mode=off", "--logging.level.root=WARN",
            "--spring.flyway.enabled=false", "--spring.sql.init.mode=never", "--server.servlet.session.cookie.secure=false", "--tch.auth-attempt-limit=1000",
            "--spring.datasource.url=" + application.getUrl(), "--spring.datasource.username=" + application.getUsername(), "--spring.datasource.password=" + application.getPassword(),
            "--probe.application.url=" + application.getUrl(), "--probe.application.user=" + application.getUsername(), "--probe.application.password=" + application.getPassword(),
            "--probe.session.url=" + sessions.getUrl(), "--probe.session.user=" + sessions.getUsername(), "--probe.session.password=" + sessions.getPassword());
        contexts.add(context);
        return new Node(context, ((ServletWebServerApplicationContext) context).getWebServer().getPort());
    }
    Browser browser() {
        var jar = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        return new Browser(HttpClient.newBuilder().cookieHandler(jar).connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build(), jar);
    }

    @Test void loginSurvivesNodeReplacementWithCredentialFreeStorageAndCrossNodeCsrfLogout() throws Exception {
        Node first = node(), second = node();
        try (Browser client = browser(); Browser other = browser(); var raw = HttpClient.newHttpClient()) {
            JsonNode beforeCsrf = csrf(client, first); String oldCookie = cookie(client);
            login(client, first, "shared-http@example.test", beforeCsrf);
            assertThat(cookie(client)).isNotEqualTo(oldCookie);
            assertThat(raw.send(HttpRequest.newBuilder(uri(second, "/api/session/me")).header("Cookie", "JSESSIONID=" + oldCookie).timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
            var me = get(client, second, "/api/session/me"); assertThat(me.statusCode()).isEqualTo(200);
            String actor = json.readTree(me.body()).get("id").asText();
            assertThat(get(other, second, "/api/session/me").statusCode()).isEqualTo(401);
            client.cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("JSESSIONID")).forEach(c -> {
                assertThat(c.isHttpOnly()).isTrue(); assertThat(c.getPath()).isEqualTo("/");
            });
            var child = post(client, first, "/api/children", childBody(), csrf(client, second));
            assertThat(child.statusCode()).isEqualTo(201);
            assertThat(get(client, second, "/api/children").body()).contains(json.readTree(child.body()).get("id").asText());

            var jdbc = new JdbcTemplate(owner);
            String hash = jdbc.queryForObject("SELECT password_hash FROM caregiver_account WHERE id = ?", String.class, UUID.fromString(actor));
            for (byte[] bytes : jdbc.queryForList("SELECT attribute_bytes FROM tch_sessions.spring_session_attributes", byte[].class)) {
                assertThat(json.readTree(bytes).path("version").intValue()).isEqualTo(1);
                assertThat(new String(bytes, StandardCharsets.UTF_8)).doesNotContain(hash, "fictional-http-passphrase", "passwordHash", "shared-http@example.test");
            }
            assertThat(jdbc.queryForList("SELECT DISTINCT principal_name FROM tch_sessions.spring_session WHERE principal_name IS NOT NULL", String.class)).containsExactly(actor);
            first.context.close(); Node replacement = node();
            assertThat(get(client, replacement, "/api/session/me").statusCode()).isEqualTo(200);
            assertThat(post(client, second, "/api/session/logout", "", null).statusCode()).isEqualTo(403);
            assertThat(post(client, second, "/api/session/logout", "", beforeCsrf).statusCode()).isEqualTo(403);
            String currentCookie = cookie(client);
            assertThat(post(client, second, "/api/session/logout", "", csrf(client, replacement)).statusCode()).isEqualTo(204);
            assertThat(get(client, replacement, "/api/session/me").statusCode()).isEqualTo(401);
            assertThat(raw.send(HttpRequest.newBuilder(uri(replacement, "/api/session/me")).header("Cookie", "JSESSIONID=" + currentCookie).timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        }
    }

    @Test void independentCaregiversShareWithReadOnlyEnforcementAndRevocationOnAnotherNode() throws Exception {
        Node first = node(), second = node();
        try (Browser ownerClient = browser(); Browser viewer = browser()) {
            login(ownerClient, first, "owner-http@example.test", csrf(ownerClient, first));
            login(viewer, second, "viewer-http@example.test", csrf(viewer, second));
            var created = post(ownerClient, first, "/api/children", childBody(), csrf(ownerClient, first));
            assertThat(created.statusCode()).isEqualTo(201);
            String child = json.readTree(created.body()).get("id").asText();
            String viewerId = json.readTree(get(viewer, second, "/api/session/me").body()).get("id").asText();
            var issued = post(ownerClient, first, "/api/children/" + child + "/invitations", "{\"recipientEmail\":\"viewer-http@example.test\",\"role\":\"VIEWER\"}", csrf(ownerClient, first));
            assertThat(issued.statusCode()).isEqualTo(201);
            var accepted = post(viewer, second, "/api/invitations/accept", json.createObjectNode().put("token", json.readTree(issued.body()).get("token").asText()).toString(), csrf(viewer, second));
            assertThat(accepted.statusCode()).isEqualTo(204);
            String members = "/api/children/" + child + "/members";
            assertThat(get(viewer, second, members).statusCode()).isEqualTo(200);
            assertThat(send(viewer, first, "PUT", "/api/children/" + child, "{\"details\":" + childBody() + ",\"revision\":1}", "application/json", csrf(viewer, second)).statusCode()).isEqualTo(403);
            assertThat(send(ownerClient, first, "DELETE", members + "/" + viewerId, "", "application/json", csrf(ownerClient, first)).statusCode()).isEqualTo(204);
            assertThat(get(viewer, second, members).statusCode()).isEqualTo(404);
            assertThat(json.readTree(get(viewer, second, "/api/children").body())).isEmpty();
            assertThat(get(viewer, second, "/api/session/me").statusCode()).isEqualTo(200);
        }
    }

    String childBody() { return "{\"displayName\":\"Fictional HTTP child\",\"birthDate\":null,\"timeZone\":\"UTC\",\"careSummary\":\"Synthetic session proof\"}"; }
    void login(Browser browser, Node node, String email, JsonNode csrf) throws Exception {
        String registration = json.createObjectNode().put("email", email).put("displayName", "Fictional HTTP caregiver").put("password", "fictional-http-passphrase").toString();
        assertThat(post(browser, node, "/api/session/register", registration, csrf).statusCode()).isEqualTo(201);
        assertThat(send(browser, node, "POST", "/api/session/login", "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=fictional-http-passphrase", "application/x-www-form-urlencoded", csrf).statusCode()).isEqualTo(200);
    }
    URI uri(Node node, String path) { return URI.create("http://127.0.0.1:" + node.port + path); }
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
