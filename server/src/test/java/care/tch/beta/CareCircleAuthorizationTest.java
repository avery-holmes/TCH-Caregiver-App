package care.tch.beta;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CareCircleAuthorizationTest extends CareCircleTestSupport {
    @ParameterizedTest(name = "{0} cannot change roles, remove owners or revoke invitations")
    @ValueSource(strings = {"CONTRIBUTOR", "VIEWER"})
    void nonOwnerCannotManageExistingMembersOrInvitations(String role) throws Exception {
        var owner = account("owner@example.test"); var member = account("member@example.test"); account("recipient@example.test");
        String child = child(owner); join(owner, child, "member@example.test", member, role);
        var invitation = invite(owner, child, "recipient@example.test", "VIEWER"); UUID ownerId = id("owner@example.test");
        assertThat(changeRole(member, child, ownerId, "VIEWER")).isEqualTo(403);
        assertThat(removeMember(member, child, ownerId)).isEqualTo(403);
        assertThat(revoke(member, child, invitation.get("id").asText())).isEqualTo(403);
        assertThat(memberRole(child, ownerId)).isEqualTo("OWNER");
        assertThat(memberRole(child, id("member@example.test"))).isEqualTo(role);
        assertThat(invitationState(invitation)).containsEntry("accepted_at", null).containsEntry("revoked_at", null);
    }

    @ParameterizedTest(name = "{0} requires CSRF even for an authenticated owner")
    @ValueSource(strings = {"role", "remove", "revoke"})
    void sharingMutationsRequireCsrf(String operation) throws Exception {
        var owner = account("owner@example.test"); account("recipient@example.test"); String child = child(owner);
        var invitation = invite(owner, child, "recipient@example.test", "VIEWER"); UUID ownerId = id("owner@example.test");
        MockHttpServletRequestBuilder request = switch (operation) {
            case "role" -> put("/api/children/" + child + "/members/" + ownerId).contentType("application/json").content("{\"role\":\"VIEWER\"}");
            case "remove" -> delete("/api/children/" + child + "/members/" + ownerId);
            case "revoke" -> delete("/api/children/" + child + "/invitations/" + invitation.get("id").asText());
            default -> throw new IllegalArgumentException(operation);
        };
        mvc.perform(request.session(owner)).andExpect(status().isForbidden());
        assertThat(memberRole(child, ownerId)).isEqualTo("OWNER");
        assertThat(invitationState(invitation)).containsEntry("accepted_at", null).containsEntry("revoked_at", null);
    }

    @ParameterizedTest(name = "unauthenticated sharing {0} is rejected")
    @ValueSource(strings = {"read", "accept", "role", "revoke"})
    void sharingEndpointsRequireAuthentication(String operation) throws Exception {
        var owner = account("owner@example.test"); account("recipient@example.test"); String child = child(owner);
        var invitation = invite(owner, child, "recipient@example.test", "VIEWER");
        MockHttpServletRequestBuilder request = switch (operation) {
            case "read" -> get("/api/children/" + child + "/members");
            case "accept" -> post("/api/invitations/accept").contentType("application/json")
                .content(json.writeValueAsString(new CareCircles.Accept(invitation.get("token").asText())));
            case "role" -> put("/api/children/" + child + "/members/" + id("owner@example.test"))
                .contentType("application/json").content("{\"role\":\"VIEWER\"}");
            case "revoke" -> delete("/api/children/" + child + "/invitations/" + invitation.get("id").asText());
            default -> throw new IllegalArgumentException(operation);
        };
        // Supply CSRF to isolate authentication from the missing-CSRF 403 cases above.
        mvc.perform(request.with(csrf())).andExpect(status().isUnauthorized());
        assertThat(invitationState(invitation)).containsEntry("accepted_at", null).containsEntry("revoked_at", null);
    }

    @Test void ownerCannotRevokeAnotherChildsInvitationUsingTheirOwnChildScope() throws Exception {
        var first = account("first@example.test"); var second = account("second@example.test"); var recipient = account("recipient@example.test");
        String firstChild = child(first), secondChild = child(second);
        var invitation = invite(second, secondChild, "recipient@example.test", "VIEWER");
        assertThat(revoke(first, firstChild, invitation.get("id").asText())).isEqualTo(404);
        assertThat(invitationState(invitation)).containsEntry("revoked_at", null);
        assertThat(accept(recipient, invitation.get("token").asText())).isEqualTo(204);
        assertThat(membershipCount(firstChild, id("recipient@example.test"))).isZero();
        assertThat(membershipCount(secondChild, id("recipient@example.test"))).isEqualTo(1);
    }
}
