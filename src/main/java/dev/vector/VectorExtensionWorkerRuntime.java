package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.nio.file.Path;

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

    public static synchronized VectorExtensionWorkerSupervisor.StartResult start(String extensionId) {
        if (supervisor == null) return VectorExtensionWorkerSupervisor.StartResult.LAUNCH_FAILED;
        return supervisor.start(extensionId, System.nanoTime());
    }

    public static synchronized boolean stop(String extensionId) {
        return supervisor != null && supervisor.stop(extensionId, System.nanoTime());
    }

    public static synchronized void tick(MinecraftClient client) {
        if (supervisor == null) return;
        long nowNanos = System.nanoTime();
        supervisor.tick(nowNanos);
        if (client == null || client.player == null) return;

        for (String extensionId : supervisor.getActiveExtensionIds()) {
            supervisor.dispatchIncoming(extensionId, nowNanos,
                    message -> client.player.sendMessage(
                            Text.literal("§b[VECTOR] §f" + message), false),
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
