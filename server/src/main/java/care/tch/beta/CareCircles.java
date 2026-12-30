package care.tch.beta;

import care.tch.beta.AccountStore.Caregiver;
import care.tch.beta.CareCircleAccess.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Synthetic sharing foundation. Raw invitation tokens are returned only once, never listed or logged. */
@RestController
@RequestMapping("/api")
public class CareCircles {
    private final JdbcTemplate jdbc;
    private final CareCircleAccess access;
    private final SecureRandom random = new SecureRandom();

    public CareCircles(JdbcTemplate jdbc, CareCircleAccess access) { this.jdbc = jdbc; this.access = access; }

    public record Member(UUID caregiverId, String displayName, Role role) {}
    public record Invite(@NotBlank @Email @Size(max = 254) String recipientEmail, @NotNull Role role) {}
    public record IssuedInvitation(UUID id, String token, OffsetDateTime expiresAt) {}
    public record Invitation(UUID id, String recipientEmail, Role role, OffsetDateTime expiresAt, String status) {}
    public record Accept(@NotBlank @Size(min = 43, max = 43) String token) {}
    public record ChangeRole(@NotNull Role role) {}
    private record Pending(UUID childId, UUID recipientId, UUID invitedBy, Role role) {}

    @GetMapping("/children/{childId}/members")
    public List<Member> members(@AuthenticationPrincipal Caregiver actor, @PathVariable UUID childId) {
        access.requireMember(actor.id(), childId);
        return jdbc.query("SELECT a.id, a.display_name, m.role FROM care_circle_membership m JOIN caregiver_account a ON a.id = m.caregiver_id WHERE m.child_id = ? AND EXISTS (SELECT 1 FROM care_circle_membership mine WHERE mine.child_id = m.child_id AND mine.caregiver_id = ?) ORDER BY a.display_name, a.id",
            (rs, row) -> new Member(rs.getObject("id", UUID.class), rs.getString("display_name"), Role.valueOf(rs.getString("role"))), childId, actor.id());
    }

