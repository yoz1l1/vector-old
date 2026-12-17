package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorAutomationModuleEditingTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
        VectorExtensionManager.initialize(gameDirectory);
        VectorAutomationRuntime.initialize();
    }

    @Test
    void naturalLanguageEditUpdatesSameModuleAndPreservesExistingPermissionChoices() throws Exception {
        String original = """
                {
                  "displayName": "Health alert",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 8}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Check health"}}]
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(original);
        assertTrue(VectorExtensionStore.approveExtension(id));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "player_status_read", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "hud_notify", true));

        String revised = """
                {
                  "displayName": "Health and hunger alert",
                  "cooldownSeconds": 45,
                  "triggers": [
                    {"type": "health_below", "threshold": 7},
                    {"type": "hunger_below", "threshold": 10}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Check health and food"}},
                    {"id": "hud.sound", "arguments": {"message": "alert"}}
                  ]
                }
                """;

        String updatedId = VectorAutomationModuleStore.updateExistingModule(id, revised);

        assertEquals(id, updatedId);
        assertEquals("Health and hunger alert", VectorExtensionStore.getDisplayName(id));
        assertEquals("1.0.1", VectorExtensionStore.getVersion(id));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(2, rule.triggers.size());
        assertEquals(2, rule.operations.size());
        Map<String, Boolean> permissions = VectorPermissionStore.getExtensionPermissions(id);
        assertTrue(permissions.get("player_status_read"));
        assertTrue(permissions.get("hud_notify"));
        assertFalse(permissions.get("hud_sound"));
        assertTrue(VectorExtensionStore.verifyPackageIntegrity(id));
    }

    @Test
    void pendingModuleCannotBeEditedBeforeApproval() throws Exception {
        String original = """
                {
                  "displayName": "Pending alert",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 8}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Check health"}}]
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(original);

        assertThrows(IOException.class,
                () -> VectorAutomationModuleStore.updateExistingModule(id, original));
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
    }
}
