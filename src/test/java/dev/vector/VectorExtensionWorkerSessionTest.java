package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerSessionTest {
    @Test
    void workerMustCompleteHostOwnedHandshakeBeforeBecomingReady() {
        var session = new VectorExtensionWorkerSession("worker_test", 100L, 50L, 100L);
        assertEquals(VectorExtensionWorkerSession.State.STARTING, session.getState());
        assertTrue(session.processStarted(110L));
        assertFalse(session.acceptHandshake("other_worker", 1, 120L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, session.getState());
    }

    @Test
    void heartbeatRefreshesLivenessAndTimeoutFailsClosed() {
        var session = new VectorExtensionWorkerSession("worker_test", 0L, 50L, 100L);
        assertTrue(session.processStarted(1L));
        assertTrue(session.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 2L));
        assertTrue(session.heartbeat("worker_test", 90L));
        assertFalse(session.checkTimeouts(150L));
        assertTrue(session.checkTimeouts(191L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, session.getState());
        assertNotNull(session.getFailureReason());
    }

    @Test
    void rejectsLateHandshakeAndOutOfOrderHeartbeat() {
        var late = new VectorExtensionWorkerSession("worker_test", 0L, 10L, 100L);
        assertTrue(late.processStarted(1L));
        assertFalse(late.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 12L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, late.getState());

        var session = new VectorExtensionWorkerSession("worker_test", 0L, 10L, 100L);
        assertTrue(session.processStarted(1L));
        assertTrue(session.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 2L));
        assertFalse(session.heartbeat("worker_test", 1L));
    }

    @Test
    void rejectsHandshakeAndTimeoutChecksWithClockBeforeProcessStart() {
        var session = new VectorExtensionWorkerSession("worker_test", 0L, 10L, 20L);
        assertTrue(session.processStarted(100L));
        assertFalse(session.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 99L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, session.getState());

        var second = new VectorExtensionWorkerSession("worker_test", 0L, 10L, 20L);
        assertTrue(second.processStarted(100L));
        assertFalse(second.checkTimeouts(99L));
        assertEquals(VectorExtensionWorkerSession.State.HANDSHAKING, second.getState());
    }

    @Test
    void heartbeatTimeoutRejectsAtExactDeadline() {
        var session = new VectorExtensionWorkerSession("worker_test", 0L, 10L, 20L);
        assertTrue(session.processStarted(1L));
        assertTrue(session.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 2L));
        assertTrue(session.checkTimeouts(22L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, session.getState());
    }

    @Test
    void gracefulStopRequiresSuccessfulProcessExit() {
        var session = new VectorExtensionWorkerSession("worker_test", 0L);
        assertTrue(session.processStarted(1L));
        assertTrue(session.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 2L));
        assertTrue(session.requestStop());
        assertTrue(session.processExited(0));
        assertEquals(VectorExtensionWorkerSession.State.STOPPED, session.getState());
    }

    @Test
    void unexpectedProcessExitIsFailure() {
        var session = new VectorExtensionWorkerSession("worker_test", 0L);
        assertTrue(session.processStarted(1L));
        assertTrue(session.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 2L));
        assertTrue(session.processExited(7));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, session.getState());
    }

    @Test
    void handshakeTimeoutStartsWhenProcessStartsNotWhenSessionIsCreated() {
        var delayedLaunch = new VectorExtensionWorkerSession("worker_test", 0L, 50L, 100L);
        assertTrue(delayedLaunch.processStarted(1_000L));
        assertTrue(delayedLaunch.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 1_049L));

        var exactDeadline = new VectorExtensionWorkerSession("worker_test", 0L, 50L, 100L);
        assertTrue(exactDeadline.processStarted(2_000L));
        assertFalse(exactDeadline.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 2_050L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, exactDeadline.getState());

        var timeoutCheck = new VectorExtensionWorkerSession("worker_test", 0L, 50L, 100L);
        assertTrue(timeoutCheck.processStarted(3_000L));
        assertTrue(timeoutCheck.checkTimeouts(3_050L));
        assertEquals(VectorExtensionWorkerSession.State.FAILED, timeoutCheck.getState());
    }
}
