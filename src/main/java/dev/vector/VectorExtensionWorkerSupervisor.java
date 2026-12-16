package dev.vector;

import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Host-owned supervisor for isolated worker processes.
 *
 * The launcher is supplied by trusted VECTOR code. Extension manifests never
 * provide executable paths, JVM arguments, classpaths, or environment variables.
 * This class does not itself define a sandbox: the eventual launcher must use a
 * dedicated worker runtime and OS-level restrictions before executing user code.
 */
public final class VectorExtensionWorkerSupervisor {
    public static final int MAX_ACTIVE_WORKERS = 4;
    public static final long STOP_GRACE_NANOS = 2_000_000_000L;
    private static final Set<String> HOST_TO_WORKER_TYPES =
            Set.of("hello_ack", "capability_result", "event", "shutdown");

    public interface WorkerProcess {
        boolean isAlive();
        int exitValue();
        void destroy();
        void destroyForcibly();
        default java.io.InputStream stdout() { return null; }
        default java.io.OutputStream stdin() { return null; }
    }

    @FunctionalInterface
    public interface WorkerLauncher {
        WorkerProcess launch(String trustedExtensionId) throws Exception;
    }

    public enum StartResult {
        STARTED, ALREADY_RUNNING, NOT_APPROVED_OR_DISABLED, LIMIT_REACHED, LAUNCH_FAILED
    }

    private final WorkerLauncher launcher;
    private final Map<String, WorkerEntry> workers = new LinkedHashMap<>();
    private final Map<String, VectorExtensionWorkerSession.State> terminalStates = new LinkedHashMap<>();
    private final Map<String, VectorExtensionWorkerRestartPolicy> restartPolicies = new LinkedHashMap<>();
    private final Map<String, Long> scheduledRestarts = new LinkedHashMap<>();
    private final Set<String> launching = new HashSet<>();
    private final ExecutorService launchExecutor;
    private boolean closed;

    public VectorExtensionWorkerSupervisor(WorkerLauncher launcher) {
        this.launcher = Objects.requireNonNull(launcher, "launcher");
        this.launchExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "VECTOR-worker-launcher");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Must be called by trusted host code, never from extension manifest data. */
    public StartResult start(String extensionId) {
        if (!validId(extensionId)) return StartResult.NOT_APPROVED_OR_DISABLED;
        synchronized (this) {
            if (closed || !"installed".equals(VectorExtensionStore.getStatus(extensionId))
                    || !VectorPermissionStore.isExtensionEnabled(extensionId)
                    || !VectorExtensionStore.verifyPackageIntegrity(extensionId)) {
                return StartResult.NOT_APPROVED_OR_DISABLED;
            }
            WorkerEntry existing = workers.get(extensionId);
            if (existing != null && existing.process.isAlive()) return StartResult.ALREADY_RUNNING;
            if (existing != null) cleanup(extensionId, existing);
            if (launching.contains(extensionId)) return StartResult.ALREADY_RUNNING;
            if (workers.size() + launching.size() >= MAX_ACTIVE_WORKERS) {
                notifyPlayer("§eДостигнут лимит: одновременно можно запустить не более "
                        + MAX_ACTIVE_WORKERS + " worker-процессов.");
                return StartResult.LIMIT_REACHED;
            }
            launching.add(extensionId);
            terminalStates.remove(extensionId);
        }

        final WorkerProcess process;
        try {
            // ProcessBuilder.start() runs outside the supervisor monitor so a slow OS
            // process launch cannot stall the Minecraft client tick.
            process = launcher.launch(extensionId);
        } catch (Exception exception) {
            synchronized (this) {
                launching.remove(extensionId);
                if (!closed) recordFailure(extensionId, System.nanoTime());
            }
            VectorExtensionManager.log(extensionId, "Не удалось запустить worker: " + safeMessage(exception));
            notifyPlayer("§cОшибка запуска worker " + extensionId + ": " + safeMessage(exception));
            return StartResult.LAUNCH_FAILED;
        }

        if (process == null || !process.isAlive()) {
            if (process != null) safelyDestroy(process);
            synchronized (this) {
                launching.remove(extensionId);
                if (!closed) recordFailure(extensionId, System.nanoTime());
            }
            notifyPlayer("§cНе удалось запустить worker расширения " + extensionId + ".");
            return StartResult.LAUNCH_FAILED;
        }

        synchronized (this) {
            launching.remove(extensionId);
            if (closed || !"installed".equals(VectorExtensionStore.getStatus(extensionId))
                    || !VectorPermissionStore.isExtensionEnabled(extensionId)
                    || !VectorExtensionStore.verifyPackageIntegrity(extensionId)) {
                safelyDestroy(process);
                return StartResult.NOT_APPROVED_OR_DISABLED;
            }
            WorkerEntry existing = workers.get(extensionId);
            if (existing != null && existing.process.isAlive()) {
                safelyDestroy(process);
                return StartResult.ALREADY_RUNNING;
            }
            if (existing != null) cleanup(extensionId, existing);

            long processStartedAtNanos = System.nanoTime();
            VectorExtensionWorkerSession session = new VectorExtensionWorkerSession(extensionId, processStartedAtNanos);
            session.processStarted(processStartedAtNanos);
            VectorExtensionWorkerMessageQueue incoming = new VectorExtensionWorkerMessageQueue();
            VectorExtensionWorkerRestartPolicy restartPolicy =
                    restartPolicies.computeIfAbsent(extensionId, ignored -> new VectorExtensionWorkerRestartPolicy());
            restartPolicy.processStarted(processStartedAtNanos);
            WorkerEntry entry = new WorkerEntry(process, session, incoming,
                    new VectorExtensionWorkerMessageQueue(), restartPolicy);
            workers.put(extensionId, entry);
            startIoThreads(extensionId, entry);
            VectorExtensionManager.log(extensionId, "Worker-процесс запущен; ожидается handshake.");
            return StartResult.STARTED;
        }
    }

