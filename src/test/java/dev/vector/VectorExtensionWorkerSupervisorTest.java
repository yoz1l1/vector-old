package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerSupervisorTest {
    @TempDir Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
        VectorExtensionManager.initialize(gameDirectory);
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
                supervisor.start("worker_test"));
        assertEquals(0, launches.get());
    }

    @Test
    void capsNumberOfConcurrentWorkerProcesses() {
        AtomicInteger launches = new AtomicInteger();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launches.incrementAndGet();
            return new FakeProcess();
        });
        for (String id : new String[]{"worker_one", "worker_two", "worker_three"}) {
            assertTrue(VectorExtensionStore.registerPendingExtension(
                    id, id, "1.0.0", Map.of("hud_notify", "HUD notification")));
            assertTrue(VectorExtensionStore.approveExtension(id));
            assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start(id));
        }
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "worker_four", "worker_four", "1.0.0", Map.of("hud_notify", "HUD notification")));
        assertTrue(VectorExtensionStore.approveExtension("worker_four"));
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.LIMIT_REACHED, supervisor.start("worker_four"));
        assertEquals(VectorExtensionWorkerSupervisor.MAX_ACTIVE_WORKERS, launches.get());
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void rejectsWrongIdentityAndWorkerOnlyMessagesOnHostToWorkerChannel() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        var supervisor = new VectorExtensionWorkerSupervisor(id -> new FakeProcess());
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));

        assertFalse(supervisor.sendToWorker("worker_test", new VectorExtensionWorkerProtocol.Message(
                "shutdown", "worker_other", null, new JsonObject())));
        assertFalse(supervisor.sendToWorker("worker_test", new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "req_1", new JsonObject())));
        assertEquals(VectorExtensionWorkerSession.State.HANDSHAKING, supervisor.getState("worker_test"));
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void startsOnlyOnceAndRequiresHandshakeBeforeReady() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        AtomicInteger launches = new AtomicInteger();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launches.incrementAndGet();
            return new FakeProcess();
        });
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.ALREADY_RUNNING, supervisor.start("worker_test"));
        assertEquals(1, launches.get());
        assertEquals(VectorExtensionWorkerSession.State.HANDSHAKING, supervisor.getState("worker_test"));
        assertTrue(supervisor.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, System.nanoTime()));
        assertEquals(VectorExtensionWorkerSession.State.READY, supervisor.getState("worker_test"));
    }

    @Test
    void heartbeatTimeoutForceTerminatesAndClosesIncomingQueue() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        long readyAt = System.nanoTime();
        assertTrue(supervisor.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, readyAt));
        var queue = supervisor.getIncomingQueue("worker_test");
        supervisor.tick(readyAt + VectorExtensionWorkerSession.DEFAULT_HEARTBEAT_TIMEOUT_NANOS + 1L);
        assertTrue(process.forceDestroyed);
        assertEquals(VectorExtensionWorkerSession.State.FAILED, supervisor.getState("worker_test"));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.CLOSED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "heartbeat", "worker_test", null, new com.google.gson.JsonObject()), 9L));
    }

    @Test
    void asynchronousLaunchDoesNotBlockSupervisorTick() throws Exception {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        CountDownLatch launcherEntered = new CountDownLatch(1);
        CountDownLatch allowLaunchToFinish = new CountDownLatch(1);
        CountDownLatch callbackFinished = new CountDownLatch(1);
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launcherEntered.countDown();
            if (!allowLaunchToFinish.await(3, TimeUnit.SECONDS)) throw new IllegalStateException("test timeout");
            return new FakeProcess();
        });
        java.util.concurrent.atomic.AtomicReference<VectorExtensionWorkerSupervisor.StartResult> result =
                new java.util.concurrent.atomic.AtomicReference<>();
        supervisor.startAsync("worker_test", value -> {
            result.set(value);
            callbackFinished.countDown();
        });
        assertTrue(launcherEntered.await(2, TimeUnit.SECONDS));
        assertTrue(supervisor.isLaunching("worker_test"));
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> supervisor.tick(System.nanoTime()));
        allowLaunchToFinish.countDown();
        assertTrue(callbackFinished.await(2, TimeUnit.SECONDS));
        assertFalse(supervisor.isLaunching("worker_test"));
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, result.get());
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void destroysProcessIfPermissionIsRevokedWhileLaunchIsInProgress() throws Exception {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        CountDownLatch launcherEntered = new CountDownLatch(1);
        CountDownLatch allowLaunchToFinish = new CountDownLatch(1);
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launcherEntered.countDown();
            if (!allowLaunchToFinish.await(3, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test timeout");
            }
            return process;
        });
        AtomicInteger callbackCount = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<VectorExtensionWorkerSupervisor.StartResult> result =
                new java.util.concurrent.atomic.AtomicReference<>();
        supervisor.startAsync("worker_test", value -> {
            result.set(value);
            callbackCount.incrementAndGet();
        });

        assertTrue(launcherEntered.await(2, TimeUnit.SECONDS));
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", false));
        allowLaunchToFinish.countDown();

        long deadline = System.nanoTime() + 2_000_000_000L;
        while (callbackCount.get() == 0 && System.nanoTime() < deadline) Thread.sleep(5L);
        assertEquals(1, callbackCount.get());
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.NOT_APPROVED_OR_DISABLED, result.get());
        assertFalse(process.alive, "A process launched after revocation must be destroyed before registration.");
        assertNull(supervisor.getState("worker_test"));
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void reportsLaunchFailureWithoutRegisteringAWorker() throws Exception {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        CountDownLatch callbackFinished = new CountDownLatch(1);
        AtomicInteger launches = new AtomicInteger();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launches.incrementAndGet();
            throw new java.io.IOException("simulated launch failure");
        });
        java.util.concurrent.atomic.AtomicReference<VectorExtensionWorkerSupervisor.StartResult> result =
                new java.util.concurrent.atomic.AtomicReference<>();
        supervisor.startAsync("worker_test", value -> {
            result.set(value);
            callbackFinished.countDown();
        });

        assertTrue(callbackFinished.await(2, TimeUnit.SECONDS));
        assertEquals(1, launches.get());
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.LAUNCH_FAILED, result.get());
        assertNull(supervisor.getState("worker_test"));
        assertEquals(1, supervisor.getScheduledRestartCount());
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void launchesRealStandaloneWorkerAndCompletesHandshakeAndShutdown() throws Exception {
        assertTimeoutPreemptively(Duration.ofSeconds(12), () -> {
            var supervisor = new VectorExtensionWorkerSupervisor(
                    new VectorExtensionWorkerProcessLauncher(gameDirectory));
            try {
                assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED,
                        supervisor.start("worker_test"));

                long handshakeDeadline = System.nanoTime() + 5_000_000_000L;
                while (supervisor.getState("worker_test") == VectorExtensionWorkerSession.State.HANDSHAKING
                        && System.nanoTime() < handshakeDeadline) {
                    supervisor.tick(System.nanoTime());
                    Thread.sleep(10L);
                }
                assertEquals(VectorExtensionWorkerSession.State.READY, supervisor.getState("worker_test"));
                assertTrue(supervisor.stop("worker_test", System.nanoTime()));

                long stopDeadline = System.nanoTime() + 5_000_000_000L;
                while (supervisor.getState("worker_test") != VectorExtensionWorkerSession.State.STOPPED
                        && supervisor.getState("worker_test") != VectorExtensionWorkerSession.State.FAILED
                        && System.nanoTime() < stopDeadline) {
                    supervisor.tick(System.nanoTime());
                    Thread.sleep(10L);
                }
                assertEquals(VectorExtensionWorkerSession.State.STOPPED, supervisor.getState("worker_test"));
                assertEquals(0, supervisor.getScheduledRestartCount());
            } finally {
                supervisor.shutdown(System.nanoTime());
            }
        });
    }

    @Test
    void revokingExtensionMasterPermissionRequestsWorkerShutdownOnNextTick() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        assertTrue(supervisor.acceptHandshake("worker_test",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, System.nanoTime()));

        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", false));
        supervisor.tick(System.nanoTime());

        assertEquals(VectorExtensionWorkerSession.State.STOPPING, supervisor.getState("worker_test"));
        assertTrue(process.alive, "The supervisor should first request graceful shutdown.");
        assertEquals(0, supervisor.getScheduledRestartCount());
        supervisor.shutdown(System.nanoTime());
        assertFalse(process.alive);
    }

    @Test
    void recordsAuthorizationRevocationOnlyOnceAcrossTicks() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        assertTrue(supervisor.acceptHandshake("worker_test",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, System.nanoTime()));
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", false));

        long now = System.nanoTime();
        supervisor.tick(now);
        supervisor.tick(now + 1_000_000L);
        supervisor.tick(now + 2_000_000L);

        try {
            String log = java.nio.file.Files.readString(VectorExtensionManager.getLogFile());
            assertEquals(1, log.split("Worker останавливается:", -1).length - 1);
        } catch (java.io.IOException exception) {
            throw new AssertionError("Could not read extension audit log", exception);
        }
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void stopsWorkerWhenApprovedPackageIntegrityChanges() throws Exception {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        assertTrue(supervisor.acceptHandshake("worker_test",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, System.nanoTime()));

        Path extensionDirectory = VectorExtensionStore.getExtensionDirectory("worker_test");
        Path manifestPath = extensionDirectory.resolve("manifest.json");
        JsonObject manifest = com.google.gson.JsonParser.parseString(
                java.nio.file.Files.readString(manifestPath)).getAsJsonObject();
        JsonObject files = new JsonObject();
        files.addProperty("automation.json", "0".repeat(64));
        manifest.add("files", files);
        java.nio.file.Files.writeString(manifestPath, manifest.toString());

        supervisor.tick(System.nanoTime());
        assertEquals(VectorExtensionWorkerSession.State.STOPPING, supervisor.getState("worker_test"));
        assertTrue(process.alive, "Integrity failure should request graceful shutdown before force termination.");
        assertEquals(0, supervisor.getScheduledRestartCount());
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void supervisorDispatchesQueuedRequestsAndRechecksPermissionAtExecution() {
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("worker_test", "hud_notify", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        assertTrue(supervisor.acceptHandshake("worker_test", VectorExtensionWorkerProtocol.PROTOCOL_VERSION, System.nanoTime()));

        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", "Первая проверка");
        var request = new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "request_01", payload);
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                supervisor.getIncomingQueue("worker_test").offer(request, 3L));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("worker_test", "hud_notify", false));

        java.util.List<String> notices = new java.util.ArrayList<>();
        java.util.List<VectorExtensionWorkerProtocol.Message> responses = new java.util.ArrayList<>();
        assertEquals(1, supervisor.dispatchIncoming("worker_test", 4L, notices::add, responses::add));
        assertTrue(notices.isEmpty());
        assertEquals(1, responses.size());
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());
    }

    @Test
    void unexpectedExitSchedulesBoundedAutomaticRestart() throws Exception {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        AtomicInteger launches = new AtomicInteger();
        FakeProcess first = new FakeProcess();
        FakeProcess second = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id ->
                launches.incrementAndGet() == 1 ? first : second);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        first.alive = false;
        first.exitCode = 9;
        long failureAt = System.nanoTime();
        supervisor.tick(failureAt);
        assertEquals(VectorExtensionWorkerSession.State.FAILED, supervisor.getState("worker_test"),
                "The UI should retain the last terminal failure after the process entry is cleaned up.");
        assertEquals(1, supervisor.getScheduledRestartCount());
        supervisor.tick(failureAt + VectorExtensionWorkerRestartPolicy.INITIAL_BACKOFF_NANOS);
        long restartDeadline = System.nanoTime() + 2_000_000_000L;
        while (launches.get() < 2 && System.nanoTime() < restartDeadline) Thread.sleep(10L);
        assertEquals(2, launches.get());
        assertEquals(VectorExtensionWorkerSession.State.HANDSHAKING, supervisor.getState("worker_test"));
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void userStopDoesNotScheduleAutomaticRestart() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        long stopAt = System.nanoTime();
        assertTrue(supervisor.stop("worker_test", stopAt));
        supervisor.tick(stopAt + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS);
        supervisor.tick(stopAt + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS + 1L);
        assertEquals(0, supervisor.getScheduledRestartCount());
    }

    @Test
    void gracefulStopEscalatesWithoutBlockingAndCleansUpAfterExit() {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED, supervisor.start("worker_test"));
        long stopAt = System.nanoTime();
        assertTrue(supervisor.stop("worker_test", stopAt));
        assertFalse(process.forceDestroyed);
        supervisor.tick(stopAt + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS);
        assertTrue(process.forceDestroyed);
        process.alive = false;
        process.exitCode = 0;
        supervisor.tick(stopAt + VectorExtensionWorkerSupervisor.STOP_GRACE_NANOS + 1L);
        assertEquals(VectorExtensionWorkerSession.State.STOPPED, supervisor.getState("worker_test"));
    }

    @Test
    void refusesToLaunchWorkerWhenPackageIntegrityCheckFails() throws Exception {
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", true));
        Path directory = VectorExtensionStore.getExtensionDirectory("worker_test");
        Path automation = directory.resolve("automation.json");
        java.nio.file.Files.writeString(automation, "{\"test\":true}");
        Path manifestPath = directory.resolve("manifest.json");
        JsonObject manifest = com.google.gson.JsonParser.parseString(
                java.nio.file.Files.readString(manifestPath)).getAsJsonObject();
        JsonObject files = new JsonObject();
        files.addProperty("automation.json", "0".repeat(64));
        manifest.add("files", files);
        java.nio.file.Files.writeString(manifestPath, manifest.toString());

        AtomicInteger launches = new AtomicInteger();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> {
            launches.incrementAndGet();
            return new FakeProcess();
        });

        assertEquals(VectorExtensionWorkerSupervisor.StartResult.NOT_APPROVED_OR_DISABLED,
                supervisor.start("worker_test"));
        assertEquals(0, launches.get());
        supervisor.shutdown(System.nanoTime());
    }


    @Test
    void sendsOnlyPermissionGrantedPlayerSnapshotsAtBoundedRate() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "snapshot_worker", "Snapshot worker", "1.0.0",
                Map.of("player_status_read", "Read limited player status.")));
        assertTrue(VectorExtensionStore.approveExtension("snapshot_worker"));
        assertTrue(VectorPermissionStore.setExtensionEnabled("snapshot_worker", true));

        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED,
                supervisor.start("snapshot_worker"));
        long start = System.nanoTime();
        assertTrue(supervisor.acceptHandshake("snapshot_worker",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, start));

        var snapshot = new VectorExtensionSnapshot(17, 18.0f, 64);
        assertFalse(supervisor.sendPlayerSnapshot("snapshot_worker", snapshot, start),
                "Snapshot delivery must be denied before the dedicated grant.");

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_worker", "player_status_read", true));
        com.google.gson.JsonObject subscribePayload = new com.google.gson.JsonObject();
        subscribePayload.addProperty("capability", "player_snapshot_subscribe");
        subscribePayload.addProperty("message", "subscribe");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                supervisor.getIncomingQueue("snapshot_worker").offer(
                        new VectorExtensionWorkerProtocol.Message(
                                "capability_request", "snapshot_worker", "subscribe_1", subscribePayload), start));
        assertEquals(1, supervisor.dispatchIncoming("snapshot_worker", start,
                ignored -> fail("No HUD notification expected"), ignored -> {}));
        assertTrue(supervisor.sendPlayerSnapshot("snapshot_worker", snapshot, start));
        assertFalse(supervisor.sendPlayerSnapshot("snapshot_worker", snapshot, start + 100_000_000L),
                "Snapshot events must be rate-limited.");
        assertTrue(supervisor.sendPlayerSnapshot("snapshot_worker", snapshot, start + 500_000_000L));

        JsonObject statusPayload = VectorExtensionWorkerSupervisor.buildPlayerSnapshotPayload(
                new VectorExtensionSnapshot(17, 18.0f, 64, 12, 300, -1,
                        false, false, -1, -1,
                        true, true, false, true, true, false, false, false, true,
                        -1, -1, -1, -1, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, 4.0f));
        assertEquals(12, statusPayload.get("experienceLevel").getAsInt());
        assertEquals(300, statusPayload.get("airSupply").getAsInt());
        assertTrue(statusPayload.get("onGround").getAsBoolean());
        assertTrue(statusPayload.get("sprinting").getAsBoolean());
        assertTrue(statusPayload.get("swimming").getAsBoolean());
        assertTrue(statusPayload.get("wet").getAsBoolean());
        assertFalse(statusPayload.has("selectedHotbarSlot"));
        assertFalse(statusPayload.has("playerX"));
        assertFalse(statusPayload.has("worldTime"));

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_worker", "player_status_read", false));
        assertFalse(supervisor.sendPlayerSnapshot("snapshot_worker", snapshot, start + 1_000_000_000L),
                "Revoking the grant must immediately stop delivery.");
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void sendsWorldSnapshotsOnlyAfterPermissionAndExplicitSubscription() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "world_worker", "World worker", "1.0.0",
                Map.of("world_info_read", "Read world time, dimension and weather.")));
        assertTrue(VectorExtensionStore.approveExtension("world_worker"));
        assertTrue(VectorPermissionStore.setExtensionEnabled("world_worker", true));

        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED,
                supervisor.start("world_worker"));
        long start = System.nanoTime();
        assertTrue(supervisor.acceptHandshake("world_worker",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, start));
        var snapshot = new VectorWorldSnapshot(6000, "minecraft:overworld", true, false);

        assertFalse(supervisor.sendWorldSnapshot("world_worker", snapshot, start),
                "World metadata must be denied before its dedicated grant.");
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "world_worker", "world_info_read", true));

        JsonObject subscribe = new JsonObject();
        subscribe.addProperty("capability", "world_snapshot_subscribe");
        subscribe.addProperty("message", "subscribe");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                supervisor.getIncomingQueue("world_worker").offer(
                        new VectorExtensionWorkerProtocol.Message(
                                "capability_request", "world_worker", "world_sub_1", subscribe), start));
        assertEquals(1, supervisor.dispatchIncoming("world_worker", start,
                ignored -> fail("No notification expected"), ignored -> {}));

        assertTrue(supervisor.sendWorldSnapshot("world_worker", snapshot, start));
        assertFalse(supervisor.sendWorldSnapshot("world_worker", snapshot, start + 100_000_000L),
                "World snapshots must be rate-limited.");
        assertTrue(supervisor.sendWorldSnapshot("world_worker", snapshot, start + 500_000_000L));

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "world_worker", "world_info_read", false));
        assertFalse(supervisor.sendWorldSnapshot("world_worker", snapshot, start + 1_000_000_000L),
                "Revoking world_info_read must immediately stop delivery.");
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void sendsInventorySnapshotsOnlyAfterPermissionAndExplicitSubscription() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "inventory_worker", "Inventory worker", "1.0.0",
                Map.of("inventory_read", "Read item IDs and counts in inventory slots.")));
        assertTrue(VectorExtensionStore.approveExtension("inventory_worker"));
        assertTrue(VectorPermissionStore.setExtensionEnabled("inventory_worker", true));

        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED,
                supervisor.start("inventory_worker"));
        long start = System.nanoTime();
        assertTrue(supervisor.acceptHandshake("inventory_worker",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, start));
        var snapshot = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:stone", 64),
                new VectorInventorySnapshot.Slot(40, "minecraft:diamond", 2)));

        assertFalse(supervisor.sendInventorySnapshot("inventory_worker", snapshot, start));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "inventory_worker", "inventory_read", true));
        JsonObject subscribe = new JsonObject();
        subscribe.addProperty("capability", "inventory_snapshot_subscribe");
        subscribe.addProperty("message", "subscribe");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                supervisor.getIncomingQueue("inventory_worker").offer(
                        new VectorExtensionWorkerProtocol.Message(
                                "capability_request", "inventory_worker", "inventory_sub_1", subscribe), start));
        assertEquals(1, supervisor.dispatchIncoming("inventory_worker", start,
                ignored -> fail("No notification expected"), ignored -> {}));

        assertTrue(supervisor.sendInventorySnapshot("inventory_worker", snapshot, start));
        assertFalse(supervisor.sendInventorySnapshot("inventory_worker", snapshot, start + 500_000_000L));
        assertTrue(supervisor.sendInventorySnapshot("inventory_worker", snapshot, start + 1_000_000_000L));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "inventory_worker", "inventory_read", false));
        assertFalse(supervisor.sendInventorySnapshot("inventory_worker", snapshot, start + 2_000_000_000L));
        supervisor.shutdown(System.nanoTime());
    }

    @Test
    void sendsPositionSnapshotsOnlyAfterPermissionAndExplicitSubscription() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "position_worker", "Position worker", "1.0.0",
                Map.of("player_position_read", "Read integer player block coordinates.")));
        assertTrue(VectorExtensionStore.approveExtension("position_worker"));
        assertTrue(VectorPermissionStore.setExtensionEnabled("position_worker", true));

        FakeProcess process = new FakeProcess();
        var supervisor = new VectorExtensionWorkerSupervisor(id -> process);
        assertEquals(VectorExtensionWorkerSupervisor.StartResult.STARTED,
                supervisor.start("position_worker"));
        long start = System.nanoTime();
        assertTrue(supervisor.acceptHandshake("position_worker",
                VectorExtensionWorkerProtocol.PROTOCOL_VERSION, start));
        var snapshot = new VectorPositionSnapshot(120, 64, -300);
        assertFalse(supervisor.sendPositionSnapshot("position_worker", snapshot, start));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "position_worker", "player_position_read", true));

        JsonObject subscribe = new JsonObject();
        subscribe.addProperty("capability", "position_snapshot_subscribe");
        subscribe.addProperty("message", "subscribe");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                supervisor.getIncomingQueue("position_worker").offer(
                        new VectorExtensionWorkerProtocol.Message(
                                "capability_request", "position_worker", "position_sub_1", subscribe), start));
        assertEquals(1, supervisor.dispatchIncoming("position_worker", start,
                ignored -> fail("No notification expected"), ignored -> {}));

        assertTrue(supervisor.sendPositionSnapshot("position_worker", snapshot, start));
        assertFalse(supervisor.sendPositionSnapshot("position_worker", snapshot, start + 100_000_000L));
        assertTrue(supervisor.sendPositionSnapshot("position_worker", snapshot, start + 500_000_000L));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "position_worker", "player_position_read", false));
        assertFalse(supervisor.sendPositionSnapshot("position_worker", snapshot, start + 1_000_000_000L));
        supervisor.shutdown(System.nanoTime());
    }

    private static final class FakeProcess implements VectorExtensionWorkerSupervisor.WorkerProcess {
        private boolean alive = true;
        private boolean forceDestroyed;
        private int exitCode;
        private final java.io.ByteArrayOutputStream input = new java.io.ByteArrayOutputStream();

        @Override public boolean isAlive() { return alive; }
        @Override public java.io.OutputStream stdin() { return input; }
        @Override public int exitValue() {
            if (alive) throw new IllegalThreadStateException("still running");
            return exitCode;
        }
        @Override public void destroy() { }
        @Override public void destroyForcibly() { forceDestroyed = true; alive = false; exitCode = 137; }
    }
}
