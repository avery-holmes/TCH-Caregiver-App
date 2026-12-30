package care.tch.beta;

import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** Test-only gate: prove all requests reached a database lock before releasing them. */
final class PostgresRace {
    private PostgresRace() {}

    static List<Integer> atChildLock(JdbcTemplate jdbc, String child, List<Callable<Integer>> operations) throws Exception {
        var pool = Executors.newFixedThreadPool(operations.size());
        List<Future<Integer>> futures = new ArrayList<>();
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            int blocker;
            try (var statement = gate.createStatement(); var result = statement.executeQuery("SELECT pg_backend_pid()")) {
                result.next(); blocker = result.getInt(1);
            }
            try (var statement = gate.prepareStatement("SELECT id FROM child_profile WHERE id = ? FOR UPDATE")) {
                statement.setObject(1, UUID.fromString(child));
                try (var result = statement.executeQuery()) { assertThat(result.next()).isTrue(); }
            }
            try {
                for (var operation : operations) futures.add(pool.submit(operation));
                awaitBlockedRequests(jdbc, blocker, operations.size());
            } finally {
                // Release even on a failed assertion, so worker cleanup cannot wait on this gate.
                gate.rollback();
            }
            List<Integer> statuses = new ArrayList<>();
            for (var future : futures) statuses.add(future.get(20, TimeUnit.SECONDS));
            return statuses;
        } finally {
            futures.forEach(future -> future.cancel(true));
            pool.shutdownNow();
            assertThat(pool.awaitTermination(15, TimeUnit.SECONDS)).as("database workers terminated").isTrue();
        }
    }

    private static void awaitBlockedRequests(JdbcTemplate jdbc, int blocker, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        long observed;
        do {
            // Include indirect waiters: PostgreSQL can queue one worker behind another.
            observed = jdbc.queryForObject("""
                WITH RECURSIVE waiting(pid) AS (
                    SELECT pid FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))
                    UNION
                    SELECT activity.pid FROM pg_stat_activity activity
                    JOIN waiting blocked ON blocked.pid = ANY(pg_blocking_pids(activity.pid))
                ) SELECT count(*) FROM waiting
                """, Long.class, blocker);
            if (observed == expected) return;
            if (Thread.interrupted()) throw new InterruptedException("Interrupted waiting for database workers");
            LockSupport.parkNanos(Duration.ofMillis(20).toNanos());
        } while (System.nanoTime() < deadline);
        assertThat(observed).as("requests observed waiting for the held child lock").isEqualTo(expected);
    }
}
