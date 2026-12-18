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
                Map.of("hud_notify", "HUD", "voice_speak", "Voice only", "chat_send", "Chat", "hud_actionbar", "Actionbar", "hud_title", "Title", "hud_subtitle", "Subtitle", "hud_sound", "Sound", "inventory_hotbar_select", "Select hotbar", "inventory_consume", "Consume food")));
        assertTrue(VectorExtensionStore.approveExtension("ops_test"));
    }

    @Test
    void exposesClosedOperationCatalogAndPermissionMapping() {
        assertEquals(java.util.Set.of("hud.notify", "hud.notify_voice", "voice.speak", "chat.send", "hud.actionbar", "hud.title", "hud.subtitle", "hud.sound", "inventory.select_hotbar_slot", "player.eat_food"),
                VectorOperationRegistry.getCatalog().keySet());
        assertTrue(VectorOperationRegistry.getCatalog().get("hud.notify_voice").contains("произносит"));
        assertEquals("hud_notify", VectorOperationRegistry.getRequiredPermission("hud.notify_voice"));
        assertTrue(VectorOperationRegistry.getCatalog().get("voice.speak").contains("только"));
        assertEquals("voice_speak", VectorOperationRegistry.getRequiredPermission("voice.speak"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("voice_speak").contains("без вывода"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_actionbar"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().containsKey("hud_actionbar"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_actionbar").contains("actionbar"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_title"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_title").contains("заголовки"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_subtitle"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_subtitle").contains("подзаголовки"));
        assertTrue(VectorOperationRegistry.getRequiredPermissions().containsKey("hud_sound"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("hud_sound").contains("звуковые сигналы"));
        assertEquals("inventory_hotbar_select",
                VectorOperationRegistry.getRequiredPermission("inventory.select_hotbar_slot"));
        assertEquals("inventory_consume", VectorOperationRegistry.getRequiredPermission("player.eat_food"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("inventory_consume").contains("пищу"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().get("inventory_hotbar_select").contains("слот хотбара"));
        assertFalse(VectorOperationRegistry.getCatalog().containsKey("player_movement"));
    }

    @Test
    void parsesMultipleOperationsAndRejectsUnknownOrUnsafeOperations() throws Exception {
        var calls = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"hud.notify\",\"arguments\":{\"message\":\"Ready\"}},"
                        + "{\"id\":\"hud.actionbar\",\"arguments\":{\"message\":\"Status\"}},"
                        + "{\"id\":\"hud.title\",\"arguments\":{\"message\":\"Welcome\"}}]").getAsJsonArray());
        assertEquals(3, calls.size());
        var voiceNotice = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"hud.notify_voice\",\"arguments\":{\"message\":\"Господин, будьте осторожны.\"}}]")
                .getAsJsonArray()).get(0);
        assertEquals("hud.notify_voice", voiceNotice.id());
        assertEquals("Господин, будьте осторожны.", voiceNotice.message());
        var voiceOnly = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"voice.speak\",\"arguments\":{\"message\":\"Здоровье ниже порога.\"}}]")
                .getAsJsonArray()).get(0);
        assertEquals("voice.speak", voiceOnly.id());
        assertEquals("Здоровье ниже порога.", voiceOnly.message());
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

        var hotbar = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"inventory.select_hotbar_slot\",\"arguments\":{\"message\":\"9\"}}]")
                .getAsJsonArray()).get(0);
        var eatFood = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"player.eat_food\",\"arguments\":{\"message\":\"until_full\"}}]")
                .getAsJsonArray()).get(0);
        assertEquals("player.eat_food", eatFood.id());
        assertEquals("until_full", eatFood.message());
        assertThrows(java.io.IOException.class, () -> VectorOperationRegistry.parseOperations(
                JsonParser.parseString("[{\"id\":\"player.eat_food\",\"arguments\":{\"message\":\"minecraft:bread\"}}]")
                        .getAsJsonArray()));
        assertEquals("9", hotbar.message());
        assertTrue(VectorOperationRegistry.isValidHotbarSlotMessage("1"));
        assertTrue(VectorOperationRegistry.isValidHotbarSlotMessage("9"));
        for (String invalid : java.util.Set.of("0", "10", "-1", "1.0", "a", "")) {
            assertFalse(VectorOperationRegistry.isValidHotbarSlotMessage(invalid));
        }
        assertThrows(java.io.IOException.class, () -> VectorOperationRegistry.parseOperations(
                JsonParser.parseString("[{\"id\":\"inventory.select_hotbar_slot\",\"arguments\":{\"message\":\"10\"}}]")
                        .getAsJsonArray()));
    }

    @Test
    void requiresPerOperationPermissionAtExecutionTime() throws Exception {
        var call = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"hud.notify\",\"arguments\":{\"message\":\"Ready\"}}]")
                .getAsJsonArray()).get(0);
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", call.id()));
        var voiceOnly = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"voice.speak\",\"arguments\":{\"message\":\"Проверка\"}}]")
                .getAsJsonArray()).get(0);
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", voiceOnly.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("ops_test", "voice_speak", true));
        assertTrue(VectorOperationRegistry.isAuthorized("ops_test", voiceOnly.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("ops_test", "voice_speak", false));
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", voiceOnly.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("ops_test", "hud_notify", true));
        assertTrue(VectorOperationRegistry.isAuthorized("ops_test", call.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("ops_test", "hud_notify", false));
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", call.id()));

        var hotbarCall = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"inventory.select_hotbar_slot\",\"arguments\":{\"message\":\"3\"}}]")
                .getAsJsonArray()).get(0);
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", hotbarCall.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "ops_test", "inventory_hotbar_select", true));
        assertTrue(VectorOperationRegistry.isAuthorized("ops_test", hotbarCall.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "ops_test", "inventory_hotbar_select", false));
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", hotbarCall.id()));

        var eatFood = VectorOperationRegistry.parseOperations(JsonParser.parseString(
                "[{\"id\":\"player.eat_food\",\"arguments\":{\"message\":\"until_full\"}}]")
                .getAsJsonArray()).get(0);
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", eatFood.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "ops_test", "inventory_consume", true));
        assertTrue(VectorOperationRegistry.isAuthorized("ops_test", eatFood.id()));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "ops_test", "inventory_consume", false));
        assertFalse(VectorOperationRegistry.isAuthorized("ops_test", eatFood.id()));
    }
}
