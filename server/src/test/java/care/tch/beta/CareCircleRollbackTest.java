package care.tch.beta;

import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CareCircleRollbackTest extends CareCircleTestSupport {
    @Test void membershipConflictDoesNotConsumeInvitationOrChangeExistingRole() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test");
        String child = child(owner); UUID recipientId = id("recipient@example.test");
        var invitation = invite(owner, child, "recipient@example.test", "CONTRIBUTOR");
        // Simulate membership granted elsewhere after token issuance.
        jdbc.update("INSERT INTO care_circle_membership VALUES (?, ?, 'VIEWER', ?)", UUID.fromString(child), recipientId, OffsetDateTime.now());
        assertThat(accept(recipient, invitation.get("token").asText())).isEqualTo(409);
        assertThat(invitationState(invitation)).containsEntry("accepted_at", null).containsEntry("revoked_at", null);
        assertThat(memberRole(child, recipientId)).isEqualTo("VIEWER");
        jdbc.update("DELETE FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", UUID.fromString(child), recipientId);
        assertThat(accept(recipient, invitation.get("token").asText())).isEqualTo(204);
        assertThat(memberRole(child, recipientId)).isEqualTo("CONTRIBUTOR");
    }

    @Test void failedOwnerMembershipInsertRollsBackNewChild() throws Exception {
        var owner = account("owner@example.test");
        // Fault injection exists only in disposable PostgreSQL, never in a migration or app database.
        jdbc.execute("ALTER TABLE care_circle_membership ADD CONSTRAINT test_reject_owner CHECK (role <> 'OWNER')");
        try {
            assertThatThrownBy(() -> mvc.perform(post("/api/children").session(owner).with(csrf()).contentType("application/json").content(DETAILS)))
                .rootCause().isInstanceOf(SQLException.class).hasMessageContaining("test_reject_owner");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM child_profile", Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM care_circle_membership", Long.class)).isZero();
        } finally { jdbc.execute("ALTER TABLE care_circle_membership DROP CONSTRAINT test_reject_owner"); }
        mvc.perform(post("/api/children").session(owner).with(csrf()).contentType("application/json").content(DETAILS)).andExpect(status().isCreated());
    }

    @Test void failedReplacementInsertLeavesOriginalInvitationUsable() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test"); String child = child(owner);
        var original = invite(owner, child, "recipient@example.test", "VIEWER");
        UUID originalId = UUID.fromString(original.get("id").asText());
        // Allow updating the existing token, then reject insertion of its replacement.
        jdbc.execute("ALTER TABLE care_circle_invitation ADD CONSTRAINT test_reject_replacement CHECK (id = '" + originalId + "') NOT VALID");
        try {
            assertThatThrownBy(() -> invite(owner, child, "recipient@example.test", "CONTRIBUTOR"))
                .rootCause().isInstanceOf(SQLException.class).hasMessageContaining("test_reject_replacement");
            assertThat(invitationState(original)).containsEntry("accepted_at", null).containsEntry("revoked_at", null);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM care_circle_invitation", Long.class)).isEqualTo(1);
        } finally { jdbc.execute("ALTER TABLE care_circle_invitation DROP CONSTRAINT test_reject_replacement"); }
        assertThat(accept(recipient, original.get("token").asText())).isEqualTo(204);
        assertThat(memberRole(child, id("recipient@example.test"))).isEqualTo("VIEWER");
    }

    @ParameterizedTest(name = "failed invitation invalidation rolls back owner {0}")
    @ValueSource(strings = {"demotion", "removal"})
    void failedInvitationInvalidationRollsBackMembershipChange(String operation) throws Exception {
        var owner = account("owner@example.test"); var issuer = account("issuer@example.test");
        var recipient = account("recipient@example.test"); String child = child(owner);
        join(owner, child, "issuer@example.test", issuer, "CONTRIBUTOR"); UUID issuerId = id("issuer@example.test");
        assertThat(changeRole(owner, child, issuerId, "OWNER")).isEqualTo(204);
        var pending = invite(issuer, child, "recipient@example.test", "VIEWER");
        jdbc.execute("ALTER TABLE care_circle_invitation ADD CONSTRAINT test_reject_revocation CHECK (revoked_at IS NULL) NOT VALID");
        try {
            assertThatThrownBy(() -> {
                if (operation.equals("demotion")) changeRole(owner, child, issuerId, "VIEWER");
                else removeMember(owner, child, issuerId);
            }).rootCause().isInstanceOf(SQLException.class).hasMessageContaining("test_reject_revocation");
            assertThat(memberRole(child, issuerId)).isEqualTo("OWNER");
            assertThat(invitationState(pending)).containsEntry("accepted_at", null).containsEntry("revoked_at", null);
        } finally { jdbc.execute("ALTER TABLE care_circle_invitation DROP CONSTRAINT test_reject_revocation"); }
        assertThat(accept(recipient, pending.get("token").asText())).isEqualTo(204);
    }
}
