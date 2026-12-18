package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionSdkTest {
    @TempDir Path gameDirectory;

    @Test
    void exposesOnlyExplicitlySupportedCapabilities() {
        assertEquals(1, VectorExtensionSdk.API_VERSION);
        assertEquals(java.util.Set.of("hunger_below", "health_below", "durability_below", "experience_level_below", "air_below", "world_time_below", "weather_raining", "weather_thundering", "selected_hotbar_slot", "selected_hotbar_item_count_below", "player_on_ground", "player_sprinting", "player_sneaking", "player_swimming", "player_in_water", "player_climbing", "player_fall_flying", "player_in_lava", "player_wet", "weather_clear", "selected_hotbar_item_empty", "inventory_empty", "inventory_occupied_slots_below", "world_time_period", "world_dimension", "biome_category", "structure_category", "player_y_below", "player_y_above", "player_x_below", "player_x_above", "player_z_below", "player_z_above", "health_at_most", "inventory_item_count_below", "inventory_item_count_at_least", "saturation_below", "selected_hotbar_item_is", "block_below_is", "block_light_below", "sky_light_below", "status_effect_active", "status_effect_absent", "status_effect_duration_below", "status_effect_level_at_least", "offhand_item_is", "armor_item_equipped", "chat_message_contains"),
                VectorExtensionSdk.getTriggerIds());
        assertEquals(java.util.Set.of("notify", "chat_send"), VectorExtensionSdk.getActionIds());
        assertEquals(java.util.Set.of("player_movement", "camera_control", "auto_aim", "game_exit", "nearby_players_read", "player_list_read"),
                VectorExtensionSdk.getBlockedCapabilityIds());
        assertEquals(java.util.Set.of("player_status_read", "world_info_read", "inventory_read", "player_position_read", "status_effects_read", "chat_read"),
                VectorExtensionSdk.getTriggerPermissions().keySet());
        assertEquals("chat_read", VectorExtensionSdk.getRequiredPermission("chat_message_contains"));
        assertTrue(VectorExtensionSdk.requiresChatPhrase("chat_message_contains"));
        assertTrue(VectorExtensionSdk.isValidChatPhrase("набор в полицию"));
        assertFalse(VectorExtensionSdk.isValidChatPhrase("!!!"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("hunger_below"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("saturation_below"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("selected_hotbar_item_is"));
        assertTrue(VectorExtensionSdk.requiresItemId("offhand_item_is"));
        assertTrue(VectorExtensionSdk.requiresItemId("armor_item_equipped"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("offhand_item_is"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("armor_item_equipped"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("world_time_below"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("block_below_is"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("block_light_below"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("sky_light_below"));
        assertEquals(1, VectorExtensionSdk.getTrigger("block_below_is").maximumThreshold());
        assertTrue(VectorExtensionSdk.requiresBlockId("block_below_is"));
        assertFalse(VectorExtensionSdk.requiresBlockId("block_light_below"));
        assertTrue(VectorExtensionSdk.requiresWorldSnapshot("block_below_is"));
        assertTrue(VectorExtensionSdk.requiresWorldSnapshot("block_light_below"));
        assertTrue(VectorExtensionSdk.requiresWorldSnapshot("sky_light_below"));
        assertFalse(VectorExtensionSdk.requiresWorldSnapshot("world_time_below"));
        assertTrue(VectorExtensionSdk.isValidBlockId("minecraft:stone"));
        assertTrue(VectorExtensionSdk.requiresStatusEffectId("status_effect_active"));
        assertTrue(VectorExtensionSdk.requiresStatusEffectId("status_effect_absent"));
        assertTrue(VectorExtensionSdk.requiresStatusEffectId("status_effect_duration_below"));
        assertTrue(VectorExtensionSdk.requiresStatusEffectId("status_effect_level_at_least"));
        assertEquals(72000, VectorExtensionSdk.getTrigger("status_effect_duration_below").maximumThreshold());
        assertEquals(256, VectorExtensionSdk.getTrigger("status_effect_level_at_least").maximumThreshold());
        assertFalse(VectorExtensionSdk.requiresStatusEffectId("health_below"));
        assertTrue(VectorExtensionSdk.requiresStatusEffectSnapshot("status_effect_active"));
        assertEquals("status_effects_read", VectorExtensionSdk.getRequiredPermission("status_effect_active"));
        assertEquals("status_effects_read", VectorExtensionSdk.getRequiredPermission("status_effect_absent"));
        assertTrue(VectorExtensionSdk.isValidStatusEffectId("minecraft:speed"));
        assertTrue(VectorExtensionSdk.isValidStatusEffectId("example:custom_effect"));
        assertFalse(VectorExtensionSdk.isValidStatusEffectId("../../speed"));
        assertFalse(VectorExtensionSdk.isValidStatusEffectId("Minecraft:Speed"));
        assertFalse(VectorExtensionSdk.isValidBlockId("../../outside"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("world_time_period"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("world_dimension"));
        assertEquals(2, VectorExtensionSdk.getTrigger("world_dimension").maximumThreshold());
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("biome_category"));
        assertEquals(12, VectorExtensionSdk.getTrigger("biome_category").maximumThreshold());
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("structure_category"));
        assertEquals(16, VectorExtensionSdk.getTrigger("structure_category").maximumThreshold());
        assertEquals("player_position_read", VectorExtensionSdk.getRequiredPermission("player_y_below"));
        assertEquals("player_position_read", VectorExtensionSdk.getRequiredPermission("player_y_above"));
        assertEquals(-2048, VectorExtensionSdk.getTrigger("player_y_above").minimumThreshold());
        assertEquals(2048, VectorExtensionSdk.getTrigger("player_y_above").maximumThreshold());
        for (String id : java.util.Set.of("player_x_below", "player_x_above", "player_z_below", "player_z_above")) {
            assertEquals("player_position_read", VectorExtensionSdk.getRequiredPermission(id));
            assertEquals(-30_000_001, VectorExtensionSdk.getTrigger(id).minimumThreshold());
            assertEquals(30_000_001, VectorExtensionSdk.getTrigger(id).maximumThreshold());
        }
        assertEquals(-2048, VectorExtensionSdk.getTrigger("player_y_below").minimumThreshold());
        assertEquals(2048, VectorExtensionSdk.getTrigger("player_y_below").maximumThreshold());
        assertEquals(3, VectorExtensionSdk.getTrigger("world_time_period").maximumThreshold());
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("weather_raining"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("weather_thundering"));
        assertEquals("world_info_read", VectorExtensionSdk.getRequiredPermission("weather_clear"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("selected_hotbar_item_empty"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("inventory_empty"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("inventory_occupied_slots_below"));
        assertEquals(41, VectorExtensionSdk.getTrigger("inventory_occupied_slots_below").maximumThreshold());
        for (String id : java.util.Set.of("inventory_item_count_below", "inventory_item_count_at_least")) {
            assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission(id));
            assertEquals(1, VectorExtensionSdk.getTrigger(id).minimumThreshold());
            assertEquals(VectorInventorySnapshot.MAX_TOTAL_ITEM_COUNT, VectorExtensionSdk.getTrigger(id).maximumThreshold());
        }
        assertTrue(VectorExtensionSdk.requiresItemId("inventory_item_count_below"));
        assertFalse(VectorExtensionSdk.requiresItemId("health_below"));
        assertTrue(VectorExtensionSdk.requiresItemId("selected_hotbar_item_is"));
        assertTrue(VectorExtensionSdk.isValidItemId("minecraft:diamond"));
        assertTrue(VectorExtensionSdk.isValidItemId("example:blue_gem"));
        assertFalse(VectorExtensionSdk.isValidItemId("../diamond"));
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("selected_hotbar_slot"));
        assertEquals(0, VectorExtensionSdk.getTrigger("selected_hotbar_slot").minimumThreshold());
        assertEquals(8, VectorExtensionSdk.getTrigger("selected_hotbar_slot").maximumThreshold());
        assertEquals("inventory_read", VectorExtensionSdk.getRequiredPermission("selected_hotbar_item_count_below"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_on_ground"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_sprinting"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_sneaking"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_swimming"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_in_water"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_climbing"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_fall_flying"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_in_lava"));
        assertEquals("player_status_read", VectorExtensionSdk.getRequiredPermission("player_wet"));
        assertEquals(1, VectorExtensionSdk.getTrigger("player_sprinting").minimumThreshold());
        assertEquals(1, VectorExtensionSdk.getTrigger("player_sprinting").maximumThreshold());
        assertEquals(1, VectorExtensionSdk.getTrigger("player_on_ground").minimumThreshold());
        assertEquals(1, VectorExtensionSdk.getTrigger("player_on_ground").maximumThreshold());
        assertEquals(1, VectorExtensionSdk.getTrigger("selected_hotbar_item_count_below").minimumThreshold());
        assertEquals(99, VectorExtensionSdk.getTrigger("selected_hotbar_item_count_below").maximumThreshold());
    }

    @Test
    void triggerAndActionDescriptorsExposeTheirActualLimits() {
        var hunger = VectorExtensionSdk.getTrigger("hunger_below");
        assertNotNull(hunger);
        assertEquals(1, hunger.minimumThreshold());
        assertEquals(19, hunger.maximumThreshold());

        var durability = VectorExtensionSdk.getTrigger("durability_below");
        assertEquals(99, durability.maximumThreshold());

        var notify = VectorExtensionSdk.getAction("notify");
        assertNotNull(notify);
        assertEquals(120, notify.maximumTextLength());
        assertEquals("hud_notify", notify.requiredPermission());

        var chatSend = VectorExtensionSdk.getAction("chat_send");
        assertNotNull(chatSend);
        assertEquals(VectorExtensionSdk.MAX_CHAT_MESSAGE_LENGTH, chatSend.maximumTextLength());
        assertEquals("chat_send", chatSend.requiredPermission());
        assertNull(VectorExtensionSdk.getAction("run_command"));
    }

    @Test
    void modelContractIncludesSameVersionAndBoundariesAsValidator() {
        String contract = VectorExtensionSdk.getModelContract();
        assertTrue(contract.contains("API version: 1"));
        assertTrue(contract.contains("hunger_below"));
        assertTrue(contract.contains("health_below"));
        assertTrue(contract.contains("durability_below"));
        assertTrue(contract.contains("experience_level_below"));
        assertTrue(contract.contains("air_below"));
        assertTrue(contract.contains("airSupply"));
        assertTrue(contract.contains("world_time_below"));
        assertTrue(contract.contains("world_time_period"));
        assertTrue(contract.contains("world_dimension"));
        assertTrue(contract.contains("biome_category"));
        assertTrue(contract.contains("structure_category"));
        assertTrue(contract.contains("player_y_below"));
        assertTrue(contract.contains("player_y_above"));
        assertTrue(contract.contains("player_x_below/player_x_above"));
        assertTrue(contract.contains("player_z_below/player_z_above"));
        assertTrue(contract.contains("строго выше порога"));
        assertTrue(contract.contains("строго ниже порога"));
        assertTrue(contract.contains("уже загруженные чанки без поиска и генерации"));
        assertTrue(contract.contains("weather_raining"));
        assertTrue(contract.contains("weather_thundering"));
        assertTrue(contract.contains("weather_clear"));
        assertTrue(contract.contains("selected_hotbar_item_empty"));
        assertTrue(contract.contains("inventory_empty"));
        assertTrue(contract.contains("inventory_occupied_slots_below"));
        assertTrue(contract.contains("inventory_item_count_below"));
        assertTrue(contract.contains("inventory_item_count_at_least"));
        assertTrue(contract.contains("offhand_item_is"));
        assertTrue(contract.contains("armor_item_equipped"));
        assertTrue(contract.contains("status_effect_active"));
        assertTrue(contract.contains("status_effect_absent"));
        assertTrue(contract.contains("status_effect_duration_below"));
        assertTrue(contract.contains("status_effect_level_at_least"));
        assertTrue(contract.contains("statusEffectId"));
        assertTrue(contract.contains("itemId is a namespaced item registry ID"));
        assertTrue(contract.contains("selected_hotbar_slot"));
        assertTrue(contract.contains("selected_hotbar_item_count_below"));
        assertTrue(contract.contains("player_on_ground"));
        assertTrue(contract.contains("onGround"));
        assertTrue(contract.contains("player_sprinting"));
        assertTrue(contract.contains("sprinting"));
        assertTrue(contract.contains("player_sneaking"));
        assertTrue(contract.contains("player_swimming"));
        assertTrue(contract.contains("player_in_water"));
        assertTrue(contract.contains("player_climbing"));
        assertTrue(contract.contains("player_fall_flying"));
        assertTrue(contract.contains("player_in_lava"));
        assertTrue(contract.contains("player_wet"));
        assertTrue(contract.contains("fallFlying"));
        assertTrue(contract.contains("inLava"));
        assertTrue(contract.contains("wet"));
        assertTrue(contract.contains("sneaking"));
        assertTrue(contract.contains("swimming"));
        assertTrue(contract.contains("touchingWater"));
        assertTrue(contract.contains("climbing"));
        assertTrue(contract.contains("selectedSlot"));
        assertFalse(contract.contains("selectedHotbarItemCount"));
        assertTrue(contract.contains("raining (boolean)"));
        assertTrue(contract.contains("thundering (boolean)"));
        assertTrue(contract.contains("blockBelowId"));
        assertTrue(contract.contains("blockLight"));
        assertTrue(contract.contains("skyLight"));
        assertTrue(contract.contains("worldTime"));
        assertTrue(contract.contains("notify"));
        assertTrue(contract.contains("chat_send"));
        assertTrue(contract.contains("hud.title"));
        assertTrue(contract.contains("hud.subtitle"));
        assertTrue(contract.contains("hud.sound"));
        assertTrue(contract.contains("inventory.select_hotbar_slot"));
        assertTrue(contract.contains("voice.speak"));
        assertTrue(contract.contains("без текстовой плашки"));
        assertTrue(contract.contains("1..9"));
        assertTrue(contract.contains("success, alert или reminder"));
        assertTrue(contract.contains("hud_sound"));
        assertTrue(contract.contains("player_movement"));
        assertTrue(contract.contains("camera_control"));
        assertTrue(contract.contains("auto_aim"));
        assertTrue(contract.contains("game_exit"));
        assertTrue(contract.contains("nearby_players_read"));
        assertTrue(contract.contains("player_list_read"));
        assertTrue(contract.contains("Имена, список и координаты других игроков недоступны."));
        assertTrue(VectorExtensionSdk.getReadCapabilities().get("world_info_read").contains("тип уже обнаруженной структуры мира"));
        assertTrue(VectorExtensionSdk.getReadCapabilities().get("player_position_read").contains("только собственные целочисленные координаты"));
        assertTrue(VectorExtensionSdk.getReadCapabilities().get("player_position_read").contains("Имена и местоположение других игроков недоступны."));
        assertTrue(VectorExtensionSdk.getReadCapabilities().containsKey("inventory_read"));
        assertTrue(VectorExtensionSdk.getReadCapabilities().containsKey("player_position_read"));
        assertEquals(java.util.Set.of("hud_notify", "voice_speak", "chat_send", "player_status_read",
                        "world_info_read", "inventory_read", "player_position_read", "status_effects_read", "chat_read", "hud_actionbar", "hud_title", "hud_subtitle", "hud_sound", "inventory_hotbar_select", "inventory_consume"),
                VectorExtensionSdk.getPermissionCatalog().keySet());
        assertTrue(contract.contains("world_info_read"));
        assertTrue(contract.contains("inventory_read"));
        assertTrue(contract.contains("inventory_snapshot_subscribe"));
        assertTrue(contract.contains("inventory_snapshot"));
        assertTrue(contract.contains("player_position_read"));
        assertTrue(contract.contains("position_snapshot_subscribe"));
        assertTrue(contract.contains("position_snapshot"));
        assertTrue(contract.contains("world_snapshot_subscribe"));
        assertTrue(contract.contains("30..3600"));
        assertTrue(contract.contains("hud_notify"));
        assertTrue(contract.contains("foodLevel"));
        assertTrue(contract.contains("saturation_below"));
        assertTrue(contract.contains("block_below_is"));
        assertTrue(contract.contains("block_light_below"));
        assertTrue(contract.contains("sky_light_below"));
        assertTrue(contract.contains("blockId=minecraft:stone"));
        assertTrue(contract.contains("selected_hotbar_item_is"));
        assertTrue(contract.contains("foodSaturation"));
        assertTrue(contract.contains("lowestEquippedDurabilityPercent"));
        assertTrue(contract.contains("experienceLevel"));
        assertTrue(contract.contains("Minecraft objects"));
        assertTrue(contract.contains("player_status_read"));
    }
    @Test
    void inventorySnapshotDeliveryRequiresSubscriptionGrantAndIsRateLimited() {
        VectorPermissionStore.initialize(gameDirectory);
        assertTrue(VectorPermissionStore.registerNewExtension("inventory_reader",
                Set.of("inventory_read")));
        assertTrue(VectorPermissionStore.setExtensionEnabled("inventory_reader", true));
        VectorExtensionContext context = new VectorExtensionContext("inventory_reader");
        var snapshot = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:diamond", 2)));

        assertFalse(VectorExtensionManager.canDeliverInventorySnapshot(context, snapshot));
        assertThrows(SecurityException.class, context::subscribeToInventorySnapshots);
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "inventory_reader", "inventory_read", true));
        context.subscribeToInventorySnapshots();
        assertTrue(VectorExtensionManager.canDeliverInventorySnapshot(context, snapshot));

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "inventory_reader", "inventory_read", false));
        assertFalse(VectorExtensionManager.canDeliverInventorySnapshot(context, snapshot));
        context.unsubscribeFromInventorySnapshots();
        assertFalse(VectorExtensionManager.canDeliverInventorySnapshot(context, snapshot));

        assertTrue(VectorExtensionManager.shouldSendInventorySnapshot(5_000_000_000L, Long.MIN_VALUE));
        assertFalse(VectorExtensionManager.shouldSendInventorySnapshot(5_999_999_999L, 5_000_000_000L));
        assertTrue(VectorExtensionManager.shouldSendInventorySnapshot(6_000_000_000L, 5_000_000_000L));
        assertTrue(VectorExtensionManager.shouldSendInventorySnapshot(
                Long.MIN_VALUE + 1_000_000L, Long.MAX_VALUE - 1_000_000L));
    }

    @Test
    void worldSnapshotSubscriptionRequiresGrantAndIsRateLimited() {
        VectorPermissionStore.initialize(gameDirectory);
        assertTrue(VectorPermissionStore.registerNewExtension("world_reader", Set.of("world_info_read")));
        assertTrue(VectorPermissionStore.setExtensionEnabled("world_reader", true));
        VectorExtensionContext context = new VectorExtensionContext("world_reader");
        var snapshot = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false, "minecraft:stone", 4, 12);

        assertFalse(VectorExtensionManager.canDeliverWorldSnapshot(context, snapshot));
        assertThrows(SecurityException.class, context::subscribeToWorldSnapshots);
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "world_reader", "world_info_read", true));
        context.subscribeToWorldSnapshots();
        assertTrue(VectorExtensionManager.canDeliverWorldSnapshot(context, snapshot));

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "world_reader", "world_info_read", false));
        assertFalse(VectorExtensionManager.canDeliverWorldSnapshot(context, snapshot));
        context.unsubscribeFromWorldSnapshots();
        assertFalse(VectorExtensionManager.canDeliverWorldSnapshot(context, snapshot));

        assertTrue(VectorExtensionManager.shouldSendWorldSnapshot(5_000_000_000L, Long.MIN_VALUE));
        assertFalse(VectorExtensionManager.shouldSendWorldSnapshot(5_499_999_999L, 5_000_000_000L));
        assertTrue(VectorExtensionManager.shouldSendWorldSnapshot(5_500_000_000L, 5_000_000_000L));
        assertTrue(VectorExtensionManager.shouldSendWorldSnapshot(
                Long.MIN_VALUE + 1_000_000L, Long.MAX_VALUE - 1_000_000L));
    }

    @Test
    void snapshotSubscriptionRequiresGrantAndCanBeRevoked() {
        VectorPermissionStore.initialize(gameDirectory);
        assertTrue(VectorPermissionStore.registerNewExtension("snapshot_test",
                Set.of("player_status_read", "inventory_read")));
        assertTrue(VectorPermissionStore.setExtensionEnabled("snapshot_test", true));
        VectorExtensionContext context = new VectorExtensionContext("snapshot_test");

        assertThrows(SecurityException.class, context::subscribeToPlayerSnapshots);
        assertFalse(context.isPlayerSnapshotSubscribed());

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_test", "player_status_read", true));
        context.subscribeToPlayerSnapshots();
        assertTrue(context.isPlayerSnapshotSubscribed());

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_test", "player_status_read", false));
        assertFalse(context.hasPermission("player_status_read"));
        context.unsubscribeFromPlayerSnapshots();
        assertFalse(context.isPlayerSnapshotSubscribed());

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_test", "inventory_read", true));
        context.subscribeToInventorySnapshots();
        assertTrue(context.isInventorySnapshotSubscribed());
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_test", "inventory_read", false));
        assertThrows(SecurityException.class, context::subscribeToInventorySnapshots);
        context.clearSubscriptions();
        assertFalse(context.isInventorySnapshotSubscribed());
    }
}
