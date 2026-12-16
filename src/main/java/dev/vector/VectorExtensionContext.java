package dev.vector;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Capability-limited context exposed to a VECTOR extension.
 *
 * It intentionally does not expose MinecraftClient, Fabric internals,
 * arbitrary command execution, or unrestricted game actions.
 */
public final class VectorExtensionContext {
    private final String extensionId;
    private boolean playerSnapshotSubscribed;
    private boolean inventorySnapshotSubscribed;
    private boolean worldSnapshotSubscribed;

    VectorExtensionContext(String extensionId) {
        this.extensionId = Objects.requireNonNull(extensionId, "extensionId");
    }

    public String getExtensionId() {
        return extensionId;
    }

    /** True only when the extension itself is approved and this exact permission is enabled. */
    public boolean hasPermission(String permissionId) {
        return VectorPermissionStore.isExtensionPermissionEnabled(extensionId, permissionId);
    }

    /** Throws rather than allowing an extension to silently proceed without a grant. */
    public void requirePermission(String permissionId) {
        if (!hasPermission(permissionId)) {
            throw new SecurityException("Расширению " + extensionId
                    + " не выдано разрешение: " + permissionId);
        }
    }

    /** Subscribe to scalar player snapshots; requires the separately granted player_status_read permission. */
    public void subscribeToPlayerSnapshots() {
        requirePermission("player_status_read");
        playerSnapshotSubscribed = true;
    }

    /** Stop receiving player snapshots. */
    public void unsubscribeFromPlayerSnapshots() {
        playerSnapshotSubscribed = false;
    }

    /** Subscribe to bounded inventory snapshots; requires inventory_read. */
    public void subscribeToInventorySnapshots() {
        requirePermission("inventory_read");
        inventorySnapshotSubscribed = true;
    }

    public void unsubscribeFromInventorySnapshots() {
        inventorySnapshotSubscribed = false;
        worldSnapshotSubscribed = false;
    }

    boolean isInventorySnapshotSubscribed() {
        return inventorySnapshotSubscribed;
    }

    boolean isPlayerSnapshotSubscribed() {
        return playerSnapshotSubscribed;
    }

    /** Subscribe to bounded local world snapshots; requires world_info_read. */
    public void subscribeToWorldSnapshots() {
        requirePermission("world_info_read");
        worldSnapshotSubscribed = true;
    }

    /** Stop receiving local world snapshots. */
    public void unsubscribeFromWorldSnapshots() {
        worldSnapshotSubscribed = false;
    }

    boolean isWorldSnapshotSubscribed() {
        return worldSnapshotSubscribed;
    }

    void clearSubscriptions() {
        playerSnapshotSubscribed = false;
        inventorySnapshotSubscribed = false;
    }

    /** Persistent, extension-specific data directory, kept outside the mod JAR. */
    public Path getStorageDirectory() {
        return VectorExtensionStore.getExtensionDataDirectory(extensionId);
    }

    /** Writes a diagnostic entry without exposing a logger implementation or game internals. */
    public void log(String message) {
        VectorExtensionManager.log(extensionId, message);
    }

    /** Displays a short status message only when the extension declares and has hud_notify permission. */
    public void notifyUser(String message) {
        requirePermission("hud_notify");
        if (message == null || message.isBlank()) return;
        VectorHud.setResponse("[ " + extensionId + " ] " + message.trim());
    }
}