    @PostMapping("/children/{childId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public IssuedInvitation invite(@AuthenticationPrincipal Caregiver actor, @PathVariable UUID childId, @Valid @RequestBody Invite input) {
        access.lockAndRequireOwner(actor.id(), childId);
        if (input.role() == Role.OWNER) throw new IllegalArgumentException("Invitations cannot grant ownership");
        var recipients = jdbc.query("SELECT id FROM caregiver_account WHERE email = ?",
            (rs, row) -> rs.getObject("id", UUID.class), input.recipientEmail().trim().toLowerCase(Locale.ROOT));
        if (recipients.isEmpty()) throw new IllegalArgumentException("A registered recipient account is required");
        UUID recipient = recipients.get(0);
        if (jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", Long.class, childId, recipient) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        // A replacement token invalidates prior outstanding invitations for this child/recipient.
        jdbc.update("UPDATE care_circle_invitation SET revoked_at = ? WHERE child_id = ? AND recipient_id = ? AND accepted_at IS NULL AND revoked_at IS NULL",
            now(), childId, recipient);
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID id = UUID.randomUUID(); OffsetDateTime created = now(), expires = created.plusHours(24);
        jdbc.update("INSERT INTO care_circle_invitation (id, child_id, recipient_id, invited_by, role, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            id, childId, recipient, actor.id(), input.role().name(), hash(token), created, expires);
        return new IssuedInvitation(id, token, expires);
    }

    @GetMapping("/children/{childId}/invitations")
    @Transactional
    public List<Invitation> invitations(@AuthenticationPrincipal Caregiver actor, @PathVariable UUID childId) {
        access.lockAndRequireOwner(actor.id(), childId);
        return jdbc.query("SELECT i.id, a.email, i.role, i.expires_at, CASE WHEN i.accepted_at IS NOT NULL THEN 'ACCEPTED' WHEN i.revoked_at IS NOT NULL THEN 'REVOKED' WHEN i.expires_at <= CURRENT_TIMESTAMP THEN 'EXPIRED' ELSE 'PENDING' END AS status FROM care_circle_invitation i JOIN caregiver_account a ON a.id = i.recipient_id WHERE i.child_id = ? ORDER BY i.created_at DESC LIMIT 100",
            (rs, row) -> new Invitation(rs.getObject("id", UUID.class), rs.getString("email"), Role.valueOf(rs.getString("role")), rs.getObject("expires_at", OffsetDateTime.class), rs.getString("status")), childId);
    }

    @PostMapping("/invitations/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void accept(@AuthenticationPrincipal Caregiver actor, @Valid @RequestBody Accept input) {
        // Find the child first, then use the same child-before-invitation lock order as owner operations.
        var found = jdbc.query("SELECT child_id, recipient_id, invited_by, role FROM care_circle_invitation WHERE token_hash = ? AND recipient_id = ?",
            (rs, row) -> new Pending(rs.getObject("child_id", UUID.class), rs.getObject("recipient_id", UUID.class), rs.getObject("invited_by", UUID.class), Role.valueOf(rs.getString("role"))), hash(input.token()), actor.id());
        if (found.isEmpty()) throw unavailable();
        Pending invitation = found.get(0);
        jdbc.queryForList("SELECT id FROM child_profile WHERE id = ? FOR UPDATE", invitation.childId());
        var owners = jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ? AND role = 'OWNER'", Long.class, invitation.childId(), invitation.invitedBy());
        if (owners == 0) throw unavailable();
        int consumed = jdbc.update("UPDATE care_circle_invitation SET accepted_at = ? WHERE token_hash = ? AND recipient_id = ? AND accepted_at IS NULL AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP",
            now(), hash(input.token()), actor.id());
        if (consumed != 1) throw unavailable();
        // Do not silently change an existing member's role with a previously issued token.
        int inserted = jdbc.update("INSERT INTO care_circle_membership (child_id, caregiver_id, role, joined_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
            invitation.childId(), actor.id(), invitation.role().name(), now());
        if (inserted != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    @DeleteMapping("/children/{childId}/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void revokeInvitation(@AuthenticationPrincipal Caregiver actor, @PathVariable UUID childId, @PathVariable UUID invitationId) {
        access.lockAndRequireOwner(actor.id(), childId);
        int changed = jdbc.update("UPDATE care_circle_invitation SET revoked_at = ? WHERE id = ? AND child_id = ? AND accepted_at IS NULL AND revoked_at IS NULL",
            now(), invitationId, childId);
        if (changed != 1) throw unavailable();
    }

    @PutMapping("/children/{childId}/members/{caregiverId}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeRole(@AuthenticationPrincipal Caregiver actor, @PathVariable UUID childId, @PathVariable UUID caregiverId, @Valid @RequestBody ChangeRole input) {
        access.lockAndRequireOwner(actor.id(), childId);
        protectLastOwner(childId, caregiverId, input.role());
        if (jdbc.update("UPDATE care_circle_membership SET role = ? WHERE child_id = ? AND caregiver_id = ?", input.role().name(), childId, caregiverId) != 1) throw unavailable();
        invalidateIssuedInvitations(childId, caregiverId);
    }

    @DeleteMapping("/children/{childId}/members/{caregiverId}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Caregiver actor, @PathVariable UUID childId, @PathVariable UUID caregiverId) {
        access.lockAndRequireOwner(actor.id(), childId);
        protectLastOwner(childId, caregiverId, null);
        if (jdbc.update("DELETE FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?", childId, caregiverId) != 1) throw unavailable();
        invalidateIssuedInvitations(childId, caregiverId);
        jdbc.update("UPDATE care_circle_invitation SET revoked_at = ? WHERE child_id = ? AND recipient_id = ? AND accepted_at IS NULL AND revoked_at IS NULL", now(), childId, caregiverId);
    }

    private void protectLastOwner(UUID childId, UUID caregiverId, Role replacement) {
        Role current = access.requireMember(caregiverId, childId);
        if (current == Role.OWNER && replacement != Role.OWNER && jdbc.queryForObject("SELECT count(*) FROM care_circle_membership WHERE child_id = ? AND role = 'OWNER'", Long.class, childId) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A care circle must retain an owner.");
        }
    }

    private void invalidateIssuedInvitations(UUID childId, UUID caregiverId) {
        jdbc.update("UPDATE care_circle_invitation SET revoked_at = ? WHERE child_id = ? AND invited_by = ? AND accepted_at IS NULL AND revoked_at IS NULL", now(), childId, caregiverId);
    }
    private static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
