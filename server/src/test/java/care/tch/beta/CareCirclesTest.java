package care.tch.beta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CareCirclesTest extends PostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private static final String PASSWORD = "fictional-sharing-passphrase";
    private static final String DETAILS = "{\"displayName\":\"Fictional child\",\"birthDate\":null,\"timeZone\":\"UTC\",\"careSummary\":\"\"}";

    @BeforeEach void clear() { jdbc.execute("TRUNCATE caregiver_account CASCADE"); }

    MockHttpSession account(String email) throws Exception {
        mvc.perform(post("/api/session/register").with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(new SessionController.Registration(email, "Fictional caregiver", PASSWORD)))).andExpect(status().isCreated());
        return (MockHttpSession) mvc.perform(post("/api/session/login").with(csrf()).param("email", email).param("password", PASSWORD))
            .andExpect(status().isOk()).andReturn().getRequest().getSession();
    }
    String child(MockHttpSession owner) throws Exception {
        return json.readTree(mvc.perform(post("/api/children").session(owner).with(csrf()).contentType("application/json").content(DETAILS))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }
    JsonNode invite(MockHttpSession owner, String child, String email, String role) throws Exception {
        return json.readTree(mvc.perform(post("/api/children/" + child + "/invitations").session(owner).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(Map.of("recipientEmail", email, "role", role)))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    int accept(MockHttpSession recipient, String token) throws Exception {
        return mvc.perform(post("/api/invitations/accept").session(recipient).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(Map.of("token", token)))).andReturn().getResponse().getStatus();
    }
    UUID id(String email) { return jdbc.queryForObject("SELECT id FROM caregiver_account WHERE email = ?", UUID.class, email); }

    @Test void invitationsAreHashedRecipientBoundSingleUseAndDoNotListTokens() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test"); var outsider = account("other@example.test");
        String child = child(owner); JsonNode issued = invite(owner, child, "RECIPIENT@example.test", "CONTRIBUTOR");
        String token = issued.get("token").asText();
        assertThat(token).hasSize(43);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM care_circle_invitation", String.class)).hasSize(64).doesNotContain(token);
        assertThat(accept(outsider, token)).isEqualTo(404);
        assertThat(accept(recipient, token)).isEqualTo(204);
        assertThat(accept(recipient, token)).isEqualTo(404);
        mvc.perform(get("/api/children").session(recipient)).andExpect(jsonPath("$[0].id").value(child)).andExpect(jsonPath("$[0].role").value("CONTRIBUTOR"));
        String listed = mvc.perform(get("/api/children/" + child + "/invitations").session(owner)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(listed).contains("ACCEPTED").doesNotContain(token).doesNotContain("token_hash");
    }

    @Test void contributorAndViewerCanReadButCannotEditProfilesPhotosOrManageSharing() throws Exception {
        var owner = account("owner@example.test"); String child = child(owner);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        mvc.perform(multipart("/api/children/" + child + "/photo").file(new MockMultipartFile("photo", "fictional.png", "image/png", bytes.toByteArray()))
            .session(owner).with(csrf()).with(r -> { r.setMethod("PUT"); return r; })).andExpect(status().isNoContent());
        for (String role : List.of("CONTRIBUTOR", "VIEWER")) {
            String email = role.toLowerCase() + "@example.test"; var member = account(email);
            assertThat(accept(member, invite(owner, child, email, role).get("token").asText())).isEqualTo(204);
            mvc.perform(get("/api/children/" + child + "/photo").session(member)).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
            mvc.perform(get("/api/children/" + child + "/members").session(member)).andExpect(status().isOk());
            mvc.perform(put("/api/children/" + child).session(member).with(csrf()).contentType("application/json").content("{\"details\":" + DETAILS + ",\"revision\":2}"))
                .andExpect(status().isForbidden());
            mvc.perform(delete("/api/children/" + child + "/photo").session(member).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(multipart("/api/children/" + child + "/photo").file(new MockMultipartFile("photo", bytes.toByteArray())).session(member).with(csrf())
                .with(r -> { r.setMethod("PUT"); return r; })).andExpect(status().isForbidden());
            mvc.perform(post("/api/children/" + child + "/invitations").session(member).with(csrf()).contentType("application/json").content("{\"recipientEmail\":\"missing@example.test\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isForbidden());
            mvc.perform(get("/api/children/" + child + "/invitations").session(member)).andExpect(status().isForbidden());
        }
    }

    @Test void expiredRevokedAndReplacedInvitationsCannotBeAccepted() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test"); String child = child(owner);
        JsonNode first = invite(owner, child, "recipient@example.test", "VIEWER");
        // Keep the expiry-after-creation constraint valid while simulating elapsed time.
        jdbc.update("UPDATE care_circle_invitation SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 days', expires_at = CURRENT_TIMESTAMP - INTERVAL '1 day'");
        assertThat(accept(recipient, first.get("token").asText())).isEqualTo(404);
        JsonNode second = invite(owner, child, "recipient@example.test", "VIEWER");
        JsonNode third = invite(owner, child, "recipient@example.test", "CONTRIBUTOR");
        assertThat(accept(recipient, second.get("token").asText())).isEqualTo(404);
        mvc.perform(delete("/api/children/" + child + "/invitations/" + third.get("id").asText()).session(owner).with(csrf())).andExpect(status().isNoContent());
        assertThat(accept(recipient, third.get("token").asText())).isEqualTo(404);
    }

    @Test void removedMemberLosesAccessInExistingSessionAndCannotBeRestoredByOldToken() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test"); String child = child(owner);
        String token = invite(owner, child, "recipient@example.test", "VIEWER").get("token").asText(); assertThat(accept(recipient, token)).isEqualTo(204);
        mvc.perform(delete("/api/children/" + child + "/members/" + id("recipient@example.test")).session(owner).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/children").session(recipient)).andExpect(content().json("[]"));
        mvc.perform(get("/api/children/" + child + "/photo").session(recipient)).andExpect(status().isNotFound());
        mvc.perform(get("/api/children/" + child + "/members").session(recipient)).andExpect(status().isNotFound());
        assertThat(accept(recipient, token)).isEqualTo(404);
    }

    @Test void lastOwnerCannotBeRemovedOrDemotedAndForgedRolesAreRejected() throws Exception {
        var owner = account("owner@example.test"); account("recipient@example.test"); String child = child(owner); UUID ownerId = id("owner@example.test");
        mvc.perform(delete("/api/children/" + child + "/members/" + ownerId).session(owner).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/children/" + child + "/members/" + ownerId).session(owner).with(csrf()).contentType("application/json").content("{\"role\":\"VIEWER\"}"))
            .andExpect(status().isConflict());
        for (String role : List.of("OWNER", "ADMIN")) {
            mvc.perform(post("/api/children/" + child + "/invitations").session(owner).with(csrf()).contentType("application/json")
                .content("{\"recipientEmail\":\"recipient@example.test\",\"role\":\"" + role + "\"}")).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/children/" + child + "/invitations").session(owner).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
    }

    @Test void concurrentAcceptConsumesOnlyOnce() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test"); String child = child(owner);
        String token = invite(owner, child, "recipient@example.test", "VIEWER").get("token").asText();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var statuses = pool.invokeAll(List.<Callable<Integer>>of(() -> accept(recipient, token), () -> accept(recipient, token)));
            assertThat(List.of(statuses.get(0).get(), statuses.get(1).get())).containsExactlyInAnyOrder(204, 404);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ?", Long.class, UUID.fromString(child))).isEqualTo(2);
    }

    @Test void otherCircleOwnerCannotManageGuessedIdsAndDemotedOwnerCannotIssueInvitations() throws Exception {
        var owner = account("owner@example.test"); var other = account("other@example.test"); var recipient = account("recipient@example.test");
        String child = child(owner); child(other);
        mvc.perform(get("/api/children/" + child + "/members").session(other)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/children/" + child + "/members/" + id("owner@example.test")).session(other).with(csrf())).andExpect(status().isNotFound());
        assertThat(accept(other, invite(owner, child, "other@example.test", "CONTRIBUTOR").get("token").asText())).isEqualTo(204);
        mvc.perform(put("/api/children/" + child + "/members/" + id("other@example.test")).session(owner).with(csrf()).contentType("application/json").content("{\"role\":\"OWNER\"}"))
            .andExpect(status().isNoContent());
        String pending = invite(other, child, "recipient@example.test", "VIEWER").get("token").asText();
        mvc.perform(put("/api/children/" + child + "/members/" + id("other@example.test")).session(owner).with(csrf()).contentType("application/json").content("{\"role\":\"VIEWER\"}"))
            .andExpect(status().isNoContent());
        assertThat(accept(recipient, pending)).isEqualTo(404);
        mvc.perform(get("/api/children").session(other)).andExpect(jsonPath("$.length()").value(2));
    }
}