    /** Runs process creation on a dedicated daemon thread, never on the client tick. */
    public void startAsync(String extensionId, Consumer<StartResult> callback) {
        try {
            launchExecutor.execute(() -> {
                StartResult result = start(extensionId);
                if (callback != null) {
                    try { callback.accept(result); } catch (RuntimeException ignored) { }
                }
            });
        } catch (RejectedExecutionException rejected) {
            if (callback != null) callback.accept(StartResult.NOT_APPROVED_OR_DISABLED);
        }
    }

    public synchronized boolean acceptHandshake(String extensionId, int protocolVersion, long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null || !entry.process.isAlive()
                || entry.session.getState() == VectorExtensionWorkerSession.State.STOPPING) return false;
        boolean accepted = entry.session.acceptHandshake(extensionId, protocolVersion, nowNanos);
        if (!accepted) failAndTerminate(extensionId, entry, entry.session.getFailureReason(), nowNanos);
        else {
            VectorExtensionManager.log(extensionId, "Worker handshake принят.");
            notifyPlayer("§aИзолированный worker расширения " + extensionId + " готов.");
        }
        return accepted;
    }

    public synchronized boolean heartbeat(String extensionId, long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        return entry != null && entry.session.heartbeat(extensionId, nowNanos);
    }

    public synchronized VectorExtensionWorkerMessageQueue getIncomingQueue(String extensionId) {
        WorkerEntry entry = workers.get(extensionId);
        return entry == null ? null : entry.incoming;
    }

    /**
     * Sends a minimal player snapshot to a ready worker only while its dedicated
     * read permission remains enabled. Delivery is rate-limited to 2 events/second.
     * Call only from the Minecraft client thread.
     */
    public synchronized boolean sendPlayerSnapshot(String extensionId,
                                                    VectorExtensionSnapshot snapshot,
                                                    long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null) return false;
        if (!VectorPermissionStore.isExtensionPermissionEnabled(extensionId, "player_status_read")
                || !VectorPermissionStore.isExtensionEnabled(extensionId)
                || !"installed".equals(VectorExtensionStore.getStatus(extensionId))) {
            entry.snapshotSubscribed = false;
            return false;
        }
        if (snapshot == null || !entry.snapshotSubscribed
                || entry.session.getState() != VectorExtensionWorkerSession.State.READY) return false;
        // Check the cheap permission gates every tick, but hash package files only
        // when an event is actually due for delivery.
        if (entry.lastSnapshotSentNanos != Long.MIN_VALUE
                && (nowNanos < entry.lastSnapshotSentNanos
                    || nowNanos - entry.lastSnapshotSentNanos < 500_000_000L)) {
            return false;
        }
        if (!VectorExtensionStore.verifyPackageIntegrity(extensionId)) return false;
        JsonObject payload = buildPlayerSnapshotPayload(snapshot);
        boolean sent = sendToWorker(extensionId, new VectorExtensionWorkerProtocol.Message(
                "event", extensionId, null, payload));
        if (sent) entry.lastSnapshotSentNanos = nowNanos;
        return sent;
    }

    /** Builds only player_status_read fields; inventory, world and position are separate events. */
    static JsonObject buildPlayerSnapshotPayload(VectorExtensionSnapshot snapshot) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot is required");
        JsonObject payload = new JsonObject();
        payload.addProperty("event", "player_snapshot");
        payload.addProperty("foodLevel", snapshot.foodLevel());
        payload.addProperty("health", snapshot.health());
        payload.addProperty("lowestEquippedDurabilityPercent", snapshot.lowestEquippedDurabilityPercent());
        payload.addProperty("foodSaturation", snapshot.foodSaturation());
        payload.addProperty("experienceLevel", snapshot.experienceLevel());
        payload.addProperty("airSupply", snapshot.airSupply());
        payload.addProperty("onGround", snapshot.onGround());
        payload.addProperty("sprinting", snapshot.sprinting());
        payload.addProperty("sneaking", snapshot.sneaking());
        payload.addProperty("swimming", snapshot.swimming());
        payload.addProperty("touchingWater", snapshot.touchingWater());
        payload.addProperty("climbing", snapshot.climbing());
        payload.addProperty("fallFlying", snapshot.fallFlying());
        payload.addProperty("inLava", snapshot.inLava());
        payload.addProperty("wet", snapshot.wet());
        return payload;
    }

    /** Sends bounded world metadata only after an explicit world_info_read subscription. */
    public synchronized boolean sendWorldSnapshot(String extensionId,
                                                   VectorWorldSnapshot snapshot,
                                                   long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null) return false;
        if (!VectorPermissionStore.isExtensionPermissionEnabled(extensionId, "world_info_read")
                || !VectorPermissionStore.isExtensionEnabled(extensionId)
                || !"installed".equals(VectorExtensionStore.getStatus(extensionId))) {
            entry.worldSnapshotSubscribed = false;
            return false;
        }
        if (snapshot == null || !entry.worldSnapshotSubscribed
                || entry.session.getState() != VectorExtensionWorkerSession.State.READY) return false;
        if (entry.lastWorldSnapshotSentNanos != Long.MIN_VALUE
                && (nowNanos < entry.lastWorldSnapshotSentNanos
                    || nowNanos - entry.lastWorldSnapshotSentNanos < 500_000_000L)) {
            return false;
        }
        if (!VectorExtensionStore.verifyPackageIntegrity(extensionId)) return false;
        JsonObject payload = new JsonObject();
        payload.addProperty("event", "world_snapshot");
        payload.addProperty("worldTime", snapshot.worldTime());
        payload.addProperty("dimension", snapshot.dimension());
        payload.addProperty("raining", snapshot.raining());
        payload.addProperty("thundering", snapshot.thundering());
        payload.addProperty("blockBelowId", snapshot.blockBelowId());
        payload.addProperty("blockLight", snapshot.blockLight());
        payload.addProperty("skyLight", snapshot.skyLight());
        payload.addProperty("biomeCategory", snapshot.biomeCategory());
        payload.addProperty("structureCategory", snapshot.structureCategory());
        boolean sent = sendToWorker(extensionId, new VectorExtensionWorkerProtocol.Message(
                "event", extensionId, null, payload));
        if (sent) entry.lastWorldSnapshotSentNanos = nowNanos;
        return sent;
    }

    /** Sends bounded inventory metadata only after an explicit inventory_read subscription. */
    public synchronized boolean sendInventorySnapshot(String extensionId,
                                                       VectorInventorySnapshot snapshot,
                                                       long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null) return false;
        if (!VectorPermissionStore.isExtensionPermissionEnabled(extensionId, "inventory_read")
                || !VectorPermissionStore.isExtensionEnabled(extensionId)
                || !"installed".equals(VectorExtensionStore.getStatus(extensionId))) {
            entry.inventorySnapshotSubscribed = false;
            return false;
        }
        if (snapshot == null || !entry.inventorySnapshotSubscribed
                || entry.session.getState() != VectorExtensionWorkerSession.State.READY) return false;
        if (entry.lastInventorySnapshotSentNanos != Long.MIN_VALUE
                && (nowNanos < entry.lastInventorySnapshotSentNanos
                    || nowNanos - entry.lastInventorySnapshotSentNanos < 1_000_000_000L)) {
            return false;
        }
        if (!VectorExtensionStore.verifyPackageIntegrity(extensionId)) return false;
        JsonObject payload = new JsonObject();
        payload.addProperty("event", "inventory_snapshot");
        payload.addProperty("selectedSlot", snapshot.selectedSlot());
        com.google.gson.JsonArray slots = new com.google.gson.JsonArray();
        for (VectorInventorySnapshot.Slot slot : snapshot.slots()) {
            JsonObject item = new JsonObject();
            item.addProperty("slot", slot.slot());
            item.addProperty("itemId", slot.itemId());
            item.addProperty("count", slot.count());
            slots.add(item);
        }
        payload.add("slots", slots);
        boolean sent = sendToWorker(extensionId, new VectorExtensionWorkerProtocol.Message(
                "event", extensionId, null, payload));
        if (sent) entry.lastInventorySnapshotSentNanos = nowNanos;
        return sent;
    }

    /** Sends integer block coordinates only after an explicit player_position_read subscription. */
    public synchronized boolean sendPositionSnapshot(String extensionId,
                                                      VectorPositionSnapshot snapshot,
                                                      long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null) return false;
        if (!VectorPermissionStore.isExtensionPermissionEnabled(extensionId, "player_position_read")
                || !VectorPermissionStore.isExtensionEnabled(extensionId)
                || !"installed".equals(VectorExtensionStore.getStatus(extensionId))) {
            entry.positionSnapshotSubscribed = false;
            return false;
        }
        if (snapshot == null || !entry.positionSnapshotSubscribed
                || entry.session.getState() != VectorExtensionWorkerSession.State.READY) return false;
        if (entry.lastPositionSnapshotSentNanos != Long.MIN_VALUE
                && (nowNanos < entry.lastPositionSnapshotSentNanos
                    || nowNanos - entry.lastPositionSnapshotSentNanos < 500_000_000L)) return false;
        if (!VectorExtensionStore.verifyPackageIntegrity(extensionId)) return false;
        JsonObject payload = new JsonObject();
        payload.addProperty("event", "position_snapshot");
        payload.addProperty("x", snapshot.x());
        payload.addProperty("y", snapshot.y());
        payload.addProperty("z", snapshot.z());
        boolean sent = sendToWorker(extensionId, new VectorExtensionWorkerProtocol.Message(
                "event", extensionId, null, payload));
        if (sent) entry.lastPositionSnapshotSentNanos = nowNanos;
        return sent;
    }

    /** Must be called on the Minecraft client thread; authorization is rechecked for every request. */
    public synchronized int dispatchIncoming(String extensionId, long nowNanos,
                                             Consumer<String> hudNotifier,
                                             Consumer<VectorExtensionWorkerProtocol.Message> responseSink) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null || entry.session.getState() != VectorExtensionWorkerSession.State.READY) return 0;
        VectorExtensionWorkerRequestDispatcher dispatcher =
                new VectorExtensionWorkerRequestDispatcher(extensionId, entry.incoming,
                        subscribed -> entry.snapshotSubscribed = subscribed,
                        subscribed -> entry.worldSnapshotSubscribed = subscribed,
                        subscribed -> entry.inventorySnapshotSubscribed = subscribed,
                        subscribed -> entry.positionSnapshotSubscribed = subscribed);
        return dispatcher.dispatchPending(nowNanos, hudNotifier, responseSink);
    }

    public synchronized boolean sendToWorker(String extensionId,
                                             VectorExtensionWorkerProtocol.Message message) {
        if (!validId(extensionId) || message == null || !extensionId.equals(message.extensionId)
                || !HOST_TO_WORKER_TYPES.contains(message.type)) return false;
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null || entry.process.stdin() == null) return false;
        VectorExtensionWorkerMessageQueue.OfferResult result =
                "event".equals(message.type)
                        ? entry.outgoing.offerLatestEvent(message, System.nanoTime())
                        : entry.outgoing.offer(message, System.nanoTime());
        if (result == VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED) return true;
        if (entry.session.getState() == VectorExtensionWorkerSession.State.STOPPING) {
            entry.incoming.close();
            try { entry.process.destroyForcibly(); } catch (RuntimeException ignored) { }
            VectorExtensionManager.log(extensionId, "Не удалось поставить shutdown в очередь; worker остановлен принудительно.");
        } else {
            failAndTerminate(extensionId, entry, "Исходящая IPC-очередь недоступна или переполнена.", System.nanoTime());
        }
        return false;
    }

    /** Poll from a host tick. It never waits for a process to exit. */
    public synchronized void tick(long nowNanos) {
        for (Map.Entry<String, WorkerEntry> item : new java.util.ArrayList<>(workers.entrySet())) {
            String id = item.getKey();
            WorkerEntry entry = item.getValue();

            boolean stillAuthorized = "installed".equals(VectorExtensionStore.getStatus(id))
                    && VectorPermissionStore.isExtensionEnabled(id)
                    && VectorExtensionStore.verifyPackageIntegrity(id);
            if (!stillAuthorized && !entry.authorizationRevoked) {
                entry.authorizationRevoked = true;
                scheduledRestarts.remove(id);
                VectorExtensionManager.log(id,
                        "Worker останавливается: расширение отключено, не установлено или проверка целостности не пройдена.");
                if (entry.session.getState() != VectorExtensionWorkerSession.State.STOPPING) {
                    if (!stop(id, nowNanos) && entry.session.getState() == VectorExtensionWorkerSession.State.FAILED) {
                        try { entry.process.destroyForcibly(); } catch (RuntimeException ignored) { }
                    }
                }
            }

            if (!entry.process.isAlive()) {
                int exitCode;
                try {
                    exitCode = entry.process.exitValue();
                } catch (IllegalThreadStateException stillRunning) {
                    continue;
                }
                boolean expectedStop = entry.session.getState() == VectorExtensionWorkerSession.State.STOPPING;
                entry.session.processExited(exitCode);
                cleanup(id, entry);
                if (!expectedStop && !entry.failureRecorded) {
                    recordFailure(id, nowNanos);
                    notifyPlayer("§cWorker расширения " + id + " завершился с ошибкой (код " + exitCode + ").");
                }
                if (expectedStop && exitCode == 0) {
                    VectorExtensionManager.log(id, "Worker остановлен штатно.");
                    notifyPlayer("§7Worker расширения " + id + " остановлен.");
                } else {
                    VectorExtensionManager.log(id, "Worker завершился с ошибкой (код " + exitCode + ").");
                }
                continue;
            }

            if (entry.session.getState() == VectorExtensionWorkerSession.State.FAILED) {
                try { entry.process.destroyForcibly(); } catch (RuntimeException ignored) { }
                continue;
            }
            entry.restartPolicy.markHealthy(nowNanos);
            if (entry.session.checkTimeouts(nowNanos)) {
                failAndTerminate(id, entry, entry.session.getFailureReason(), nowNanos);
                continue;
            }
            if (entry.session.getState() == VectorExtensionWorkerSession.State.STOPPING
                    && nowNanos >= entry.stopDeadlineNanos) {
                try {
                    entry.process.destroyForcibly();
                } catch (RuntimeException ignored) {
                    // The next tick will observe process state; no blocking wait here.
                }
            }
        }
        for (Map.Entry<String, Long> scheduled : new java.util.ArrayList<>(scheduledRestarts.entrySet())) {
            String id = scheduled.getKey();
            if (!"installed".equals(VectorExtensionStore.getStatus(id))
                    || !VectorPermissionStore.isExtensionEnabled(id)) {
                scheduledRestarts.remove(id);
                continue;
            }
            if (nowNanos >= scheduled.getValue()) {
                scheduledRestarts.remove(id);
                try {
                    launchExecutor.execute(() -> {
                        StartResult result = start(id);
                        if (result == StartResult.ALREADY_RUNNING || result == StartResult.LIMIT_REACHED) {
                            long retryDelay = result == StartResult.LIMIT_REACHED
                                    ? 5_000_000_000L : 250_000_000L;
                            synchronized (VectorExtensionWorkerSupervisor.this) {
                                if (!closed) scheduledRestarts.put(id, System.nanoTime() + retryDelay);
                            }
                        }
                    });
                } catch (RejectedExecutionException ignored) { }
            }
        }
    }

    public synchronized boolean stop(String extensionId, long nowNanos) {
        WorkerEntry entry = workers.get(extensionId);
        if (entry == null || !entry.session.requestStop()) return false;
        scheduledRestarts.remove(extensionId);
        entry.incoming.close();
        entry.stopDeadlineNanos = nowNanos + STOP_GRACE_NANOS;
        JsonObject shutdownPayload = new JsonObject();
        sendToWorker(extensionId, new VectorExtensionWorkerProtocol.Message(
                "shutdown", extensionId, null, shutdownPayload));
        VectorExtensionManager.log(extensionId, "Запрошена штатная остановка worker.");
        return true;
    }

    public synchronized java.util.List<String> getActiveExtensionIds() {
        return java.util.List.copyOf(workers.keySet());
    }

    public synchronized VectorExtensionWorkerSession.State getState(String extensionId) {
        WorkerEntry entry = workers.get(extensionId);
        return entry == null ? terminalStates.get(extensionId) : entry.session.getState();
    }

    public synchronized boolean isLaunching(String extensionId) {
        return launching.contains(extensionId);
    }

    public synchronized int getRecentFailureCount(String extensionId, long nowNanos) {
        VectorExtensionWorkerRestartPolicy policy = restartPolicies.get(extensionId);
        return policy == null ? 0 : policy.recentFailureCount(nowNanos);
    }

    public synchronized int getScheduledRestartCount() { return scheduledRestarts.size(); }

    public synchronized void shutdown(long nowNanos) {
        closed = true;
        scheduledRestarts.clear();
        for (String id : new java.util.ArrayList<>(workers.keySet())) {
            WorkerEntry entry = workers.get(id);
            if (entry != null) {
                if (entry.session.getState() != VectorExtensionWorkerSession.State.STOPPING) {
                    entry.session.requestStop();
                }
                entry.incoming.close();
                entry.outgoing.close();
                try { entry.process.destroyForcibly(); } catch (RuntimeException ignored) { }
                closeProcessIo(entry);
            }
        }
        workers.clear();
        launchExecutor.shutdownNow();
    }

    private void startIoThreads(String id, WorkerEntry entry) {
        java.io.InputStream stdout = entry.process.stdout();
        java.io.OutputStream stdin = entry.process.stdin();
        if (stdout == null || stdin == null) return;
        Thread writer = new Thread(() -> writeWorkerMessages(id, entry, stdin),
                "VECTOR-worker-ipc-out-" + id);
        writer.setDaemon(true);
        entry.writerThread = writer;
        writer.start();
        Thread reader = new Thread(() -> readWorkerMessages(id, entry, stdout),
                "VECTOR-worker-ipc-in-" + id);
        reader.setDaemon(true);
        entry.readerThread = reader;
        reader.start();
    }

    private void writeWorkerMessages(String id, WorkerEntry entry, java.io.OutputStream stdin) {
        try {
            while (entry.process.isAlive()) {
                VectorExtensionWorkerProtocol.Message message = entry.outgoing.poll(System.nanoTime());
                if (message == null) {
                    try { Thread.sleep(5L); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
                    continue;
                }
                VectorExtensionWorkerTransport.writeMessage(stdin, message);
            }
        } catch (java.io.IOException | RuntimeException exception) {
            synchronized (this) {
                if (entry.session.getState() == VectorExtensionWorkerSession.State.STOPPING) {
                    try { entry.process.destroyForcibly(); } catch (RuntimeException ignored) { }
                } else if (entry.process.isAlive()) {
                    failAndTerminate(id, entry, "Ошибка исходящего IPC: " + safeMessage(exception), System.nanoTime());
                }
            }
        }
    }

    private void readWorkerMessages(String id, WorkerEntry entry, java.io.InputStream stdout) {
        try {
            while (entry.process.isAlive()) {
                VectorExtensionWorkerProtocol.Message message =
                        VectorExtensionWorkerTransport.readMessage(stdout, id);
                long nowNanos = System.nanoTime();
                if (entry.session.getState() == VectorExtensionWorkerSession.State.STOPPING) {
                    if ("heartbeat".equals(message.type)) continue;
                    return;
                }
                switch (message.type) {
                    case "hello" -> {
                        final int protocolVersion;
                        try {
                            protocolVersion = VectorExtensionWorkerProtocol.readHandshakeVersion(message.payload);
                        } catch (java.io.IOException invalidHandshake) {
                            failAndTerminate(id, entry, "Worker прислал некорректный handshake.", nowNanos);
                            return;
                        }
                        if (entry.session.getState() != VectorExtensionWorkerSession.State.HANDSHAKING) {
                            failAndTerminate(id, entry, "Worker прислал handshake вне допустимого состояния.", nowNanos);
                            return;
                        }
                        if (!acceptHandshake(id, protocolVersion, nowNanos)) return;
                        JsonObject ack = new JsonObject();
                        ack.addProperty("protocolVersion", VectorExtensionWorkerProtocol.PROTOCOL_VERSION);
                        if (!sendToWorker(id, new VectorExtensionWorkerProtocol.Message(
                                "hello_ack", id, null, ack))) return;
                    }
                    case "heartbeat" -> {
                        if (!heartbeat(id, nowNanos)) {
                            failAndTerminate(id, entry, "Некорректный heartbeat worker.", nowNanos);
                            return;
                        }
                    }
                    case "capability_request" -> {
                        if (entry.session.getState() != VectorExtensionWorkerSession.State.READY
                                || entry.incoming.offer(message, nowNanos)
                                    != VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED) {
                            failAndTerminate(id, entry, "Запрос worker отклонён: очередь недоступна или переполнена.", nowNanos);
                            return;
                        }
                    }
                    default -> {
                        failAndTerminate(id, entry, "Worker прислал неподдерживаемый тип сообщения.", nowNanos);
                        return;
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException exception) {
            synchronized (this) {
                if (entry.session.getState() != VectorExtensionWorkerSession.State.STOPPING
                        && entry.process.isAlive()) {
                    failAndTerminate(id, entry, "Ошибка IPC worker: " + safeMessage(exception), System.nanoTime());
                }
            }
        }
    }

    private synchronized void failAndTerminate(String id, WorkerEntry entry, String reason, long nowNanos) {
        boolean firstFailure = !entry.failureRecorded;
        entry.session.fail(reason);
        entry.failureRecorded = true;
        try {
            entry.process.destroyForcibly();
        } catch (RuntimeException ignored) {
            // Cleanup occurs when the process exit is observed on a later tick.
        }
        entry.incoming.close();
        entry.outgoing.close();
        if (firstFailure && !closed) recordFailure(id, nowNanos);
        VectorExtensionManager.log(id, "Worker остановлен: " + (reason == null ? "ошибка" : reason));
        if (firstFailure && !closed) notifyPlayer("§cWorker расширения " + id + " остановлен: "
                + (reason == null ? "ошибка IPC" : reason));
    }

    private void recordFailure(String id, long nowNanos) {
        VectorExtensionWorkerRestartPolicy policy =
                restartPolicies.computeIfAbsent(id, ignored -> new VectorExtensionWorkerRestartPolicy());
        long delay = policy.recordFailure(nowNanos);
        if (delay < 0) {
            scheduledRestarts.remove(id);
            VectorExtensionManager.log(id, "Лимит автоматических перезапусков исчерпан.");
            notifyPlayer("§cWorker расширения " + id + " остановлен: превышен лимит перезапусков.");
        } else {
            scheduledRestarts.put(id, nowNanos + delay);
            VectorExtensionManager.log(id, "Сбой worker; автоматический перезапуск запланирован через "
                    + (delay / 1_000_000L) + " мс.");
        }
    }

    private static void notifyPlayer(String message) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        try {
            client.execute(() -> {
                if (client.player != null) {
                    VectorToastHud.show("VECTOR · WORKER", message.replaceAll("§[0-9a-fk-or]", ""));
                }
            });
        } catch (RuntimeException ignored) {
            // Client shutdown may reject notifications from worker threads.
        }
    }

    private void cleanup(String id, WorkerEntry entry) {
        entry.incoming.close();
        entry.outgoing.close();
        closeProcessIo(entry);
        if (workers.remove(id, entry)) {
            terminalStates.put(id, entry.session.getState());
        }
    }

    /** Closes process pipes and interrupts their daemon I/O loops after process termination. */
    private static void closeProcessIo(WorkerEntry entry) {
        try {
            if (entry.process.stdin() != null) entry.process.stdin().close();
        } catch (java.io.IOException | RuntimeException ignored) { }
        try {
            if (entry.process.stdout() != null) entry.process.stdout().close();
        } catch (java.io.IOException | RuntimeException ignored) { }
        if (entry.readerThread != null) entry.readerThread.interrupt();
        if (entry.writerThread != null) entry.writerThread.interrupt();
    }

    private static void safelyDestroy(WorkerProcess process) {
        try {
            process.destroyForcibly();
        } catch (RuntimeException ignored) {
        }
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[a-z][a-z0-9_-]{2,47}");
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) return exception.getClass().getSimpleName();
        return message.replace('\n', ' ').replace('\r', ' ');
    }

    private static final class WorkerEntry {
        private final WorkerProcess process;
        private final VectorExtensionWorkerSession session;
        private final VectorExtensionWorkerMessageQueue incoming;
        private final VectorExtensionWorkerMessageQueue outgoing;
        private final VectorExtensionWorkerRestartPolicy restartPolicy;
        private long stopDeadlineNanos = Long.MAX_VALUE;
        private boolean failureRecorded;
        private boolean authorizationRevoked;
        private boolean snapshotSubscribed;
        private boolean worldSnapshotSubscribed;
        private boolean inventorySnapshotSubscribed;
        private boolean positionSnapshotSubscribed;
        private long lastSnapshotSentNanos = Long.MIN_VALUE;
        private long lastWorldSnapshotSentNanos = Long.MIN_VALUE;
        private long lastInventorySnapshotSentNanos = Long.MIN_VALUE;
        private long lastPositionSnapshotSentNanos = Long.MIN_VALUE;
        private Thread readerThread;
        private Thread writerThread;

        private WorkerEntry(WorkerProcess process, VectorExtensionWorkerSession session,
                            VectorExtensionWorkerMessageQueue incoming,
                            VectorExtensionWorkerMessageQueue outgoing,
                            VectorExtensionWorkerRestartPolicy restartPolicy) {
            this.process = process;
            this.session = session;
            this.incoming = incoming;
            this.outgoing = outgoing;
            this.restartPolicy = restartPolicy;
        }
    }
}
