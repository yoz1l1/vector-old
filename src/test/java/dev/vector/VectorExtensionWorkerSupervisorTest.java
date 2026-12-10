package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerSupervisorTest {
    @TempDir Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "worker_test", "Worker test", "1.0.0", Map.of("hud_notify", "HUD notification")));
        assertTrue(VectorExtensionStore.approveExtension("worker_test"));
    }

    @Test
    void refusesToStartUnapprovedOrDisabledExtension() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", false));
        AtomicInteger launches = new AtomicInteger();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launches.incrementAndGet();
            return new FakeProcess();
        });
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.NOT_APPROVED_OR_DISABLED,
                supervisor.start("worker_test", 1L));
        assertEquals(0, launches.get());
    }

    @Test
    void startsOnlyOnceAndRequiresHandshakeBeforeReady() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        AtomicInteger launches = new AtomicInteger();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launches.incrementAndGet();
            return new FakeProcess();
        });
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test", 1L));
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.ALREADY_RUNNING, supervisor.start("worker_test", 2L));
        assertEquals(1, launches.get());
        assertEquals(VectorExtensionWorkerSession.State.HANDSHAKING, supervisor.getState("worker_test"));
        assertTrue(supervisor.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, 3L));
        assertEquals(VectorExtensionWorkerSession.State.READY, supervisor.getState("worker_test"));
    }

    @Test
    void heartbeatTimeoutForceTerminatesAndClosesIncomingQueue() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test", 1L));
        assertTrue(supervisor.acceptHandshake("worker_test", 1, 2L));
        var queue = supervisor.getIncomingQueue("worker_test");
        supervisor.tick(2L + VectorExtensionWorkerSession.DEFAULT_HEARTBEAT_TIMEOUT_NANOS + 1L);
        assertTrue(process.forceDestroyed);
        assertEquals(VectorExtensionWorkerSession.State.FAILED, supervisor.getState("worker_test"));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.CLOSED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "heartbeat", "worker_test", null, new com.google.gson.JsonObject()), 9L));
    }

    @Test
    void unexpectedExitSchedulesBoundedAutomaticRestart() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        AtomicInteger launches = new AtomicInteger();
        FakeProcess first = new FakeProcess();
        FakeProcess second = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id ->
                launches.incrementAndGet() == 1 ? first : second);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test", 1L));
        first.alive = false;
        first.exitCode = 9;
        supervisor.tick(10L);
        assertEquals(1, supervisor.getScheduledRestartCount());
        supervisor.tick(10L + VectorExtensionWorkerRestartPolicy.INITIAL_BACKOFF_NANOS);
        assertEquals(2, launches.get());
        assertEquals(VectorExtensionWorkerSession.State.HANDSHAKING, supervisor.getState("worker_test"));
    }

    @Test
    void userStopDoesNotScheduleAutomaticRestart() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test", 1L));
        assertTrue(supervisor.stop("worker_test", 2L));
        supervisor.tick(2L + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS);
        supervisor.tick(3L + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS);
        assertEquals(0, supervisor.getScheduledRestartCount());
    }

    @Test
    void gracefulStopEscalatesWithoutBlockingAndCleansUpAfterExit() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test", 1L));
        assertTrue(supervisor.stop("worker_test", 2L));
        assertFalse(process.forceDestroyed);
        supervisor.tick(2L + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS);
        assertTrue(process.forceDestroyed);
        process.alive = false;
        process.exitCode = 0;
        supervisor.tick(3L + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS);
        assertNull(supervisor.getState("worker_test"));
    }

    private static final class FakeProcess implements VectorExtensionWorkerSupervisor.WorkerProcess {
        private boolean alive = true;
        private boolean forceDestroyed;
        private int exitCode;

        @Override public boolean isAlive() { return alive; }
        @Override public int exitValue() {
            if (alive) throw new IllegalThreadStateException("still running");
            return exitCode;
        }
        @Override public void destroy() { }
        @Override public void destroyForcibly() { forceDestroyed = true; alive = false; exitCode = 137; }
    }
}
