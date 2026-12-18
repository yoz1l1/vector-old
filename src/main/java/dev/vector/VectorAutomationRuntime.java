package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Executes only the fixed, validated automation DSL; it never loads generated code. */
public final class VectorAutomationRuntime {
    private static final Map<String, VectorAutomationModuleStore.Rule> RULES = new HashMap<>();
    private static final Map<String, Long> LAST_NOTIFICATION = new HashMap<>();
    private static final Map<String, Boolean> PREVIOUS_MATCH = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static final ArrayDeque<String> PENDING_CHAT_MESSAGES = new ArrayDeque<>();
    private static final int MAX_PENDING_CHAT_MESSAGES = 64;
    private static final int MAX_CHAT_MESSAGES_PER_TICK = 12;
    private static final long PACKAGE_INTEGRITY_RECHECK_NANOS = 1_000_000_000L;
    private static final Map<String, Long> LAST_INTEGRITY_CHECK = new HashMap<>();

    private VectorAutomationRuntime() {}

    public static synchronized void initialize() {
        RULES.clear();
        LAST_NOTIFICATION.clear();
        PREVIOUS_MATCH.clear();
        FAILED.clear();
        PENDING_CHAT_MESSAGES.clear();
        LAST_INTEGRITY_CHECK.clear();
    }

    /**
     * Receives bounded client-visible chat text. It is held only in memory until
     * END_CLIENT_TICK and is never added to AI prompts, disk history, or telemetry.
     */
    public static synchronized void enqueueChatMessage(String message) {
        if (message == null || message.isBlank() || !hasActiveChatWatchers()) return;
        String bounded = message.length() > VectorExtensionSdk.MAX_CHAT_MONITOR_MESSAGE_LENGTH
                ? message.substring(0, VectorExtensionSdk.MAX_CHAT_MESSAGE_LENGTH) : message;
        if (PENDING_CHAT_MESSAGES.size() >= MAX_PENDING_CHAT_MESSAGES) {
            PENDING_CHAT_MESSAGES.removeFirst();
        }
        PENDING_CHAT_MESSAGES.addLast(bounded);
    }

    private static boolean hasActiveChatWatchers() {
        for (Map.Entry<String, VectorAutomationModuleStore.Rule> entry : RULES.entrySet()) {
            String id = entry.getKey();
            if (entry.getValue().isChatOnly()
                    && "installed".equals(VectorExtensionStore.getStatus(id))
                    && VectorPermissionStore.isExtensionEnabled(id)
                    && VectorPermissionStore.isExtensionPermissionEnabled(id, "chat_read")) return true;
        }
        return false;
    }

    /** Drops cached state after an extension manifest/spec update. */
    public static synchronized void invalidate(String extensionId) {
        if (extensionId == null) return;
        RULES.remove(extensionId);
        LAST_NOTIFICATION.remove(extensionId);
        PREVIOUS_MATCH.remove(extensionId);
        FAILED.remove(extensionId);
        LAST_INTEGRITY_CHECK.remove(extensionId);
    }

