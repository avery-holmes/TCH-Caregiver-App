package care.tch.beta;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Shared child authorization. Membership, never the original owner_id, grants access. */
@Component
public class CareCircleAccess {
    public enum Role { OWNER, CONTRIBUTOR, VIEWER }
    private final JdbcTemplate jdbc;

    public CareCircleAccess(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Role requireMember(UUID caregiverId, UUID childId) {
        return jdbc.query("SELECT role FROM care_circle_membership WHERE child_id = ? AND caregiver_id = ?",
            (rs, row) -> Role.valueOf(rs.getString("role")), childId, caregiverId).stream()
            .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Call inside a transaction. All profile/photo/membership mutations serialize on the child. */
    public void lockAndRequireOwner(UUID caregiverId, UUID childId) {
        if (jdbc.queryForList("SELECT id FROM child_profile WHERE id = ? FOR UPDATE", childId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (requireMember(caregiverId, childId) != Role.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
