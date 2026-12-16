package dev.vector;

import net.minecraft.client.MinecraftClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client-thread lifecycle manager for trusted VECTOR extensions.
 *
 * It manages already-compiled integrations only. It deliberately does not
 * discover or execute .class/.jar files from vector-data.
 */
public final class VectorExtensionManager {
    private static final Map<String, RegisteredExtension> EXTENSIONS = new LinkedHashMap<>();
    private static Path logFile;

    private VectorExtensionManager() {}

    public static synchronized void initialize(Path gameDirectory) {
        logFile = gameDirectory.resolve("vector-data").resolve("logs").resolve("extensions.log");
        EXTENSIONS.clear();
    }

    /**
     * Registers an extension implementation supplied by VECTOR's own code.
     * Its ID must already exist in the persistent registry.
     */
    public static synchronized boolean registerTrustedExtension(VectorExtension extension) {
        if (extension == null) return false;
        String id = extension.getId();
        if (!VectorExtensionStore.isRegistered(id) || EXTENSIONS.containsKey(id)) return false;
        EXTENSIONS.put(id, new RegisteredExtension(extension, new VectorExtensionContext(id)));
        return true;
    }

    /** Called from END_CLIENT_TICK; callbacks therefore run on the client thread. */
    public static synchronized void tick(MinecraftClient client) {
        VectorExtensionSnapshot snapshot = null;
        boolean playerSnapshotCaptured = false;
        VectorInventorySnapshot inventorySnapshot = null;
        boolean inventorySnapshotCaptured = false;
        VectorWorldSnapshot worldSnapshot = null;
        boolean worldSnapshotCaptured = false;
        long nowNanos = System.nanoTime();
        for (Map.Entry<String, RegisteredExtension> entry : new java.util.ArrayList<>(EXTENSIONS.entrySet())) {
            String id = entry.getKey();
            RegisteredExtension registered = entry.getValue();
            boolean shouldRun = "installed".equals(VectorExtensionStore.getStatus(id))
                    && VectorPermissionStore.isExtensionEnabled(id);

            if (!shouldRun && registered.active) {
                deactivate(id, registered);
                continue;
            }
            if (!shouldRun) continue;

            if (!registered.active) {
                try {
                    registered.extension.onEnable(registered.context);
                    registered.active = true;
                    log(id, "Активировано.");
                } catch (Exception exception) {
                    fail(id, registered, "onEnable", exception);
                    continue;
                }
            }

            try {
                registered.extension.onClientTick(registered.context);
                if (registered.context.isPlayerSnapshotSubscribed()
                        && registered.context.hasPermission("player_status_read")) {
                    if (!playerSnapshotCaptured) {
                        snapshot = VectorExtensionSnapshot.capture(client);
                        playerSnapshotCaptured = true;
                    }
                    if (snapshot != null) {
                        registered.extension.onPlayerSnapshot(registered.context, snapshot.forPlayerStatusRead());
                    }
                } else if (registered.context.isPlayerSnapshotSubscribed()) {
                    registered.context.unsubscribeFromPlayerSnapshots();
                }

                if (registered.context.isInventorySnapshotSubscribed()
                        && !registered.context.hasPermission("inventory_read")) {
                    registered.context.unsubscribeFromInventorySnapshots();
                    registered.lastInventorySnapshotNanos = Long.MIN_VALUE;
                } else if (registered.context.isInventorySnapshotSubscribed()
                        && shouldSendInventorySnapshot(nowNanos, registered.lastInventorySnapshotNanos)) {
                    // Capture once per tick, only after an active extension has an
                    // explicit inventory grant and an active subscription.
                    if (!inventorySnapshotCaptured) {
                        inventorySnapshot = VectorInventorySnapshot.capture(client);
                        inventorySnapshotCaptured = true;
                    }
                    if (canDeliverInventorySnapshot(registered.context, inventorySnapshot)) {
                        registered.extension.onInventorySnapshot(registered.context, inventorySnapshot);
                        registered.lastInventorySnapshotNanos = nowNanos;
                    }
                }

                if (registered.context.isWorldSnapshotSubscribed()
                        && !registered.context.hasPermission("world_info_read")) {
                    registered.context.unsubscribeFromWorldSnapshots();
                    registered.lastWorldSnapshotNanos = Long.MIN_VALUE;
                } else if (registered.context.isWorldSnapshotSubscribed()
                        && shouldSendWorldSnapshot(nowNanos, registered.lastWorldSnapshotNanos)) {
                    if (!worldSnapshotCaptured) {
                        worldSnapshot = VectorWorldSnapshot.capture(client);
                        worldSnapshotCaptured = true;
                    }
                    if (canDeliverWorldSnapshot(registered.context, worldSnapshot)) {
                        registered.extension.onWorldSnapshot(registered.context, worldSnapshot);
                        registered.lastWorldSnapshotNanos = nowNanos;
                    }
                }
            } catch (Exception exception) {
                deactivate(id, registered);
                fail(id, registered, "event", exception);
            }
        }
    }

