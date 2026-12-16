package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerRestartPolicyTest {
    @Test
    void appliesExponentialBackoffAndStopsAfterRestartBudget() {
        var policy = new VectorExtensionWorkerRestartPolicy();
        assertEquals(1_000_000_000L, policy.recordFailure(1L));
        assertEquals(2_000_000_000L, policy.recordFailure(2L));
        assertEquals(4_000_000_000L, policy.recordFailure(3L));
        assertEquals(-1L, policy.recordFailure(4L));
        assertEquals(3, policy.recentFailureCount(4L));
    }

    @Test
    void oldFailuresLeaveTheSlidingWindow() {
        var policy = new VectorExtensionWorkerRestartPolicy();
        policy.recordFailure(1L);
        long afterWindow = 1L + VectorExtensionWorkerRestartPolicy.RESTART_WINDOW_NANOS;
        assertEquals(1_000_000_000L, policy.recordFailure(afterWindow));
        assertEquals(1, policy.recentFailureCount(afterWindow));
    }

    @Test
    void stableRuntimeResetsCrashHistory() {
        var policy = new VectorExtensionWorkerRestartPolicy();
        policy.recordFailure(1L);
        policy.processStarted(10L);
        policy.markHealthy(10L + VectorExtensionWorkerRestartPolicy.STABLE_RUNTIME_NANOS);
        assertEquals(0, policy.recentFailureCount(10L
                + VectorExtensionWorkerRestartPolicy.STABLE_RUNTIME_NANOS));
        assertEquals(1_000_000_000L, policy.recordFailure(20L
                + VectorExtensionWorkerRestartPolicy.STABLE_RUNTIME_NANOS));
    }

    @Test
    void shortRuntimeDoesNotResetCrashHistory() {
        var policy = new VectorExtensionWorkerRestartPolicy();
        policy.recordFailure(1L);
        policy.processStarted(10L);
        policy.markHealthy(10L + VectorExtensionWorkerRestartPolicy.STABLE_RUNTIME_NANOS - 1L);
        assertEquals(1, policy.recentFailureCount(20L));
    }
}