    /** Must be called on END_CLIENT_TICK. */
    public static synchronized void tick(MinecraftClient client) {
        VectorExtensionSnapshot snapshot = null;
        boolean snapshotCaptured = false;
        if (client == null || client.player == null) {
            // A disconnect/player replacement breaks continuity: the next matching
            // tick in a world must count as a fresh entry. Do not replay queued chat
            // from the previous server after a reconnect.
            clearAllOnEnterState(PREVIOUS_MATCH);
            PENDING_CHAT_MESSAGES.clear();
            return;
        }
        VectorInventorySnapshot inventorySnapshot = null;
        boolean inventorySnapshotCaptured = false;
        VectorWorldSnapshot worldSnapshot = null;
        boolean worldSnapshotCaptured = false;
        VectorStatusEffectSnapshot statusEffectSnapshot = null;
        boolean statusEffectSnapshotCaptured = false;
        for (String id : VectorPermissionStore.getExtensionIds()) {
            if (!VectorExtensionStore.isRegistered(id)) continue;
            if (!"installed".equals(VectorExtensionStore.getStatus(id))
                    || !VectorPermissionStore.isExtensionEnabled(id)) {
                RULES.remove(id);
                LAST_NOTIFICATION.remove(id);
                PREVIOUS_MATCH.remove(id);
                LAST_INTEGRITY_CHECK.remove(id);
                continue;
            }
            // Re-hash packages at a bounded interval rather than performing file
            // I/O for every installed module on every client tick.
            if (!verifyPackageBeforeExecution(id, client, System.nanoTime())) continue;

            VectorAutomationModuleStore.Rule rule = RULES.get(id);
            if (rule == null) {
                Path specFile = VectorExtensionStore.getExtensionDirectory(id).resolve("automation.json");
                if (!Files.isRegularFile(specFile)) {
                    // This ID is not a declarative module. Trusted Java extensions
                    // are handled by VectorExtensionManager; do this file stat only
                    // once when the rule cache is empty, not on every client tick.
                    LAST_NOTIFICATION.remove(id);
                    PREVIOUS_MATCH.remove(id);
                    LAST_INTEGRITY_CHECK.remove(id);
                    continue;
                }
                try {
                    rule = VectorAutomationModuleStore.loadRule(id);
                    RULES.put(id, rule);
                    FAILED.remove(id);
                    VectorExtensionManager.log(id, "Декларативная автоматизация загружена.");
                } catch (IOException | RuntimeException exception) {
                    if (FAILED.add(id)) {
                        VectorPermissionStore.setExtensionEnabled(id, false);
                        VectorExtensionStore.setStatus(id, "failed");
                        VectorExtensionManager.log(id, "Ошибка проверки automation.json: " + exception.getMessage());
                        VectorToastHud.show("VECTOR · " + id,
                                "Расширение отключено: файл автоматизации не прошло проверку.");
                    }
                    continue;
                }
            }

            boolean readPermissionsGranted = rule.requiredReadPermissions.stream()
                    .allMatch(permission -> VectorPermissionStore.isExtensionPermissionEnabled(id, permission));
            if (!readPermissionsGranted) {
                if (rule.fireOnEnter) clearOnEnterState(PREVIOUS_MATCH, id);
                continue;
            }
            // Chat rules are event-driven and need only chat_read. Do not capture
            // player, inventory or world snapshots for a chat-only watcher.
            if (rule.isChatOnly()) continue;

            // Do not read live player state until an installed module has all
            // of the read permissions required by its conditions.
            if (!snapshotCaptured) {
                snapshot = VectorExtensionSnapshot.capture(client);
                snapshotCaptured = true;
            }
            if (snapshot == null) {
                if (rule.fireOnEnter) clearOnEnterState(PREVIOUS_MATCH, id);
                continue;
            }
            boolean needsItemInventory = rule.triggers.stream()
                    .anyMatch(condition -> VectorExtensionSdk.requiresItemId(condition.type()));
            if (needsItemInventory && !inventorySnapshotCaptured) {
                // Capture own inventory at most once per client tick, and only after
                // a module requiring item counts has an active inventory_read grant.
                inventorySnapshot = VectorInventorySnapshot.capture(client);
                inventorySnapshotCaptured = true;
            }
            boolean needsWorldSnapshot = rule.triggers.stream()
                    .anyMatch(condition -> VectorExtensionSdk.requiresWorldSnapshot(condition.type()));
            if (needsWorldSnapshot && !worldSnapshotCaptured) {
                // Read only the block directly below the current player and local light
                // values; no chunk scan or entity/player lookup is performed.
                worldSnapshot = VectorWorldSnapshot.capture(client);
                worldSnapshotCaptured = true;
            }
            boolean needsStatusEffects = rule.triggers.stream()
                    .anyMatch(condition -> VectorExtensionSdk.requiresStatusEffectSnapshot(condition.type()));
            if (needsStatusEffects && !statusEffectSnapshotCaptured) {
                // Capture active effect IDs from this player only, after the module's
                // status_effects_read permission has been explicitly enabled.
                statusEffectSnapshot = VectorStatusEffectSnapshot.capture(client);
                statusEffectSnapshotCaptured = true;
            }
            boolean matches = rule.matches(snapshot, inventorySnapshot, worldSnapshot, statusEffectSnapshot);
            if (rule.fireOnEnter) {
                if (!shouldFireOnEnter(PREVIOUS_MATCH, id, matches)) continue;
            } else if (!matches) {
                continue;
            }

            // Use a monotonic clock: wall-clock corrections must not shorten or
            // extend a module's cooldown unexpectedly.
            long now = System.nanoTime();
            Long previous = LAST_NOTIFICATION.get(id);
            if (previous != null && !isCooldownElapsed(now, previous, rule.cooldownSeconds)) continue;
            boolean authorized = rule.operations.stream()
                    .allMatch(operation -> VectorOperationRegistry.isAuthorized(id, operation.id()));
            if (!authorized) continue;
            for (VectorOperationRegistry.OperationCall operation : rule.operations) {
                if (!VectorOperationRegistry.execute(id, operation, client)) break;
                // Record cooldown after each successful effect so a later operation
                // failure cannot cause an earlier notification to repeat every tick.
                LAST_NOTIFICATION.put(id, now);
            }
        }
        processPendingChatMessages(client);
    }

