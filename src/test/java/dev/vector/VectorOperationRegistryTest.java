package dev.vector;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorOperationRegistryTest {
    @TempDir Path gameDirectory;

    @BeforeEach
    void initialize() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
        VectorExtensionManager.initialize(gameDirectory);
        assertTrue(VectorExtensionStore.registerPendingExtension("ops_test", "Operations test", "1.0.0",
                Map.of("hud_notify", "HUD", "chat_send", "Chat", "hud_actionbar", "Actionbar", "hud_title", "Title", "hud_subtitle", "Subtitle", "hud_sound", "Sound")));
        assertTrue(VectorExtensionStore.approveExtension("ops_test"));
    }

    @Test
    void exposesClosedOperationCatalogAndPermissionMapping() {
        assertEquals(java.util.Set.of("hud.notify", "chat.send", "hud.actionbar", "hud.title", "hud.subtitle", "hud.sound"),
                VectorOperationRegistry.getCatalog().keySet());
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_actionbar"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().containsKey("hud_actionbar"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_actionbar").contains("actionbar"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_title"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_title").contains("заголовки"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_subtitle"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_subtitle").contains("подзаголовки"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_sound"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_sound").contains("звуковые сигналы"));
        assertFalse(VectorOperationRegistry.getCatalog().containsKey("player_movement"));
    }

    @Test
    void parsesMultipleOperationsAndRejectsUnknownOrUnsafeOperations() throws Exception {
        var calls = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"hud.notify\",\"arguments\":{\"message\":\"Ready\"}},"
                        + "{\"id\":\"hud.actionbar\",\"arguments\":{\"message\":\"Status\"}},"
                        + "{\"id\":\"hud.title\",\"arguments\":{\"message\":\"Welcome\"}}]").getAsJsonArray());
        assertEquals(3, calls.size());
        assertThrows(java.io.IOException.class, () -> VectorOperationRegistry.parseOperations(
                JsonParser.parseString("[{\"id\":\"player_movement\",\"arguments\":{\"message\":\"go\"}}]")
                        .getAsJsonArray()));
        assertThrows(java.io.IOException.class, () -> VectorOperationRegistry.parseOperations(
                JsonParser.parseString("[{\"id\":\"chat.send\",\"arguments\":{\"message\":\"/op\"}}]")
                        .getAsJsonArray()));
        var sound = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"hud.sound\",\"arguments\":{\"message\":\"success\"}}]")
                .getAsJsonArray()).get(0);
        assertEquals("success", sound.message());
        assertThrows(java.io.IOException.class, () -> VectorOperationRegistry.parseOperations(
                JsonParser.parseString("[{\"id\":\"hud.sound\",\"arguments\":{\"message\":\"arbitrary.sound\"}}]")
                        .getAsJsonArray()));
    }

    @Test
    void requiresPerOperationPermissionAtExecutionTime() throws Exception {
        var call = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"hud.notify\",\"arguments\":{\"message\":\"Ready\"}}]")
                .getAsJsonArray()).get(0);
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", call.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("ops_test", "hud_notify", true));
        assertTrue(VectorOperationRegistry.isAuthorized("ops_test", call.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("ops_test", "hud_notify", false));
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", call.id()));
    }
}