    /** Inventory callbacks require a live snapshot, subscription, and current grant. */
    static boolean canDeliverInventorySnapshot(VectorExtensionContext context,
                                                VectorInventorySnapshot snapshot) {
        return context != null && snapshot != null
                && context.isInventorySnapshotSubscribed()
                && context.hasPermission("inventory_read");
    }

    /** At most one inventory callback per second; monotonic clock wrap is treated as due. */
    static boolean shouldSendInventorySnapshot(long nowNanos, long previousNanos) {
        return previousNanos == Long.MIN_VALUE || nowNanos < previousNanos
                || nowNanos - previousNanos >= 1_000_000_000L;
    }

    public static synchronized void shutdown() {
        for (Map.Entry<String, RegisteredExtension> entry : EXTENSIONS.entrySet()) {
            if (entry.getValue().active) deactivate(entry.getKey(), entry.getValue());
        }
    }

    /** World callbacks require an active local snapshot, subscription, and current grant. */
    static boolean canDeliverWorldSnapshot(VectorExtensionContext context,
                                           VectorWorldSnapshot snapshot) {
        return context != null && snapshot != null
                && context.isWorldSnapshotSubscribed()
                && context.hasPermission("world_info_read");
    }

    /** At most two world callbacks per second; monotonic clock wrap is treated as due. */
    static boolean shouldSendWorldSnapshot(long nowNanos, long previousNanos) {
        return previousNanos == Long.MIN_VALUE || nowNanos < previousNanos
                || nowNanos - previousNanos >= 500_000_000L;
    }

    private static void deactivate(String id, RegisteredExtension registered) {
        try {
            registered.extension.onDisable(registered.context);
            log(id, "Отключено.");
        } catch (Exception exception) {
            log(id, "Ошибка onDisable: " + describe(exception));
        } finally {
            registered.context.clearSubscriptions();
            registered.lastInventorySnapshotNanos = Long.MIN_VALUE;
            registered.lastWorldSnapshotNanos = Long.MIN_VALUE;
            registered.active = false;
        }
    }

    private static void fail(String id, RegisteredExtension registered, String stage, Exception exception) {
        registered.context.clearSubscriptions();
        registered.lastInventorySnapshotNanos = Long.MIN_VALUE;
        registered.lastWorldSnapshotNanos = Long.MIN_VALUE;
        registered.active = false;
        VectorPermissionStore.setExtensionEnabled(id, false);
        VectorExtensionStore.setStatus(id, "failed");
        log(id, "ОШИБКА " + stage + ": " + describe(exception));
        VectorToastHud.show("VECTOR · " + id,
                "Расширение остановлено (" + stage + "): " + describe(exception));
    }

    public static synchronized Path getLogFile() { return logFile; }

    static synchronized void log(String id, String message) {
        if (logFile == null) return;
        try {
            Files.createDirectories(logFile.getParent());
            String safe = message == null ? "" : message.replace('\n', ' ').replace('\r', ' ');
            Files.writeString(logFile, Instant.now() + " [" + id + "] " + safe + System.lineSeparator(),
                    StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось записать лог расширения " + id + ": " + exception.getMessage());
        }
    }

    private static String describe(Exception exception) {
        String message = exception.getMessage();
        return exception.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private static final class RegisteredExtension {
        private final VectorExtension extension;
        private final VectorExtensionContext context;
        private boolean active;
        private long lastInventorySnapshotNanos = Long.MIN_VALUE;
        private long lastWorldSnapshotNanos = Long.MIN_VALUE;

        private RegisteredExtension(VectorExtension extension, VectorExtensionContext context) {
            this.extension = extension;
            this.context = context;
        }
    }
}
