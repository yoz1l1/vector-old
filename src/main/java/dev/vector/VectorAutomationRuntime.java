package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    private VectorAutomationRuntime() {}

    public static synchronized void initialize() {
        RULES.clear();
        LAST_NOTIFICATION.clear();
        PREVIOUS_MATCH.clear();
        FAILED.clear();
    }

    /** Drops cached state after an extension manifest/spec update. */
    public static synchronized void invalidate(String extensionId) {
        if (extensionId == null) return;
        RULES.remove(extensionId);
        LAST_NOTIFICATION.remove(extensionId);
        PREVIOUS_MATCH.remove(extensionId);
        FAILED.remove(extensionId);
    }

    /** Must be called on END_CLIENT_TICK. */
    public static synchronized void tick(MinecraftClient client) {
        VectorExtensionSnapshot snapshot = null;
        boolean snapshotCaptured = false;
        if (client == null || client.player == null) {
            // A disconnect/player replacement breaks continuity: the next matching
            // tick in a world must count as a fresh entry.
            clearAllOnEnterState(PREVIOUS_MATCH);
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
                continue;
            }
            // Cached rules are not trusted indefinitely: verify the on-disk package
            // before every execution so post-load tampering is detected as well.
            if (!verifyPackageBeforeExecution(id, client)) continue;

            Path specFile = VectorExtensionStore.getExtensionDirectory(id).resolve("automation.json");
            if (!Files.isRegularFile(specFile)) {
                // This ID is no longer a declarative module. Do not retain stale
                // edge/cooldown state if its package has changed type.
                RULES.remove(id);
                LAST_NOTIFICATION.remove(id);
                PREVIOUS_MATCH.remove(id);
                continue; // Trusted Java extensions are handled by VectorExtensionManager.
            }

            VectorAutomationModuleStore.Rule rule = RULES.get(id);
            if (rule == null) {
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
        if (VectorExtensionStore.verifyPackageIntegrity(id)) return true;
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
