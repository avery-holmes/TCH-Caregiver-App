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
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Existing routes/security on two runtime-wired application instances. */
class SharedSessionHttpPreparationTest extends SharedSessionHttpFixture {
    @Test void missingSessionSchemaFailsWithoutCreatingTables() {
        var jdbc = new JdbcTemplate(owner);
        jdbc.execute("DROP TABLE tch_sessions.spring_session_attributes");
        assertThrows(RuntimeException.class, this::node);
        assertThat(jdbc.queryForObject("SELECT to_regclass('tch_sessions.spring_session_attributes') IS NULL", Boolean.class)).isTrue();
    }

    @Test void administrativeApplicationCredentialsAreRejected() {
        var admin = (DriverManagerDataSource) fixture.admin;
        var failure = assertThrows(RuntimeException.class, () -> node(Map.of(
            "spring.datasource.username", admin.getUsername(), "spring.datasource.password", admin.getPassword())));
        Throwable root = failure; while (root.getCause() != null) root = root.getCause();
        assertThat(root.getMessage()).isEqualTo("Shared sessions require restricted application/session database identities");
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
            client.cookies().getCookieStore().getCookies().stream().filter(c -> c.getName().equals("JSESSIONID")).forEach(c -> {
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
            first.context().close(); Node replacement = node();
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

}
