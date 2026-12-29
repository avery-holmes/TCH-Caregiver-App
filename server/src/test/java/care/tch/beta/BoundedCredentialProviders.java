package care.tch.beta;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import static care.tch.beta.CredentialEvidenceCollector.*;
import static care.tch.beta.CredentialRecoveryPlan.*;

/** Read-only provider wait/capacity boundary; no forceful thread termination or retry loop. */
final class BoundedCredentialProviders implements AutoCloseable {
    static final BoundedCredentialProviders SHARED = new BoundedCredentialProviders(2);
    interface Providers {
        Labels labels(Binding binding, CallContext context) throws Exception;
        Version version(VersionRead request, CallContext context) throws Exception;
        Probe probe(Intent intent, CallContext context) throws Exception;
        static Providers adapt(Sources source) {
            return new Providers() {
                public Labels labels(Binding binding, CallContext context) throws Exception { return source.labels(binding); }
                public Version version(VersionRead request, CallContext context) throws Exception { return source.version(request); }
                public Probe probe(Intent intent, CallContext context) throws Exception { return source.probe(intent); }
            };
        }
    }
    interface Work<T> { T run(CallContext context) throws Exception; }
    static final class Budget implements AutoCloseable {
        private final long started, totalNanos, callNanos;
        private final LongSupplier ticker;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicReference<FutureTask<?>> active = new AtomicReference<>();
        Budget(Duration total, Duration perCall) {
            this(total, perCall, System::nanoTime);
        }
        // Deterministic monotonic-time seam for units; normal construction always uses nanoTime.
        Budget(Duration total, Duration perCall, LongSupplier ticker) {
            if (total == null || perCall == null || total.isNegative() || total.isZero() || perCall.isNegative() || perCall.isZero()
                || total.compareTo(Duration.ofSeconds(10)) > 0 || perCall.compareTo(total) > 0 || ticker == null) throw unavailable();
            totalNanos = total.toNanos(); callNanos = perCall.toNanos(); this.ticker = ticker; started = ticker.getAsLong();
        }
        static Budget defaults() { return new Budget(Duration.ofSeconds(6), Duration.ofSeconds(2)); }
        CallContext startCall() { if (!available()) throw unavailable(); return new CallContext(this); }
        boolean available() { return !cancelled.get() && !Thread.currentThread().isInterrupted() && remaining() > 0; }
        private long remaining() { return totalNanos - (ticker.getAsLong() - started); }
        void cancel() { cancelled.set(true); var future = active.get(); if (future != null) future.cancel(true); }
        @Override public void close() { cancel(); }
        @Override public String toString() { return "Budget[redacted]"; }
    }
    static final class CallContext {
        private final Budget budget;
        private final long started, limit;
        private CallContext(Budget budget) { this.budget = budget; started = budget.ticker.getAsLong(); limit = Math.min(budget.callNanos, budget.remaining()); }
        Duration remaining() { return Duration.ofNanos(Math.max(0, remainingNanos())); }
        boolean cancelled() { return budget.cancelled.get() || Thread.currentThread().isInterrupted() || remainingNanos() <= 0; }
        void check() { if (cancelled()) throw unavailable(); }
        private long remainingNanos() { return Math.min(budget.remaining(), limit - (budget.ticker.getAsLong() - started)); }
        @Override public String toString() { return "CallContext[redacted]"; }
    }

    private final ThreadPoolExecutor executor;
    private final java.util.Set<FutureTask<?>> pending = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();
    BoundedCredentialProviders(int capacity) {
        if (capacity < 1 || capacity > 2) throw unavailable();
        executor = new ThreadPoolExecutor(capacity, capacity, 1, TimeUnit.SECONDS, new ArrayBlockingQueue<>(capacity), work -> {
            var thread = new Thread(work, "tch-provider-rehearsal"); thread.setDaemon(true); return thread;
        }, new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
    }
    Sources bind(Providers providers, Budget budget) {
        return new Sources() {
            public Labels labels(Binding binding) throws Exception { return call(budget, context -> providers.labels(binding, context)); }
            public Version version(VersionRead request) throws Exception { return call(budget, context -> providers.version(request, context)); }
            public Probe probe(Intent intent) throws Exception { return call(budget, context -> providers.probe(intent, context)); }
        };
    }
    <T> T call(Budget budget, Work<T> work) throws InterruptedException {
        if (closed.get() || budget == null || !budget.available()) throw unavailable();
        var context = budget.startCall(); context.check();
        var future = new FutureTask<T>(() -> { context.check(); T value = work.run(context); context.check(); return value; });
        if (!budget.active.compareAndSet(null, future)) { future.cancel(true); throw unavailable(); }
        try {
            pending.add(future);
            context.check(); if (closed.get()) throw unavailable(); executor.execute(future);
            long remaining = context.remainingNanos(); if (remaining <= 0) throw new TimeoutException();
            T value = future.get(remaining, TimeUnit.NANOSECONDS); context.check(); if (closed.get()) throw unavailable(); return value;
        } catch (InterruptedException interrupted) {
            budget.cancel(); Thread.currentThread().interrupt(); throw interrupted;
        } catch (ExecutionException | RejectedExecutionException | TimeoutException | CancellationException failure) {
            budget.cancel(); throw unavailable();
        } catch (RuntimeException failure) {
            budget.cancel(); throw unavailable();
        } finally {
            future.cancel(true); executor.remove(future); pending.remove(future); budget.active.compareAndSet(future, null);
        }
    }
    @Override public void close() {
        closed.set(true);
        pending.forEach(future -> future.cancel(true));
        for (var queued : executor.shutdownNow()) if (queued instanceof FutureTask<?> future) future.cancel(true);
    }
    boolean awaitStopped(Duration timeout) throws InterruptedException { return executor.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS); }
    private static IllegalStateException unavailable() { return new IllegalStateException("Credential provider unavailable"); }
}
