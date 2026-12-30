package care.tch.beta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared HTTP fixtures; this JDBC connection always belongs to disposable test PostgreSQL. */
abstract class CareCircleTestSupport extends PostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    static final String PASSWORD = "fictional-sharing-passphrase";
    static final String DETAILS = "{\"displayName\":\"Fictional child\",\"birthDate\":null,\"timeZone\":\"UTC\",\"careSummary\":\"\"}";

    @BeforeEach void clearSyntheticDatabase() { jdbc.execute("TRUNCATE caregiver_account CASCADE"); }

    MockHttpSession account(String email) throws Exception {
        mvc.perform(post("/api/session/register").with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(new SessionController.Registration(email, "Fictional caregiver", PASSWORD))))
            .andExpect(status().isCreated());
        return signIn(email);
    }

    MockHttpSession signIn(String email) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/session/login").with(csrf()).param("email", email).param("password", PASSWORD))
            .andExpect(status().isOk()).andReturn().getRequest().getSession();
    }

    String child(MockHttpSession owner) throws Exception {
        return json.readTree(mvc.perform(post("/api/children").session(owner).with(csrf()).contentType("application/json").content(DETAILS))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    JsonNode invite(MockHttpSession owner, String child, String email, String role) throws Exception {
        return json.readTree(mvc.perform(post("/api/children/" + child + "/invitations").session(owner).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(Map.of("recipientEmail", email, "role", role)))).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString());
    }

    int accept(MockHttpSession recipient, String token) throws Exception {
        return mvc.perform(post("/api/invitations/accept").session(recipient).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(Map.of("token", token)))).andReturn().getResponse().getStatus();
    }

    UUID id(String email) { return jdbc.queryForObject("SELECT id FROM caregiver_account WHERE email = ?", UUID.class, email); }

    void join(MockHttpSession owner, String child, String email, MockHttpSession member, String role) throws Exception {
        assertThat(accept(member, invite(owner, child, email, role).get("token").asText())).isEqualTo(204);
    }

    int changeRole(MockHttpSession actor, String child, UUID member, String role) throws Exception {
        return mvc.perform(put("/api/children/" + child + "/members/" + member).session(actor).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(Map.of("role", role)))).andReturn().getResponse().getStatus();
    }

    int removeMember(MockHttpSession actor, String child, UUID member) throws Exception {
        return mvc.perform(delete("/api/children/" + child + "/members/" + member).session(actor).with(csrf())).andReturn().getResponse().getStatus();
    }

    int revoke(MockHttpSession actor, String child, String invitation) throws Exception {
        return mvc.perform(delete("/api/children/" + child + "/invitations/" + invitation).session(actor).with(csrf())).andReturn().getResponse().getStatus();
    }

    String memberRole(String child, UUID member) {
        return jdbc.queryForObject("SELECT role FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", String.class, UUID.fromString(child), member);
    }

    long membershipCount(String child, UUID member) {
        return jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", Long.class, UUID.fromString(child), member);
    }

    Map<String, Object> invitationState(JsonNode invitation) {
        return jdbc.queryForMap("SELECT accepted_at, revoked_at FROM care_circle_invitation WHERE id = ?", UUID.fromString(invitation.get("id").asText()));
    }
}
