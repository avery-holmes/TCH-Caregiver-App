package care.tch.beta;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;

@Timeout(60)
class CareCircleConcurrencyTest extends CareCircleTestSupport {
    @Test void concurrentAcceptConsumesOnlyOnce() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test");
        String child = child(owner);
        var anotherRecipientSession = signIn("recipient@example.test");
        var invitation = invite(owner, child, "recipient@example.test", "VIEWER");
        String token = invitation.get("token").asText();
        var statuses = PostgresRace.atChildLock(jdbc, child, List.of(
            () -> accept(recipient, token), () -> accept(anotherRecipientSession, token)));
        assertThat(statuses).containsExactlyInAnyOrder(204, 404);
        assertThat(membershipCount(child, id("recipient@example.test"))).isEqualTo(1);
        assertThat(invitationState(invitation)).containsEntry("revoked_at", null);
        assertThat(invitationState(invitation).get("accepted_at")).isNotNull();
    }

    @ParameterizedTest(name = "concurrent owner {0} retains exactly one owner")
    @ValueSource(strings = {"removal", "demotion"})
    void simultaneousOwnerChangesCannotRemoveTheLastOwner(String operation) throws Exception {
        var first = account("first@example.test"); var second = account("second@example.test");
        String child = child(first);
        join(first, child, "second@example.test", second, "CONTRIBUTOR");
        UUID firstId = id("first@example.test"), secondId = id("second@example.test");
        assertThat(changeRole(first, child, secondId, "OWNER")).isEqualTo(204);
        var statuses = PostgresRace.atChildLock(jdbc, child, List.of(
            () -> operation.equals("removal") ? removeMember(first, child, firstId) : changeRole(first, child, firstId, "VIEWER"),
            () -> operation.equals("removal") ? removeMember(second, child, secondId) : changeRole(second, child, secondId, "VIEWER")));
        assertThat(statuses).containsExactlyInAnyOrder(204, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ? AND role = 'OWNER'",
            Long.class, UUID.fromString(child))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ?",
            Long.class, UUID.fromString(child))).isEqualTo(operation.equals("removal") ? 1 : 2);
    }

    @Test void acceptanceRacingRevocationHasOneConsistentCommittedOutcome() throws Exception {
        var owner = account("owner@example.test"); var recipient = account("recipient@example.test");
        String child = child(owner);
        var invitation = invite(owner, child, "recipient@example.test", "VIEWER");
        var statuses = PostgresRace.atChildLock(jdbc, child, List.of(
            () -> accept(recipient, invitation.get("token").asText()),
            () -> revoke(owner, child, invitation.get("id").asText())));
        assertThat(statuses).containsExactlyInAnyOrder(204, 404);
        var state = invitationState(invitation);
        if (statuses.get(0) == 204) {
            assertThat(state.get("accepted_at")).isNotNull(); assertThat(state.get("revoked_at")).isNull();
            assertThat(membershipCount(child, id("recipient@example.test"))).isEqualTo(1);
        } else {
            assertThat(state.get("accepted_at")).isNull(); assertThat(state.get("revoked_at")).isNotNull();
            assertThat(membershipCount(child, id("recipient@example.test"))).isZero();
        }
    }

    @Test void acceptanceRacingIssuerDemotionCannotGrantFromARevokedInvitation() throws Exception {
        var owner = account("owner@example.test"); var issuer = account("issuer@example.test");
        var recipient = account("recipient@example.test"); String child = child(owner);
        join(owner, child, "issuer@example.test", issuer, "CONTRIBUTOR");
        UUID issuerId = id("issuer@example.test");
        assertThat(changeRole(owner, child, issuerId, "OWNER")).isEqualTo(204);
        var invitation = invite(issuer, child, "recipient@example.test", "VIEWER");
        var statuses = PostgresRace.atChildLock(jdbc, child, List.of(
            () -> accept(recipient, invitation.get("token").asText()),
            () -> changeRole(owner, child, issuerId, "VIEWER")));
        assertThat(statuses.get(1)).isEqualTo(204);
        assertThat(memberRole(child, issuerId)).isEqualTo("VIEWER");
        var state = invitationState(invitation);
        if (statuses.get(0) == 204) {
            // Acceptance committed first; demotion does not retroactively remove a joined member.
            assertThat(state.get("accepted_at")).isNotNull(); assertThat(state.get("revoked_at")).isNull();
            assertThat(membershipCount(child, id("recipient@example.test"))).isEqualTo(1);
        } else {
            assertThat(statuses.get(0)).isEqualTo(404);
            assertThat(state.get("accepted_at")).isNull(); assertThat(state.get("revoked_at")).isNotNull();
            assertThat(membershipCount(child, id("recipient@example.test"))).isZero();
        }
    }
}
