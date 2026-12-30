package care.tch.beta;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import care.tch.beta.AccountStore.Caregiver;
import care.tch.beta.CareCircleAccess.Role;

/** Child scope and role are derived from the authenticated account's membership. */
@RestController
@RequestMapping("/api/children")
public class ChildProfiles {
    private final JdbcTemplate jdbc;
    private final CareCircleAccess access;

    public ChildProfiles(JdbcTemplate jdbc, CareCircleAccess access) { this.jdbc = jdbc; this.access = access; }

    public record Child(UUID id, String displayName, LocalDate birthDate, String timeZone,
                        String careSummary, long revision, boolean hasPhoto, Role role) {}

    public record Details(@NotBlank @Size(max = 80) String displayName,
                          @PastOrPresent LocalDate birthDate,
                          @NotBlank @Size(max = 80) String timeZone,
                          @Size(max = 2000) String careSummary) {}

    public record Update(@Valid Details details, @Positive long revision) {}

    @GetMapping
    public List<Child> list(@AuthenticationPrincipal Caregiver owner) {
        return jdbc.query("SELECT c.id, display_name, birth_date, time_zone, care_summary, revision, photo IS NOT NULL AS has_photo, m.role FROM child_profile c JOIN care_circle_membership m ON m.child_id = c.id WHERE m.caregiver_id = ? ORDER BY c.display_name, c.id",
                (rs, row) -> new Child(rs.getObject("id", UUID.class), rs.getString("display_name"),
                        rs.getObject("birth_date", LocalDate.class), rs.getString("time_zone"),
                        rs.getString("care_summary"), rs.getLong("revision"), rs.getBoolean("has_photo"), Role.valueOf(rs.getString("role"))), owner.id());
    }

    @PostMapping
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public Child create(@AuthenticationPrincipal Caregiver owner, @Valid @RequestBody Details input) {
        validate(input);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO child_profile (id, owner_id, display_name, birth_date, time_zone, care_summary, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, owner.id(), input.displayName().trim(), input.birthDate(), input.timeZone(), summary(input), OffsetDateTime.now(ZoneOffset.UTC));
        jdbc.update("INSERT INTO care_circle_membership (child_id, caregiver_id, role, joined_at) VALUES (?, ?, 'OWNER', ?)",
                id, owner.id(), OffsetDateTime.now(ZoneOffset.UTC));
        return require(owner.id(), id);
    }

    @PutMapping("/{id}")
    @Transactional
    public Child update(@AuthenticationPrincipal Caregiver owner, @PathVariable UUID id,
                        @Valid @RequestBody Update input) {
        if (input.details() == null) throw new IllegalArgumentException("Missing profile details");
        validate(input.details());
        access.lockAndRequireOwner(owner.id(), id);
        int changed = jdbc.update("UPDATE child_profile SET display_name = ?, birth_date = ?, time_zone = ?, care_summary = ?, revision = revision + 1, updated_at = ? WHERE id = ? AND revision = ?",
                input.details().displayName().trim(), input.details().birthDate(), input.details().timeZone(),
                summary(input.details()), OffsetDateTime.now(ZoneOffset.UTC), id, input.revision());
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Reload the profile before editing.");
        return require(owner.id(), id);
    }

    Child require(UUID ownerId, UUID childId) {
        return jdbc.query("SELECT c.id, display_name, birth_date, time_zone, care_summary, revision, photo IS NOT NULL AS has_photo, m.role FROM child_profile c JOIN care_circle_membership m ON m.child_id = c.id WHERE c.id = ? AND m.caregiver_id = ?",
                (rs, row) -> new Child(rs.getObject("id", UUID.class), rs.getString("display_name"),
                        rs.getObject("birth_date", LocalDate.class), rs.getString("time_zone"),
                        rs.getString("care_summary"), rs.getLong("revision"), rs.getBoolean("has_photo"), Role.valueOf(rs.getString("role"))), childId, ownerId)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static void validate(Details input) {
        if (input.displayName().isBlank()) throw new IllegalArgumentException("Missing display name");
        try { ZoneId.of(input.timeZone()); }
        catch (java.time.DateTimeException ex) { throw new IllegalArgumentException("Invalid timezone"); }
    }

    private static String summary(Details input) { return input.careSummary() == null ? "" : input.careSummary().trim(); }
}
