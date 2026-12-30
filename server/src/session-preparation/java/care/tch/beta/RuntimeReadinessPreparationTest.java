package care.tch.beta;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

class RuntimeReadinessPreparationTest extends SharedSessionHttpFixture {
    @BeforeEach void prepareSlots() throws Exception {
        fixture.bindLoginSlots();
        application = fixture.activateTestSlot("tch_app_login_a", "public");
        sessions = fixture.activateTestSlot("tch_session_login_a", "tch_sessions");
    }
    @Test void anonymousStatusOnlyProbeTracksRefusalAndDatabasePermissionLoss() throws Exception {
        Node app = node(Map.of("tch.readiness.enabled", "true"));
        try (Browser probe = browser(); Browser other = browser()) {
            var response = get(probe, app, "/internal/ready");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(json.readTree(response.body())).isEqualTo(json.readTree("{\"status\":\"ready\"}"));
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
            assertThat(get(other, app, "/api/session/me").statusCode()).isEqualTo(401);
            assertThat(post(other, app, "/internal/ready", "", null).statusCode()).isEqualTo(403);
            var jdbc = new JdbcTemplate(owner);
            int baseline = jdbc.queryForObject("SELECT count(*) FROM tch_sessions.spring_session", Integer.class);
            AvailabilityChangeEvent.publish(app.context(), ReadinessState.REFUSING_TRAFFIC);
            response = get(probe, app, "/internal/ready"); assertThat(response.statusCode()).isEqualTo(503);
            assertThat(json.readTree(response.body())).isEqualTo(json.readTree("{\"status\":\"not-ready\"}"));
            AvailabilityChangeEvent.publish(app.context(), ReadinessState.ACCEPTING_TRAFFIC);
            assertThat(get(probe, app, "/internal/ready").statusCode()).isEqualTo(200);
            jdbc.execute("REVOKE SELECT ON tch_sessions.spring_session FROM tch_session_runtime");
            try {
                response = get(probe, app, "/internal/ready"); assertThat(response.statusCode()).isEqualTo(503);
                assertThat(json.readTree(response.body())).isEqualTo(json.readTree("{\"status\":\"not-ready\"}"));
            } finally { jdbc.execute("GRANT SELECT ON tch_sessions.spring_session TO tch_session_runtime"); }
            assertThat(get(probe, app, "/internal/ready").statusCode()).isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tch_sessions.spring_session", Integer.class)).isEqualTo(baseline);
            assertThat(probe.cookies().getCookieStore().getCookies()).isEmpty();
        }
    }
    @Test void readinessRemainsPrivateAndAbsentUnlessEnabled() throws Exception {
        Node app = node();
        try (Browser probe = browser()) { assertThat(get(probe, app, "/internal/ready").statusCode()).isEqualTo(401); }
        assertThat(app.context().getBeanNamesForType(care.tch.beta.operations.ReadinessController.class)).isEmpty();
    }
}
