package care.tch.beta;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static care.tch.beta.BoundedCredentialProviders.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BoundedCredentialProvidersTest {
    @Test void sharedMonotonicBudgetCannotBeResetByStartingAnotherStage() throws Exception {
        var nanos = new AtomicLong(); var calls = new AtomicInteger();
        try (var runner = new BoundedCredentialProviders(1); var budget = new Budget(Duration.ofSeconds(10), Duration.ofSeconds(9), nanos::get)) {
            String first = runner.call(budget, context -> { calls.incrementAndGet(); nanos.addAndGet(Duration.ofSeconds(8).toNanos()); return "first"; });
            assertThat(first).isEqualTo("first");
            assertUnavailable(() -> runner.call(budget, context -> {
                calls.incrementAndGet(); assertThat(context.remaining()).isLessThanOrEqualTo(Duration.ofSeconds(2));
                nanos.addAndGet(Duration.ofSeconds(3).toNanos()); return "too late";
            }));
            assertUnavailable(() -> runner.call(budget, context -> { calls.incrementAndGet(); return "forbidden"; }));
            assertThat(calls).hasValue(2);
        }
    }

    @Test void timeoutInterruptsCooperativeProviderAndDiscardsItsOutcome() throws Exception {
        var stopped = new CountDownLatch(1);
        try (var runner = new BoundedCredentialProviders(1); var budget = new Budget(Duration.ofSeconds(2), Duration.ofMillis(500))) {
            assertUnavailable(() -> runner.call(budget, context -> {
                try { new CountDownLatch(1).await(); return "unreachable"; } finally { stopped.countDown(); }
            }));
            assertThat(stopped.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(budget.available()).isFalse();
        }
    }

    @Test void cancelledUncooperativeWorkKeepsItsSlotAndCannotCauseReplacementGrowth() throws Exception {
        var started = new CountDownLatch(1); var release = new CountDownLatch(1); var executions = new AtomicInteger();
        var runner = new BoundedCredentialProviders(1); var caller = Executors.newSingleThreadExecutor();
        try (var budget = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(3))) {
            var result = caller.submit(() -> assertUnavailable(() -> runner.call(budget, context -> {
                executions.incrementAndGet(); started.countDown();
                while (release.getCount() != 0) { try { release.await(); } catch (InterruptedException ignored) { /* controlled fixture ignores cancellation */ } }
                return "late result";
            })));
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue(); budget.cancel();
            result.get(2, TimeUnit.SECONDS); // caller finishes before the provider is released
            for (int attempt = 0; attempt < 3; attempt++) try (var next = new Budget(Duration.ofMillis(150), Duration.ofMillis(150))) {
                assertUnavailable(() -> runner.call(next, context -> { executions.incrementAndGet(); return "must not run"; }));
            }
            assertThat(executions).hasValue(1);
        } finally {
            runner.close(); release.countDown(); caller.shutdownNow();
            assertThat(caller.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); assertThat(runner.awaitStopped(Duration.ofSeconds(2))).isTrue();
        }
    }

    @Test void callerInterruptionIsPreservedAndCancelsTheOutstandingProvider() throws Exception {
        var started = new CountDownLatch(1); var stopped = new CountDownLatch(1); var preserved = new AtomicBoolean();
        try (var runner = new BoundedCredentialProviders(1); var budget = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(3))) {
            var caller = new Thread(() -> {
                try {
                    runner.call(budget, context -> { started.countDown(); try { new CountDownLatch(1).await(); return "unreachable"; } finally { stopped.countDown(); } });
                } catch (InterruptedException expected) { preserved.set(Thread.currentThread().isInterrupted()); }
            });
            try {
                caller.start(); assertThat(started.await(2, TimeUnit.SECONDS)).isTrue(); caller.interrupt(); caller.join(2000);
                assertThat(caller.isAlive()).isFalse(); assertThat(preserved).isTrue(); assertThat(stopped.await(2, TimeUnit.SECONDS)).isTrue();
            } finally { caller.interrupt(); budget.cancel(); caller.join(2000); }
        }
    }

    @Test void closingRunnerCancelsAnInFlightWaitWithoutWaitingForProviderShutdown() throws Exception {
        var started = new CountDownLatch(1); var runner = new BoundedCredentialProviders(1); var caller = Executors.newSingleThreadExecutor();
        try (var budget = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(3))) {
            var result = caller.submit(() -> assertUnavailable(() -> runner.call(budget, context -> { started.countDown(); new CountDownLatch(1).await(); return "unreachable"; })));
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue(); runner.close(); result.get(2, TimeUnit.SECONDS);
        } finally { runner.close(); caller.shutdownNow(); assertThat(caller.awaitTermination(2, TimeUnit.SECONDS)).isTrue(); assertThat(runner.awaitStopped(Duration.ofSeconds(2))).isTrue(); }
    }

    @Test void providerExceptionsNeverExposeCausesOrPayloads() {
        try (var runner = new BoundedCredentialProviders(1); var budget = Budget.defaults()) {
            assertUnavailable(() -> runner.call(budget, context -> { throw new Exception("fictional-private-provider-payload"); }));
        }
    }
    private void assertUnavailable(org.junit.jupiter.api.function.Executable work) {
        var error = assertThrows(IllegalStateException.class, work);
        assertThat(error.getMessage()).isEqualTo("Credential provider unavailable"); assertThat(error.getCause()).isNull(); assertThat(error.getSuppressed()).isEmpty();
    }
}
