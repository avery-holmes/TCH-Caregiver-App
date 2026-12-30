package care.tch.beta;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import static care.tch.beta.CredentialEvidenceCollector.*;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** New connection per read-only proof; accepts generated fixture handles, never a URL/password. */
final class DisposableCredentialProbe {
    private final DatabaseRoleFixture fixture;
    private final Intent expected;
    private final Map<VersionRead, DisposableCredentialActivation> versions;
    private final Clock clock;
    DisposableCredentialProbe(DatabaseRoleFixture fixture, Intent expected, Map<VersionRead, DisposableCredentialActivation> versions, Clock clock) {
        this.fixture = fixture; this.expected = expected; this.versions = Map.copyOf(versions); this.clock = clock;
    }
    Probe probe(Intent request) {
        Instant started = clock.instant();
        boolean verified = false;
        try {
            if (!expected.equals(request) || !fixture.database.equals(expected.binding().database())) throw rejected();
            var credential = versions.get(request.pendingRead());
            if (credential == null) throw rejected();
            boolean session = request.binding().slot().startsWith("tch_session_");
            try (var connection = credential.connect()) {
                connection.setReadOnly(true);
                try (var statement = connection.prepareStatement("""
                    SELECT current_database() = ?, current_user = ?, has_schema_privilege(current_user, ?, 'USAGE'),
                        NOT has_schema_privilege(current_user, ?, 'USAGE'),
                        NOT EXISTS (SELECT FROM pg_roles WHERE rolname = current_user
                            AND (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)),
                        NOT pg_has_role(current_user, 'tch_schema_owner', 'SET'),
                        (SELECT count(*) = 1 AND bool_and(parent.rolname = ? AND m.inherit_option AND NOT m.set_option AND NOT m.admin_option)
                         FROM pg_auth_members m JOIN pg_roles child ON child.oid = m.member
                         JOIN pg_roles parent ON parent.oid = m.roleid WHERE child.rolname = current_user)
                    """)) {
                    statement.setQueryTimeout(2);
                    statement.setString(1, fixture.database); statement.setString(2, request.binding().slot());
                    statement.setString(3, session ? "tch_sessions" : "public"); statement.setString(4, session ? "public" : "tch_sessions");
                    statement.setString(5, session ? "tch_session_runtime" : "tch_runtime");
                    try (var row = statement.executeQuery()) {
                        verified = row.next() && row.getBoolean(1) && row.getBoolean(2) && row.getBoolean(3) && row.getBoolean(4)
                            && row.getBoolean(5) && row.getBoolean(6) && row.getBoolean(7);
                    }
                }
            }
        } catch (Exception failure) { verified = false; }
        return new Probe(expected.binding(), expected.pendingRead(), verified, started);
    }
    @Override public String toString() { return "DisposableCredentialProbe[redacted]"; }
}
