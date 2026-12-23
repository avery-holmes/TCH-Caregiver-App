package care.tch.beta.session;

import org.springframework.jdbc.core.JdbcTemplate;

/** Read-only startup checks; never creates, migrates or grants database objects. */
final class SessionDatabaseChecks {
    static void restricted(JdbcTemplate jdbc, String forbiddenSchema) {
        boolean unsafe = Boolean.TRUE.equals(jdbc.queryForObject("SELECT rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls FROM pg_roles WHERE rolname = current_user", Boolean.class));
        unsafe |= Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_has_role(current_user, 'tch_schema_owner', 'SET')", Boolean.class));
        unsafe |= Boolean.TRUE.equals(jdbc.queryForObject("SELECT has_database_privilege(current_user, current_database(), 'CREATE') OR has_database_privilege(current_user, current_database(), 'TEMP')", Boolean.class));
        unsafe |= Boolean.TRUE.equals(jdbc.queryForObject("SELECT has_schema_privilege(current_user, ?, 'USAGE')", Boolean.class, forbiddenSchema));
        if (unsafe) throw new IllegalStateException("Shared sessions require restricted application/session database identities");
    }
    static void schema(JdbcTemplate jdbc) {
        jdbc.queryForList("SELECT primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time, principal_name FROM tch_sessions.spring_session WHERE false");
        jdbc.queryForList("SELECT session_primary_id, attribute_name, attribute_bytes FROM tch_sessions.spring_session_attributes WHERE false");
        for (String table : new String[]{"tch_sessions.spring_session", "tch_sessions.spring_session_attributes"}) {
            for (String privilege : new String[]{"SELECT", "INSERT", "UPDATE", "DELETE"}) {
                if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT has_table_privilege(current_user, ?, ?)", Boolean.class, table, privilege))) {
                    throw new IllegalStateException("Session schema requires reviewed session-table DML permissions");
                }
            }
        }
    }
    private SessionDatabaseChecks() {}
}
