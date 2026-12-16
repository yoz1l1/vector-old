package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionContextTest {
    @TempDir
    Path gameDirectory;

    private static final String EXTENSION_ID = "context_test";

    @BeforeEach
    void initializePermissions() {
        VectorPermissionStore.initialize(gameDirectory);
        assertTrue(VectorPermissionStore.registerExtension(EXTENSION_ID,
                Set.of("player_status_read", "inventory_read", "world_info_read")));
        assertTrue(VectorPermissionStore.setExtensionEnabled(EXTENSION_ID, true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                EXTENSION_ID, "player_status_read", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                EXTENSION_ID, "inventory_read", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                EXTENSION_ID, "world_info_read", true));
    }

    @Test
    void unsubscribingInventoryDoesNotUnsubscribeWorldOrPlayerSnapshots() {
        VectorExtensionContext context = new VectorExtensionContext(EXTENSION_ID);
        context.subscribeToPlayerSnapshots();
        context.subscribeToInventorySnapshots();
        context.subscribeToWorldSnapshots();

        context.unsubscribeFromInventorySnapshots();

        assertFalse(context.isInventorySnapshotSubscribed());
        assertTrue(context.isWorldSnapshotSubscribed());
        assertTrue(context.isPlayerSnapshotSubscribed());
    }

    @Test
    void unsubscribingWorldDoesNotUnsubscribeInventoryOrPlayerSnapshots() {
        VectorExtensionContext context = new VectorExtensionContext(EXTENSION_ID);
        context.subscribeToPlayerSnapshots();
        context.subscribeToInventorySnapshots();
        context.subscribeToWorldSnapshots();

        context.unsubscribeFromWorldSnapshots();

        assertTrue(context.isInventorySnapshotSubscribed());
        assertFalse(context.isWorldSnapshotSubscribed());
        assertTrue(context.isPlayerSnapshotSubscribed());
    }

    @Test
    void clearingSubscriptionsOnDeactivationStopsEveryDataStream() {
        VectorExtensionContext context = new VectorExtensionContext(EXTENSION_ID);
        context.subscribeToPlayerSnapshots();
        context.subscribeToInventorySnapshots();
        context.subscribeToWorldSnapshots();

        context.clearSubscriptions();

        assertFalse(context.isPlayerSnapshotSubscribed());
        assertFalse(context.isInventorySnapshotSubscribed());
        assertFalse(context.isWorldSnapshotSubscribed());
    }
}
