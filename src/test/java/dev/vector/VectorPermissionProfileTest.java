package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VectorPermissionProfileTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
    }

    @Test
    void customProfilesPersistAndCanBeUpdatedAndDeleted() throws Exception {
        String id = VectorPermissionStore.createPermissionProfile(
                "Уведомления и мир", Set.of("hud_notify", "world_info_read"));

        assertNotNull(id);
        var profile = VectorPermissionStore.getPermissionProfile(id);
        assertNotNull(profile);
        assertEquals("Уведомления и мир", profile.name());
        assertEquals(Set.of("hud_notify", "world_info_read"), Set.copyOf(profile.permissionIds()));

        VectorPermissionStore.initialize(gameDirectory);
        assertNotNull(VectorPermissionStore.getPermissionProfile(id));

        assertTrue(VectorPermissionStore.updatePermissionProfile(id, "Только HUD", Set.of("hud_notify")));
        assertEquals(List.of("hud_notify"),
                VectorPermissionStore.getPermissionProfile(id).permissionIds());
        assertTrue(VectorPermissionStore.deletePermissionProfile(id));
        assertNull(VectorPermissionStore.getPermissionProfile(id));
    }

    @Test
    void profileCreationRejectsUnknownEmptyAndDuplicateDefinitions() {
        assertNull(VectorPermissionStore.createPermissionProfile("Пустой", Set.of()));
        assertNull(VectorPermissionStore.createPermissionProfile("Неверный", Set.of("custom_magic_permission")));
        String first = VectorPermissionStore.createPermissionProfile("Мой набор", Set.of("hud_notify"));
        assertNotNull(first);
        assertNull(VectorPermissionStore.createPermissionProfile("мой набор", Set.of("chat_send")));
        assertFalse(VectorPermissionStore.updatePermissionProfile(first, " ", Set.of("hud_notify")));
    }

    @Test
    void applyingProfileGrantsOnlyCapabilitiesDeclaredByAnEnabledModule() {
        Map<String, String> declared = Map.of(
                "hud_notify", VectorExtensionSdk.getPermissionCatalog().get("hud_notify"),
                "chat_send", VectorExtensionSdk.getPermissionCatalog().get("chat_send"));
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "profile_target", "Profile target", "1.0.0", declared));
        assertTrue(VectorPermissionStore.setExtensionEnabled("profile_target", true));
        assertTrue(VectorExtensionStore.setStatus("profile_target", "installed"));

        String profileId = VectorPermissionStore.createPermissionProfile(
                "HUD plus world", Set.of("hud_notify", "world_info_read"));
        assertNotNull(profileId);

        assertEquals(1, VectorPermissionStore.applyPermissionProfile(profileId, "profile_target"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("profile_target", "hud_notify"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("profile_target", "chat_send"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("profile_target", "world_info_read"));
    }

    @Test
    void profileCannotGrantBeforeModuleApprovalOrEnablement() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "profile_pending", "Pending profile", "1.0.0",
                Map.of("hud_notify", VectorExtensionSdk.getPermissionCatalog().get("hud_notify"))));
        String profileId = VectorPermissionStore.createPermissionProfile(
                "HUD", Set.of("hud_notify"));
        assertNotNull(profileId);

        assertEquals(-1, VectorPermissionStore.applyPermissionProfile(profileId, "profile_pending"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("profile_pending", "hud_notify"));
    }

    @Test
    void malformedStoredProfilesAreIgnoredWithoutBreakingBuiltinPermissions() throws Exception {
        Path file = VectorPermissionStore.getFile();
        String json = Files.readString(file);
        json = json.replace("\"extensions\": {}", """
                "extensions": {},
                  "profiles": {
                    "profile_000000000000": {"name": "Bad", "permissions": ["unknown_capability"]}
                  }
                """);
        Files.writeString(file, json);

        assertDoesNotThrow(() -> VectorPermissionStore.initialize(gameDirectory));
        assertTrue(VectorPermissionStore.getPermissionProfiles().isEmpty());
        assertFalse(VectorPermissionStore.isBuiltInEnabled("drop"));
    }
}
