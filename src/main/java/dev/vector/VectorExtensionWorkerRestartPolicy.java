package dev.vector;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Deterministic restart throttle for a future worker supervisor.
 *
 * It limits repeated crash relaunches and uses monotonic-time exponential
 * backoff. It does not launch or terminate processes itself.
 */
public final class VectorExtensionWorkerRestartPolicy {
    public static final int MAX_RESTARTS_PER_WINDOW = 3;
    public static final long RESTART_WINDOW_NANOS = 300_000_000_000L;
    public static final long STABLE_RUNTIME_NANOS = 60_000_000_000L;
    public static final long INITIAL_BACKOFF_NANOS = 1_000_000_000L;
    public static final long MAX_BACKOFF_NANOS = 30_000_000_000L;

    private final Deque<Long> failures = new ArrayDeque<>();
    private long processStartedAtNanos = Long.MIN_VALUE;

    public synchronized void processStarted(long nowNanos) {
        processStartedAtNanos = nowNanos;
    }

    /** Returns the required delay, or -1 when the restart budget is exhausted. */
    public synchronized long recordFailure(long nowNanos) {
        prune(nowNanos);
        if (failures.size() >= MAX_RESTARTS_PER_WINDOW) return -1L;

        failures.addLast(nowNanos);
        int exponent = Math.max(0, failures.size() - 1);
        long delay = INITIAL_BACKOFF_NANOS;
        for (int i = 0; i < exponent && delay < MAX_BACKOFF_NANOS; i++) {
            delay = Math.min(MAX_BACKOFF_NANOS, delay * 2L);
        }
        processStartedAtNanos = Long.MIN_VALUE;
        return delay;
    }

    /** A sufficiently long healthy run clears the crash history. */
    public synchronized void markHealthy(long nowNanos) {
        if (processStartedAtNanos != Long.MIN_VALUE
                && nowNanos >= processStartedAtNanos
                && nowNanos - processStartedAtNanos >= STABLE_RUNTIME_NANOS) {
            failures.clear();
        }
    }

    public synchronized int recentFailureCount(long nowNanos) {
        prune(nowNanos);
        return failures.size();
    }

    private void prune(long nowNanos) {
        while (!failures.isEmpty()) {
            long oldest = failures.peekFirst();
            if (nowNanos < oldest || nowNanos - oldest < RESTART_WINDOW_NANOS) break;
            failures.removeFirst();
        }
    }
}
