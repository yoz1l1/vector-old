package dev.vector;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VectorPermissionStoreTest {
    @TempDir
    Path gameDirectory;

    @AfterEach
    void resetLegacyDefaults() {
        VectorConfig.permissionInventory = true;
        VectorConfig.permissionDrop = false;
        VectorConfig.permissionSettings = true;
        VectorConfig.permissionMenuCommands = true;
        VectorConfig.permissionChatSend = false;
    }

    @Test
    void extensionPermissionsPersistAcrossStoreReinitialization() {
        VectorConfig.permissionInventory = true;
        VectorPermissionStore.initialize(gameDirectory);

        assertTrue(VectorPermissionStore.registerExtension("alpha", Set.of("hud_notify")));
        assertFalse(VectorPermissionStore.isExtensionEnabled("alpha"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("alpha", "hud_notify"));

        assertTrue(VectorPermissionStore.setExtensionEnabled("alpha", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("alpha", "hud_notify", true));
        assertTrue(VectorPermissionStore.setBuiltInEnabled("inventory", false));

        // Simulates the store being reconstructed after a game/mod restart.
        VectorPermissionStore.initialize(gameDirectory);

        assertTrue(VectorPermissionStore.isExtensionEnabled("alpha"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("alpha", "hud_notify"));
        assertFalse(VectorPermissionStore.isBuiltInEnabled("inventory"));
    }

    @Test
    void extensionPermissionsAreIsolatedAndNewCapabilitiesDefaultOff() {
        VectorPermissionStore.initialize(gameDirectory);

        assertTrue(VectorPermissionStore.registerExtension("alpha", Set.of("hud_notify")));
        assertTrue(VectorPermissionStore.registerExtension("beta", Set.of("hud_notify", "new_capability")));

        assertTrue(VectorPermissionStore.setExtensionEnabled("alpha", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("alpha", "hud_notify", true));

        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("beta", "hud_notify"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("beta", "new_capability"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("alpha", "hud_notify"));
        assertFalse(VectorPermissionStore.isBuiltInEnabled("unknown_permission"));
    }

    @Test
    void corruptCanonicalFileFailsClosedInsteadOfRestoringLegacyGrants() throws IOException {
        VectorConfig.permissionInventory = true;
        VectorConfig.permissionDrop = true;
        Path permissions = gameDirectory.resolve("vector-data/permissions/permissions.json");
        Files.createDirectories(permissions.getParent());
        Files.writeString(permissions, "{ this is not valid JSON");

        VectorPermissionStore.initialize(gameDirectory);

        assertFalse(VectorPermissionStore.isBuiltInEnabled("inventory"));
        assertFalse(VectorPermissionStore.isBuiltInEnabled("drop"));
        assertFalse(VectorPermissionStore.isBuiltInEnabled("chat_send"));
        assertTrue(Files.exists(permissions));
        try (var files = Files.list(permissions.getParent())) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().startsWith("permissions.corrupt-")));
        }
    }
    @Test
    void unknownOrFractionalSchemaVersionsAreQuarantinedAndFailClosed() throws IOException {
        for (String schema : new String[]{"2", "1.5"}) {
            Path isolatedGameDir = gameDirectory.resolve("schema-" + schema.replace('.', '-'));
            Path permissions = isolatedGameDir.resolve("vector-data/permissions/permissions.json");
            Files.createDirectories(permissions.getParent());
            Files.writeString(permissions, """
                    {
                      "schemaVersion": %s,
                      "builtin": {"inventory": true, "drop": true},
                      "extensions": {}
                    }
                    """.formatted(schema));

            VectorPermissionStore.initialize(isolatedGameDir);

            assertFalse(VectorPermissionStore.isBuiltInEnabled("inventory"));
            assertFalse(VectorPermissionStore.isBuiltInEnabled("drop"));
            try (var files = Files.list(permissions.getParent())) {
                assertTrue(files.anyMatch(file -> file.getFileName().toString().startsWith("permissions.corrupt-")));
            }
        }
    }

    @Test
    void malformedPermissionValuesAreDeniedWithoutCrashingInitialization() throws IOException {
        Path permissions = gameDirectory.resolve("vector-data/permissions/permissions.json");
        Files.createDirectories(permissions.getParent());
        Files.writeString(permissions, """
                {
                  "schemaVersion": 1,
                  "builtin": {
                    "inventory": "true",
                    "drop": 1,
                    "settings": false,
                    "menu_commands": true,
                    "chat_send": null
                  },
                  "extensions": {
                    "broken_extension": {
                      "enabled": "true",
                      "permissions": {
                        "hud_notify": "true",
                        "other_capability": 1
                      }
                    }
                  }
                }
                """);

        assertDoesNotThrow(() -> VectorPermissionStore.initialize(gameDirectory));
        assertFalse(VectorPermissionStore.isBuiltInEnabled("inventory"));
        assertFalse(VectorPermissionStore.isBuiltInEnabled("drop"));
        assertTrue(VectorPermissionStore.isBuiltInEnabled("menu_commands"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("broken_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("broken_extension", "hud_notify"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("broken_extension", "other_capability"));
        assertTrue(VectorPermissionStore.removeDisabledExtension("broken_extension"));
    }

}
