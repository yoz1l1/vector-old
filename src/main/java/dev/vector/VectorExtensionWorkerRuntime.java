package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Minecraft client integration for the isolated worker supervisor.
 * No worker is started automatically; trusted host code must explicitly call start().
 */
public final class VectorExtensionWorkerRuntime {
    private static VectorExtensionWorkerSupervisor supervisor;

    private VectorExtensionWorkerRuntime() {}

    public static synchronized void initialize(Path gameDirectory) {
        if (supervisor != null) supervisor.shutdown(System.nanoTime());
        supervisor = new VectorExtensionWorkerSupervisor(
                new VectorExtensionWorkerProcessLauncher(gameDirectory));
    }

    public static synchronized void startAsync(String extensionId,
            Consumer<VectorExtensionWorkerSupervisor.StartResult> callback) {
        if (supervisor == null) {
            if (callback != null) callback.accept(VectorExtensionWorkerSupervisor.StartResult.LAUNCH_FAILED);
            return;
        }
        supervisor.startAsync(extensionId, result -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null) {
                if (callback != null) callback.accept(result);
                return;
            }
            client.execute(() -> {
                if (callback != null) callback.accept(result);
            });
        });
    }

    public static synchronized boolean stop(String extensionId) {
        return supervisor != null && supervisor.stop(extensionId, System.nanoTime());
    }

    public static synchronized VectorExtensionWorkerSession.State getState(String extensionId) {
        return supervisor == null ? null : supervisor.getState(extensionId);
    }

    public static synchronized boolean isLaunching(String extensionId) {
        return supervisor != null && supervisor.isLaunching(extensionId);
    }

    public static synchronized void tick(MinecraftClient client) {
        if (supervisor == null) return;
        long nowNanos = System.nanoTime();
        supervisor.tick(nowNanos);
        if (client == null || client.player == null) return;

        // Capture immutable scalar snapshots on the client thread. Player and world
        // streams have independent subscriptions and permission checks.
        VectorExtensionSnapshot snapshot = VectorExtensionSnapshot.capture(client);
        VectorWorldSnapshot worldSnapshot = VectorWorldSnapshot.capture(client);
        VectorInventorySnapshot inventorySnapshot = VectorInventorySnapshot.capture(client);
        VectorPositionSnapshot positionSnapshot = VectorPositionSnapshot.capture(client);
        for (String extensionId : supervisor.getActiveExtensionIds()) {
            supervisor.sendPlayerSnapshot(extensionId, snapshot, nowNanos);
            supervisor.sendWorldSnapshot(extensionId, worldSnapshot, nowNanos);
            supervisor.sendInventorySnapshot(extensionId, inventorySnapshot, nowNanos);
            supervisor.sendPositionSnapshot(extensionId, positionSnapshot, nowNanos);
            supervisor.dispatchIncoming(extensionId, nowNanos,
                    message -> VectorToastHud.show("VECTOR · " + extensionId, message),
                    response -> supervisor.sendToWorker(extensionId, response));
        }
    }

    public static synchronized void shutdown() {
        if (supervisor != null) {
            supervisor.shutdown(System.nanoTime());
            supervisor = null;
        }
    }
}