    /** Drop queued messages when a server session ends so none leak into the next world. */
    public static synchronized void onSessionEnded() {
        PENDING_CHAT_MESSAGES.clear();
        clearAllOnEnterState(PREVIOUS_MATCH);
    }

    /** Consumes a small bounded batch so chat bursts cannot monopolize a client tick. */
    private static void processPendingChatMessages(MinecraftClient client) {
        int remaining = Math.min(MAX_CHAT_MESSAGES_PER_TICK, PENDING_CHAT_MESSAGES.size());
        while (remaining-- > 0 && !PENDING_CHAT_MESSAGES.isEmpty()) {
            String message = PENDING_CHAT_MESSAGES.removeFirst();
            for (Map.Entry<String, VectorAutomationModuleStore.Rule> entry : RULES.entrySet()) {
                String id = entry.getKey();
                VectorAutomationModuleStore.Rule rule = entry.getValue();
                if (!rule.isChatOnly()
                        || !"installed".equals(VectorExtensionStore.getStatus(id))
                        || !VectorPermissionStore.isExtensionEnabled(id)
                        || !VectorPermissionStore.isExtensionPermissionEnabled(id, "chat_read")
                        || !rule.matchesChatMessage(message)) continue;

                long now = System.nanoTime();
                Long previous = LAST_NOTIFICATION.get(id);
                if (previous != null && !isCooldownElapsed(now, previous, rule.cooldownSeconds)) continue;
                boolean authorized = rule.operations.stream()
                        .allMatch(operation -> VectorOperationRegistry.isAuthorized(id, operation.id()));
                if (!authorized) continue;

                boolean completed = true;
                for (VectorOperationRegistry.OperationCall operation : rule.operations) {
                    if (!VectorOperationRegistry.execute(id, operation, client)) {
                        completed = false;
                        break;
                    }
                }
                if (completed) LAST_NOTIFICATION.put(id, now);
            }
        }
    }

    /** Returns whether the requested cooldown has elapsed between monotonic timestamps. */
    static boolean isCooldownElapsed(long nowNanos, long previousNanos, int cooldownSeconds) {
        if (cooldownSeconds < 0) return false;
        return nowNanos - previousNanos >= cooldownSeconds * 1_000_000_000L;
    }

    /** Removes one module's edge state, for example after its read permission is revoked. */
    static void clearOnEnterState(Map<String, Boolean> previousMatches, String id) {
        previousMatches.remove(id);
    }

    /** Clears all edge state when there is no active player/world continuity. */
    static void clearAllOnEnterState(Map<String, Boolean> previousMatches) {
        previousMatches.clear();
    }

    /** Tracks edge-trigger state and returns true only on a false-to-true transition. */
    static boolean shouldFireOnEnter(Map<String, Boolean> previousMatches, String id, boolean matches) {
        boolean wasMatching = previousMatches.getOrDefault(id, false);
        previousMatches.put(id, matches);
        return matches && !wasMatching;
    }

    /**
     * Revalidates the package even when its parsed rule is cached.
     * Returns false and fail-closes the extension after any integrity failure.
     */
    static synchronized boolean verifyPackageBeforeExecution(String id, MinecraftClient client) {
        return verifyPackageBeforeExecution(id, client, System.nanoTime());
    }

    /** Revalidates a package at most once per second; invalidation always forces an immediate check. */
    static synchronized boolean verifyPackageBeforeExecution(String id, MinecraftClient client, long nowNanos) {
        Long previousCheck = LAST_INTEGRITY_CHECK.get(id);
        if (previousCheck != null && nowNanos >= previousCheck
                && nowNanos - previousCheck < PACKAGE_INTEGRITY_RECHECK_NANOS) {
            return true;
        }
        LAST_INTEGRITY_CHECK.put(id, nowNanos);
        if (VectorExtensionStore.verifyPackageIntegrity(id)) return true;
        LAST_INTEGRITY_CHECK.remove(id);
        RULES.remove(id);
        LAST_NOTIFICATION.remove(id);
        PREVIOUS_MATCH.remove(id);
        if (FAILED.add(id)) {
            VectorPermissionStore.setExtensionEnabled(id, false);
            VectorExtensionStore.setStatus(id, "failed");
            VectorExtensionManager.log(id, "Ошибка проверки целостности во время выполнения; расширение отключено.");
            if (client != null && client.player != null) {
                VectorToastHud.show("VECTOR · " + id,
                        "Расширение отключено: контрольная сумма пакета изменилась.");
            }
        }
        return false;
    }
}
