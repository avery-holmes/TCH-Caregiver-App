package care.tch.beta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** Existing security chain over real HTTP and disposable PostgreSQL, never feeding routes. */
class SharedSessionSecurityPreparationTest extends SharedSessionHttpFixture {
    private static final String ALLOWED_ORIGIN = "http://localhost:8083";

    @ParameterizedTest(name = "preflight origin {0} returns {1}")
    @CsvSource({
        "http://localhost:8083, 200",
        "http://localhost:8084, 403",
        "https://localhost:8083, 403",
        "http://localhost.untrusted.example.test:8083, 403",
        "null, 403"
    })
    void preflightAllowsOnlyTheExactConfiguredOriginWithoutCreatingASession(String origin, int status) throws Exception {
        Node app = configuredNode();
        try (var client = HttpClient.newHttpClient()) {
            var response = preflight(client, app, origin, "POST", "content-type,x-csrf-token");
            assertThat(response.statusCode()).isEqualTo(status);
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
            if (status == 200) {
                assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains(ALLOWED_ORIGIN);
                assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
                assertThat(response.headers().firstValue("Access-Control-Allow-Methods")).hasValueSatisfying(value -> assertThat(value).contains("POST"));
                assertThat(response.headers().firstValue("Access-Control-Allow-Headers")).hasValueSatisfying(value -> assertThat(value.toLowerCase(java.util.Locale.ROOT)).contains("content-type", "x-csrf-token"));
            } else {
                assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
                assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
            }
            assertThat(new JdbcTemplate(owner).queryForObject("SELECT count(*) FROM tch_sessions.spring_session", Integer.class)).isZero();
        }
    }

    @ParameterizedTest(name = "preflight rejects method {0} / headers {1}")
    @CsvSource({"PATCH, content-type", "POST, authorization"})
    void trustedOriginDoesNotAllowUnreviewedMethodsOrHeaders(String method, String headers) throws Exception {
        Node app = configuredNode();
        try (var client = HttpClient.newHttpClient()) {
            var response = preflight(client, app, ALLOWED_ORIGIN, method, headers);
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
        }
    }

    @Test void originAndSessionBoundCsrfBothProtectWritesAcrossNodes() throws Exception {
        Node first = configuredNode(), second = configuredNode();
        try (Browser caregiver = browser(); Browser unrelated = browser()) {
            login(caregiver, first, "csrf-owner@example.test", csrf(caregiver, first));
            JsonNode ownToken = csrf(caregiver, second), foreignToken = csrf(unrelated, first);

            assertThat(createWithOrigin(caregiver, second, "https://untrusted.example.test", ownToken).statusCode()).isEqualTo(403);
            assertThat(createWithOrigin(caregiver, second, ALLOWED_ORIGIN, null).statusCode()).isEqualTo(403);
            assertThat(createWithOrigin(caregiver, second, ALLOWED_ORIGIN, foreignToken).statusCode()).isEqualTo(403);
            assertThat(new JdbcTemplate(owner).queryForObject("SELECT count(*) FROM child_profile", Integer.class)).isZero();
            assertThat(get(caregiver, first, "/api/session/me").statusCode()).isEqualTo(200);

            var accepted = createWithOrigin(caregiver, second, ALLOWED_ORIGIN, ownToken);
            assertThat(accepted.statusCode()).isEqualTo(201);
            assertThat(accepted.headers().firstValue("Access-Control-Allow-Origin")).contains(ALLOWED_ORIGIN);
            assertThat(accepted.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
            assertThat(json.readTree(get(caregiver, first, "/api/children").body())).hasSize(1);
            assertThat(new JdbcTemplate(owner).queryForObject("SELECT count(*) FROM child_profile", Integer.class)).isEqualTo(1);
        }
    }

    @Test void expiredLoginCannotReadOrWriteOnEitherNodeAndFreshLoginNeedsFreshCsrf() throws Exception {
        // Long cleanup delay separates request-time expiry enforcement from scheduled deletion.
        Node first = configuredNode(), second = configuredNode();
        try (Browser expired = browser(); Browser active = browser(); var replay = HttpClient.newHttpClient()) {
            login(expired, first, "expiry-owner@example.test", csrf(expired, first));
            login(active, second, "active-owner@example.test", csrf(active, second));
            JsonNode oldToken = csrf(expired, second);
            String oldCookie = cookie(expired);
            String actor = json.readTree(get(expired, first, "/api/session/me").body()).get("id").asText();
            var jdbc = new JdbcTemplate(owner);
            // Only this fixture's generated database: model elapsed idle time without sleeping.
            long lastAccess = Instant.now().minus(Duration.ofHours(2)).toEpochMilli();
            assertThat(jdbc.update("UPDATE tch_sessions.spring_session SET last_access_time = ?, expiry_time = ? WHERE principal_name = ?",
                lastAccess, lastAccess + Duration.ofMinutes(30).toMillis(), actor)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_sessions.spring_session WHERE principal_name = ?", Integer.class, actor)).isEqualTo(1);

            for (Node app : new Node[]{first, second}) {
                var mutation = HttpRequest.newBuilder(uri(app, "/api/children")).timeout(Duration.ofSeconds(10))
                    .header("Cookie", "JSESSIONID=" + oldCookie).header("Content-Type", "application/json")
                    .header(oldToken.get("headerName").asText(), oldToken.get("token").asText())
                    .POST(HttpRequest.BodyPublishers.ofString(childBody())).build();
                assertThat(replay.send(mutation, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
                var read = HttpRequest.newBuilder(uri(app, "/api/session/me")).timeout(Duration.ofSeconds(10))
                    .header("Cookie", "JSESSIONID=" + oldCookie).GET().build();
                assertThat(replay.send(read, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM child_profile", Integer.class)).isZero();
            assertThat(get(active, first, "/api/session/me").statusCode()).isEqualTo(200);
            assertThat(get(active, second, "/api/session/me").statusCode()).isEqualTo(200);

            JsonNode anonymousToken = csrf(expired, second);
            assertThat(send(expired, second, "POST", "/api/session/login",
                "email=expiry-owner%40example.test&password=fictional-http-passphrase",
                "application/x-www-form-urlencoded", anonymousToken).statusCode()).isEqualTo(200);
            assertThat(get(expired, first, "/api/session/me").statusCode()).isEqualTo(200);
            assertThat(post(expired, first, "/api/children", childBody(), oldToken).statusCode()).isEqualTo(403);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM child_profile", Integer.class)).isZero();
            assertThat(post(expired, first, "/api/children", childBody(), csrf(expired, second)).statusCode()).isEqualTo(201);
        }
    }

    private Node configuredNode() {
        return node(Map.of("tch.allowed-origin", ALLOWED_ORIGIN, "tch.sessions.cleanup-interval-ms", "3600000"));
    }

    private HttpResponse<String> preflight(HttpClient client, Node app, String origin, String method, String headers) throws Exception {
        var request = HttpRequest.newBuilder(uri(app, "/api/children")).timeout(Duration.ofSeconds(10))
            .header("Origin", origin).header("Access-Control-Request-Method", method)
            .header("Access-Control-Request-Headers", headers).method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> createWithOrigin(Browser browser, Node app, String origin, JsonNode token) throws Exception {
        var request = HttpRequest.newBuilder(uri(app, "/api/children")).timeout(Duration.ofSeconds(10))
            .header("Origin", origin).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(childBody()));
        if (token != null) request.header(token.get("headerName").asText(), token.get("token").asText());
        return browser.http().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
