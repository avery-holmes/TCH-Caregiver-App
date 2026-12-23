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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.session.SessionRepository;
import static org.assertj.core.api.Assertions.assertThat;

/** Real loopback HTTP and independent cookie jars, in addition to MockMvc coverage. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "server.servlet.session.cookie.secure=false", "tch.auth-attempt-limit=1000"
})
class SessionHttpIntegrationTest extends PostgresIntegrationTest {
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationContext context;

    @Test void realCookiesRotateAtLoginStayIsolatedAndLogoutRequiresFreshCsrf() throws Exception {
        assertThat(context.getBeansOfType(SessionRepository.class)).as("Default test/local mode keeps servlet memory sessions").isEmpty();
        jdbc.execute("TRUNCATE caregiver_account CASCADE");
        var cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        try (var client = client(cookies); var other = client(new CookieManager(null, CookiePolicy.ACCEPT_ALL))) {
            assertThat(get(client, "/api/session/me").statusCode()).isEqualTo(401);
            JsonNode initialCsrf = csrf(client);
            String beforeLogin = sessionId(cookies);
            assertThat(cookies.getCookieStore().getCookies()).anySatisfy(cookie -> {
                assertThat(cookie.getName()).isEqualTo("JSESSIONID"); assertThat(cookie.isHttpOnly()).isTrue();
                assertThat(cookie.getPath()).isEqualTo("/");
            });
            String password = "fictional-http-passphrase";
            assertThat(post(client, "/api/session/register", "application/json",
                json.writeValueAsString(new SessionController.Registration("http@example.test", "Fictional HTTP caregiver", password)), initialCsrf).statusCode()).isEqualTo(201);
            String loginBody = "email=http%40example.test&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
            var login = post(client, "/api/session/login", "application/x-www-form-urlencoded", loginBody, initialCsrf);
            assertThat(login.statusCode()).isEqualTo(200);
            assertThat(login.body()).doesNotContain(password).doesNotContain("passwordHash");
            assertThat(sessionId(cookies)).isNotEqualTo(beforeLogin);
            var restored = get(client, "/api/session/me");
            assertThat(restored.statusCode()).isEqualTo(200);
            assertThat(json.readTree(restored.body()).get("email").asText()).isEqualTo("http@example.test");
            assertThat(get(other, "/api/session/me").statusCode()).isEqualTo(401);
            assertThat(post(client, "/api/session/logout", "application/json", "", null).statusCode()).isEqualTo(403);
            assertThat(post(client, "/api/session/logout", "application/json", "", csrf(client)).statusCode()).isEqualTo(204);
            assertThat(get(client, "/api/session/me").statusCode()).isEqualTo(401);
        }
    }

    private HttpClient client(CookieManager cookies) {
        return HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    private JsonNode csrf(HttpClient client) throws Exception {
        var response = get(client, "/api/session/csrf");
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }
    private HttpResponse<String> post(HttpClient client, String path, String type, String body, JsonNode csrf) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10))
            .header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofString(body));
        if (csrf != null) request.header(csrf.get("headerName").asText(), csrf.get("token").asText());
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
    private String sessionId(CookieManager cookies) {
        return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("JSESSIONID"))
            .map(cookie -> cookie.getValue()).findFirst().orElseThrow();
    }
}
