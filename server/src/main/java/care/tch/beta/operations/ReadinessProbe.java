package care.tch.beta.operations;

import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.jdbc.core.JdbcTemplate;

/** No rows, credentials, identifiers or exception details are returned or logged. */
final class ReadinessProbe {
    private final JdbcTemplate application, sessions;
    private final ApplicationAvailability availability;
    ReadinessProbe(JdbcTemplate application, JdbcTemplate sessions, ApplicationAvailability availability) {
        this.application = application; this.sessions = sessions; this.availability = availability;
    }
    boolean ready() {
        if (availability.getReadinessState() != ReadinessState.ACCEPTING_TRAFFIC) return false;
        try {
            application.queryForList("SELECT id FROM public.caregiver_account WHERE false");
            sessions.queryForList("SELECT session_id FROM tch_sessions.spring_session WHERE false");
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }
}
