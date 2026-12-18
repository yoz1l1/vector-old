package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VectorAutomationModuleStoreTest {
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
    void approvingFoodAutomationGrantsOnlyTheTwoRequiredPermissions() throws Exception {
        String proposal = """
                {
                  "displayName": "Hunger helper",
                  "cooldownSeconds": 30,
                  "triggers": [
                    {"type": "hunger_below", "threshold": 6}
                  ],
                  "operations": [
                    {"id": "player.eat_food", "arguments": {"message": "until_full"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_consume"));

        assertTrue(VectorExtensionStore.approveExtensionWithConsent(id));
        assertTrue(VectorPermissionStore.isExtensionEnabled(id));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_consume"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
    }

    @Test
    void mixedAnyTriggerDoesNotReceiveAutomaticFoodPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Mixed condition food action",
                  "cooldownSeconds": 30,
                  "matchMode": "any",
                  "triggers": [
                    {"type": "hunger_below", "threshold": 6},
                    {"type": "health_below", "threshold": 10}
                  ],
                  "operations": [
                    {"id": "player.eat_food", "arguments": {"message": "until_full"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertTrue(VectorExtensionStore.approveExtension(id));
        assertTrue(VectorPermissionStore.isExtensionEnabled(id));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_consume"));
    }

    @Test
    void chatMonitorModuleMatchesLiteralPhrasesLocallyAndGetsNarrowApprovalGrants() throws Exception {
        String proposal = """
                {
                  "displayName": "Recruitment monitor",
                  "cooldownSeconds": 60,
                  "matchMode": "any",
                  "triggers": [
                    {"type": "chat_message_contains", "threshold": 1, "phrase": "набор в полицию"},
                    {"type": "chat_message_contains", "threshold": 1, "phrase": "требуются сотрудники"}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Обнаружено объявление о наборе. Проверь игровой чат."}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        var declared = VectorPermissionStore.getExtensionPermissions(id);
        assertEquals(java.util.Set.of("chat_read", "hud_notify"), declared.keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "chat_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        var rule = VectorAutomationModuleStore.loadRule(id);
        assertTrue(rule.isChatOnly());
        assertTrue(rule.matchesChatMessage("ВНИМАНИЕ! НАБОР В ПОЛИЦИЮ открыт."));
        assertTrue(rule.matchesChatMessage("[Работа] Требуются, сотрудники!"));
        assertFalse(rule.matchesChatMessage("Объявлен наборчик в полицию."));
        assertFalse(rule.matchesChatMessage("Ищем друзей для выживания."));
        assertFalse(rule.matchesChatMessage(""));

        assertTrue(VectorExtensionStore.approveExtensionWithConsent(id));
        assertTrue(VectorPermissionStore.isExtensionEnabled(id));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled(id, "chat_read"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "chat_send"));
    }

    @Test
    void chatWatchCannotBeMixedWithPlayerTriggersOrOnEnterMode() throws Exception {
        String mixed = """
                {
                  "displayName": "Mixed chat and hunger",
                  "cooldownSeconds": 60,
                  "matchMode": "any",
                  "triggers": [
                    {"type": "chat_message_contains", "threshold": 1, "phrase": "набор"},
                    {"type": "hunger_below", "threshold": 6}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Matched"}}
                  ]
                }
                """;
        String onEnter = """
                {
                  "displayName": "Chat on enter",
                  "cooldownSeconds": 60,
                  "fireMode": "on_enter",
                  "triggers": [
                    {"type": "chat_message_contains", "threshold": 1, "phrase": "набор"}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Matched"}}
                  ]
                }
                """;
        String invalidPhrase = """
                {
                  "displayName": "Invalid chat phrase",
                  "cooldownSeconds": 60,
                  "triggers": [
                    {"type": "chat_message_contains", "threshold": 1, "phrase": "!!!"}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Matched"}}
                  ]
                }
                """;

        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(mixed));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(onEnter));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(invalidPhrase));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void naturalLanguagePersistentMonitoringRequestsAreRoutedToModuleCreation() {
        assertTrue(VectorModuleRequestService.isModuleIntent(
                "Вектор, следи за моим голодом и сообщай, когда он ниже шести."));
        assertTrue(VectorModuleRequestService.isModuleIntent(
                "Найди мне в чате объявления о наборе в полицию."));
        assertTrue(VectorModuleRequestService.isModuleIntent(
                "Создай модуль, который отслеживает приглашения на работу."));
        assertFalse(VectorModuleRequestService.isModuleIntent(
                "Расскажи, как работает шкала голода в Minecraft."));
        assertFalse(VectorModuleRequestService.isModuleIntent(
                "Сколько еды восстанавливает хлеб?"));
    }

    @Test
    void moduleGenerationContractIsCompactAndDescribesExactV3Schema() {
        String contract = VectorExtensionSdk.getModuleGenerationContract();
        assertTrue(contract.length() < 8000, "Generation contract must fit comfortably inside provider prompt limits");
        assertTrue(contract.contains("triggers (array 1..8)"));
        assertTrue(contract.contains("operations (array 1..8)"));
        assertTrue(contract.contains("health_below"));
        assertTrue(contract.contains("hud.notify"));
        assertTrue(contract.contains("hud.notify_voice"));
        assertTrue(contract.contains("voice.speak"));
        assertTrue(contract.contains("visible private toast"));
        assertTrue(contract.contains("For text only, use hud.notify"));
        assertTrue(contract.contains("«ниже 4 HP»"));
        assertTrue(contract.contains("«ниже 4 сердец»"));
        assertTrue(contract.contains("Do not output permissions"));
        assertTrue(contract.contains("health_below is strict (<)"));
        assertTrue(contract.contains("health_at_most"));
        assertTrue(contract.contains("player.eat_food"));
        assertTrue(contract.contains("chat_message_contains"));
        assertTrue(contract.contains("Requires chat_read"));
        assertTrue(VectorExtensionSdk.getPermissionCatalog().containsKey("inventory_consume"));
        assertTrue(contract.contains("2 HP = 1 full heart"));
        assertTrue(contract.contains("4 или меньше иконок еды"));
        assertTrue(contract.contains("durability_below threshold 20"));
        assertTrue(contract.contains("matchMode all"));
        assertTrue(contract.contains("здоровье падает ниже"));
        assertTrue(contract.contains("fireMode on_enter"));
        assertTrue(contract.contains("strict comparison"));
        assertTrue(contract.contains("inventory_item_count_below"));
        assertTrue(contract.contains("inventory_item_count_at_least"));
        assertTrue(contract.contains("selected_hotbar_item_is"));
        assertTrue(contract.contains("saturation_below"));
        assertTrue(contract.contains("itemId=minecraft:diamond"));
        assertTrue(contract.contains("block_below_is"));
        assertTrue(contract.contains("block_light_below"));
        assertTrue(contract.contains("sky_light_below"));
        assertTrue(contract.contains("offhand_item_is"));
        assertTrue(contract.contains("armor_item_equipped"));
        assertTrue(contract.contains("status_effect_active"));
        assertTrue(contract.contains("status_effect_absent"));
        assertTrue(contract.contains("statusEffectId"));
        assertTrue(contract.contains("blockId=minecraft:stone"));
        assertTrue(contract.contains("Supported triggers and allowed threshold ranges:\n- "));
        assertFalse(contract.contains("nearby_players_read"));
    }

    @Test
    void createsHealthFourHpVoiceAlertWithRequiredDefaultOffPermissions() throws Exception {
        String proposal = """
                {
                  "displayName": "Low health voice alert",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 4}],
                  "operations": [{"id": "hud.notify_voice", "arguments": {
                    "message": "Господин, будьте осторожны, у вас мало здоровья."
                  }}]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("hud.notify_voice", rule.operations.get(0).id());
        assertEquals(4, rule.triggers.get(0).threshold());
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 3.5f, -1)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 4.0f, -1)));
    }

    @Test
    void acceptsValidModuleJsonInsideMarkdownFenceAndPreamble() throws Exception {
        String response = """
                Вот готовый модуль:
                ```json
                {
                  "displayName": "Health warning",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Health is low: } \\"check\\""}}]
                }
                ```
                """;

        String id = VectorAutomationModuleStore.createPendingModule(response);
        assertTrue(VectorExtensionStore.isRegistered(id));
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 9.0f, -1, 0,
                300, 6000, false, false, 4)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 10.0f, -1, 0,
                300, 6000, false, false, 4)));
    }

    @Test
    void createsModuleWithHotbarSelectionAndDerivesItsOwnPermission() throws Exception {
        String response = """
                {
                  "displayName": "Select hotbar slot",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "player_on_ground", "threshold": 1}],
                  "operations": [{"id": "inventory.select_hotbar_slot", "arguments": {"message": "2"}}]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(response);

        assertTrue(VectorExtensionStore.isRegistered(id));
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
        assertTrue(VectorPermissionStore.getExtensionPermissions(id).containsKey("inventory_hotbar_select"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_hotbar_select"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("inventory.select_hotbar_slot", rule.operations.get(0).id());
        assertEquals("2", rule.operations.get(0).message());
    }

    @Test
    void extractsOnlyFirstJsonObjectAndStillRejectsUnknownRootFields() {
        String response = """
                Result:
                ```json
                {
                  "displayName": "Invalid module",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Hello"}}],
                  "executableCode": "System.exit(0)"
                }
                ```
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(response));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void unsupportedModelResponseIsReportedWithoutCreatingAnExtension() {
        String response = """
                ```json
                {"error":"unsupported","reason":"Нельзя выполнить произвольную команду."}
                ```
                """;
        IOException error = assertThrows(IOException.class,
                () -> VectorAutomationModuleStore.createPendingModule(response));
        assertTrue(error.getMessage().contains("Запрос не поддерживается"));
        assertTrue(error.getMessage().contains("произвольную команду"));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void rejectsUtf8JsonThatWouldExceedStoredFileByteLimit() {
        String response = """
                {"displayName":"ЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯЯ","cooldownSeconds":30,
                 "triggers":[{"type":"health_below","threshold":10}],
                 "operations":[{"id":"hud.notify","arguments":{"message":"%s"}}]}
                """.formatted("Я".repeat(5000));
        IOException error = assertThrows(IOException.class,
                () -> VectorAutomationModuleStore.createPendingModule(response));
        assertTrue(error.getMessage().contains("байт в UTF-8"));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void inclusiveHealthTriggerInfersPlayerStatusPermissionAndHonorsBoundary() throws Exception {
        String proposal = """
                {
                  "displayName": "Three hearts or less",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_at_most", "threshold": 6}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Health is critical"}}]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 6.0f, -1)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 6.5f, -1)));
    }

    @Test
    void rejectsNonArrayOperationsWithoutLeakingRuntimeParsingErrors() {
        String proposal = """
                {
                  "displayName": "Malformed operations",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10}],
                  "operations": {"id": "hud.notify", "arguments": {"message": "Hello"}}
                }
                """;

        IOException error = assertThrows(IOException.class,
                () -> VectorAutomationModuleStore.createPendingModule(proposal));
        assertTrue(error.getMessage().contains("operations"));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void ignoresModelPermissionAndMetadataFieldsButInfersOnlyRequiredDefaultOffGrants() throws Exception {
        String proposal = """
                {
                  "displayName": "Health alert",
                  "id": "model-invented-id",
                  "schemaVersion": 3,
                  "description": "Metadata that the host does not execute",
                  "permissions": ["nearby_players_read", "game_exit", "hud_notify"],
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Health is low"}}]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertNotEquals("model-invented-id", id);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
    }

    @Test
    void inventoryItemCountBelowUsesExactRegistryIdAndRequiresDefaultOffInventoryGrant() throws Exception {
        String proposal = """
                {
                  "displayName": "Low diamond supply",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "inventory_item_count_below",
                    "threshold": 5,
                    "itemId": "minecraft:diamond"
                  }],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "Less than five diamonds remain"}
                  }]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("inventory_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("minecraft:diamond", rule.triggers.get(0).itemId());
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);
        var fourDiamonds = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:diamond", 3),
                new VectorInventorySnapshot.Slot(9, "minecraft:diamond", 1),
                new VectorInventorySnapshot.Slot(10, "example:diamond", 20)));
        var fiveDiamonds = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:diamond", 5)));
        assertTrue(rule.matches(player, fourDiamonds));
        assertFalse(rule.matches(player, fiveDiamonds));
        assertFalse(rule.matches(player, null));
    }

    @Test
    void inventoryItemCountAtLeastMatchesAcrossAllOccupiedSlots() throws Exception {
        String proposal = """
                {
                  "displayName": "Iron ingot reserve",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "inventory_item_count_at_least",
                    "threshold": 3,
                    "itemId": "minecraft:iron_ingot"
                  }],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "Iron reserve ready"}
                  }]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        var rule = VectorAutomationModuleStore.loadRule(id);
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);
        var twoIngots = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:iron_ingot", 1),
                new VectorInventorySnapshot.Slot(1, "minecraft:gold_ingot", 64),
                new VectorInventorySnapshot.Slot(2, "minecraft:iron_ingot", 1)));
        var threeIngots = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:iron_ingot", 1),
                new VectorInventorySnapshot.Slot(2, "minecraft:iron_ingot", 2)));
        assertFalse(rule.matches(player, twoIngots));
        assertTrue(rule.matches(player, threeIngots));
        assertEquals(java.util.Set.of("inventory_read"), rule.requiredReadPermissions);
    }

    @Test
    void equipmentTriggersMatchOnlyOffhandAndArmorSlots() throws Exception {
        String offhandProposal = """
                {
                  "displayName": "Offhand torch reminder",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "offhand_item_is", "threshold": 1, "itemId": "minecraft:torch"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Torch in offhand"}}]
                }
                """;
        String armorProposal = """
                {
                  "displayName": "Elytra equipped reminder",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "armor_item_equipped", "threshold": 1, "itemId": "minecraft:elytra"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Elytra equipped"}}]
                }
                """;
        String offhandId = VectorAutomationModuleStore.createPendingModule(offhandProposal);
        String armorId = VectorAutomationModuleStore.createPendingModule(armorProposal);
        var offhandRule = VectorAutomationModuleStore.loadRule(offhandId);
        var armorRule = VectorAutomationModuleStore.loadRule(armorId);
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);

        var torchInOffhand = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(40, "minecraft:torch", 1)));
        var torchInBackpack = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(12, "minecraft:torch", 1)));
        var elytraWorn = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(37, "minecraft:elytra", 1)));
        var elytraInBackpack = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(12, "minecraft:elytra", 1)));

        assertTrue(offhandRule.matches(player, torchInOffhand));
        assertFalse(offhandRule.matches(player, torchInBackpack));
        assertTrue(armorRule.matches(player, elytraWorn));
        assertFalse(armorRule.matches(player, elytraInBackpack));
        assertEquals(java.util.Set.of("inventory_read"), offhandRule.requiredReadPermissions);
        assertEquals(java.util.Set.of("inventory_read"), armorRule.requiredReadPermissions);
    }

    @Test
    void inventoryItemTriggerRequiresValidItemIdAndRejectsItemIdOnOtherTriggers() {
        String missingItemId = """
                {
                  "displayName": "Missing item id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "inventory_item_count_below", "threshold": 5}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        String invalidItemId = """
                {
                  "displayName": "Invalid item id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "inventory_item_count_below", "threshold": 5, "itemId": "../diamond"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        String unexpectedItemId = """
                {
                  "displayName": "Unexpected item id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10, "itemId": "minecraft:diamond"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(missingItemId));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(invalidItemId));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(unexpectedItemId));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void statusEffectTriggersUseExactCurrentPlayerEffectIdsAndDedicatedDefaultOffPermission() throws Exception {
        String activeProposal = """
                {
                  "displayName": "Speed effect reminder",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "status_effect_active",
                    "threshold": 1,
                    "statusEffectId": "minecraft:speed"
                  }],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "Speed is active"}
                  }]
                }
                """;

        String activeId = VectorAutomationModuleStore.createPendingModule(activeProposal);
        assertEquals(java.util.Set.of("status_effects_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(activeId).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(activeId, "status_effects_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(activeId, "hud_notify"));

        var activeRule = VectorAutomationModuleStore.loadRule(activeId);
        assertEquals("minecraft:speed", activeRule.triggers.get(0).statusEffectId());
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);
        assertTrue(activeRule.matches(player, null, null,
                new VectorStatusEffectSnapshot(java.util.Set.of("minecraft:speed"))));
        assertFalse(activeRule.matches(player, null, null,
                new VectorStatusEffectSnapshot(java.util.Set.of("minecraft:strength"))));
        assertFalse(activeRule.matches(player, null, null, null));

        String absentProposal = """
                {
                  "displayName": "No poison reminder",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "status_effect_absent",
                    "threshold": 1,
                    "statusEffectId": "minecraft:poison"
                  }],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "Poison is not active"}
                  }]
                }
                """;
        String absentId = VectorAutomationModuleStore.createPendingModule(absentProposal);
        var absentRule = VectorAutomationModuleStore.loadRule(absentId);
        assertTrue(absentRule.matches(player, null, null,
                new VectorStatusEffectSnapshot(java.util.Set.of("minecraft:speed"))));
        assertFalse(absentRule.matches(player, null, null,
                new VectorStatusEffectSnapshot(java.util.Set.of("minecraft:poison"))));
        assertEquals(java.util.Set.of("status_effects_read"), absentRule.requiredReadPermissions);

        String durationProposal = """
                {
                  "displayName": "Speed almost expired",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "status_effect_duration_below",
                    "threshold": 100,
                    "statusEffectId": "minecraft:speed"
                  }],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Speed is about to expire"}}]
                }
                """;
        String durationId = VectorAutomationModuleStore.createPendingModule(durationProposal);
        var durationRule = VectorAutomationModuleStore.loadRule(durationId);
        var shortEffect = new VectorStatusEffectSnapshot(java.util.Map.of(
                "minecraft:speed", new VectorStatusEffectSnapshot.EffectData(80, 0)));
        var exactBoundary = new VectorStatusEffectSnapshot(java.util.Map.of(
                "minecraft:speed", new VectorStatusEffectSnapshot.EffectData(100, 0)));
        var infiniteEffect = new VectorStatusEffectSnapshot(java.util.Map.of(
                "minecraft:speed", new VectorStatusEffectSnapshot.EffectData(
                        VectorStatusEffectSnapshot.INFINITE_DURATION, 0)));
        assertTrue(durationRule.matches(player, null, null, shortEffect));
        assertFalse(durationRule.matches(player, null, null, exactBoundary));
        assertFalse(durationRule.matches(player, null, null, infiniteEffect));

        String levelProposal = """
                {
                  "displayName": "Strength level two",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "status_effect_level_at_least",
                    "threshold": 2,
                    "statusEffectId": "minecraft:strength"
                  }],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Strength II or higher"}}]
                }
                """;
        String levelId = VectorAutomationModuleStore.createPendingModule(levelProposal);
        var levelRule = VectorAutomationModuleStore.loadRule(levelId);
        var levelTwo = new VectorStatusEffectSnapshot(java.util.Map.of(
                "minecraft:strength", new VectorStatusEffectSnapshot.EffectData(200, 1)));
        var levelOne = new VectorStatusEffectSnapshot(java.util.Map.of(
                "minecraft:strength", new VectorStatusEffectSnapshot.EffectData(200, 0)));
        assertTrue(levelRule.matches(player, null, null, levelTwo));
        assertFalse(levelRule.matches(player, null, null, levelOne));
    }

    @Test
    void statusEffectTriggerRequiresValidStatusEffectIdAndRejectsUnexpectedIds() {
        String missingId = """
                {
                  "displayName": "Missing effect id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "status_effect_active", "threshold": 1}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        String invalidId = """
                {
                  "displayName": "Invalid effect id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "status_effect_active", "threshold": 1, "statusEffectId": "../../speed"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        String unexpectedId = """
                {
                  "displayName": "Unexpected effect id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10, "statusEffectId": "minecraft:speed"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(missingId));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(invalidId));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(unexpectedId));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void saturationAutomationInfersDefaultOffPlayerStatusPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Low saturation reminder",
                  "cooldownSeconds": 60,
                  "triggers": [{"type": "saturation_below", "threshold": 3}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Food saturation is low"}}]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        var lowSaturation = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 0,
                true, false, false, false, false, false, false, false, false,
                0, 0, 0, 0, 64, 0, 0, 2.5f);
        var healthySaturation = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 0,
                true, false, false, false, false, false, false, false, false,
                0, 0, 0, 0, 64, 0, 0, 3.0f);
        assertTrue(rule.matches(lowSaturation));
        assertFalse(rule.matches(healthySaturation));
    }

    @Test
    void selectedHotbarItemModuleMatchesOnlyTheActiveSlotAndRequiresInventoryGrant() throws Exception {
        String proposal = """
                {
                  "displayName": "Diamond sword equipped",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "selected_hotbar_item_is",
                    "threshold": 1,
                    "itemId": "minecraft:diamond_sword"
                  }],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "Diamond sword selected"}
                  }]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("inventory_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        var rule = VectorAutomationModuleStore.loadRule(id);
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);
        var activeSword = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(4, "minecraft:diamond_sword", 1),
                new VectorInventorySnapshot.Slot(5, "minecraft:bow", 1)), 4);
        var swordInDifferentSlot = new VectorInventorySnapshot(java.util.List.of(
                new VectorInventorySnapshot.Slot(4, "minecraft:bow", 1),
                new VectorInventorySnapshot.Slot(5, "minecraft:diamond_sword", 1)), 4);

        assertTrue(rule.matches(player, activeSword));
        assertFalse(rule.matches(player, swordInDifferentSlot));
        assertFalse(rule.matches(player, null));
        assertEquals(java.util.Set.of("inventory_read"), rule.requiredReadPermissions);
    }

    @Test
    void blockBelowAutomationMatchesOnlyTheExactBlockUnderPlayer() throws Exception {
        String proposal = """
                {
                  "displayName": "Stone floor reminder",
                  "cooldownSeconds": 30,
                  "triggers": [{
                    "type": "block_below_is",
                    "threshold": 1,
                    "blockId": "minecraft:stone"
                  }],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "Standing above stone"}
                  }]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "world_info_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("minecraft:stone", rule.triggers.get(0).blockId());
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);
        var stoneBelow = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false, "minecraft:stone", 4, 12);
        var dirtBelow = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false, "minecraft:dirt", 4, 12);
        assertTrue(rule.matches(player, null, stoneBelow));
        assertFalse(rule.matches(player, null, dirtBelow));
        assertFalse(rule.matches(player, null, null));
    }

    @Test
    void blockAndSkyLightTriggersUseStrictThresholdsFromTheLocalWorldSnapshot() throws Exception {
        String proposal = """
                {
                  "displayName": "Low local light",
                  "cooldownSeconds": 30,
                  "matchMode": "all",
                  "triggers": [
                    {"type": "block_light_below", "threshold": 5},
                    {"type": "sky_light_below", "threshold": 8}
                  ],
                  "operations": [{
                    "id": "hud.notify",
                    "arguments": {"message": "It is dark here"}
                  }]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "world_info_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        var player = new VectorExtensionSnapshot(20, 20.0f, -1);
        var dark = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false, "minecraft:stone", 4, 7);
        var blockLightBoundary = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false, "minecraft:stone", 5, 7);
        var skyLightBoundary = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false, "minecraft:stone", 4, 8);
        var unavailable = new VectorWorldSnapshot(6_000, "minecraft:overworld",
                false, false);

        assertTrue(rule.matches(player, null, dark));
        assertFalse(rule.matches(player, null, blockLightBoundary));
        assertFalse(rule.matches(player, null, skyLightBoundary));
        assertFalse(rule.matches(player, null, unavailable));
    }

    @Test
    void blockBelowTriggerRequiresValidBlockIdAndRejectsBlockIdOnOtherTriggers() {
        String missingBlockId = """
                {
                  "displayName": "Missing block id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "block_below_is", "threshold": 1}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        String invalidBlockId = """
                {
                  "displayName": "Invalid block id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "block_below_is", "threshold": 1, "blockId": "../../outside"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        String unexpectedBlockId = """
                {
                  "displayName": "Unexpected block id",
                  "cooldownSeconds": 30,
                  "triggers": [{"type": "health_below", "threshold": 10, "blockId": "minecraft:stone"}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Test"}}]
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(missingBlockId));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(invalidBlockId));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(unexpectedBlockId));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void validDurabilityAutomationIsStoredAsPendingAndLoadsValidatedRule() throws Exception {
        String proposal = """
                {
                  "displayName": "Durability warning",
                  "trigger": {
                    "type": "durability_below",
                    "threshold": 20,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Equipment durability is low"
                  }
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);

        assertTrue(VectorExtensionStore.isRegistered(id));
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
        assertFalse(VectorPermissionStore.isExtensionEnabled(id));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));
        assertEquals(java.util.Set.of("hud_notify", "player_status_read"), VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "world_info_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_position_read"));

        VectorAutomationModuleStore.Rule rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("durability_below", rule.trigger);
        assertTrue(rule.requiresPlayerStatusPermission);
        assertEquals("notify", rule.action);
        assertEquals(20, rule.threshold);
        assertEquals(60, rule.cooldownSeconds);
        assertEquals("Equipment durability is low", rule.message);
    }

    @Test
    void modelCanDeclareOnlyCatalogPermissionsAndTheyAppearAsSeparateToggles() throws Exception {
        String proposal = """
                {
                  "displayName": "Player and world reader",
                  "permissions": ["hud_notify", "player_status_read", "world_info_read", "inventory_read"],
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Status changed"
                  }
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("hud_notify", "player_status_read", "world_info_read", "inventory_read"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertTrue(VectorPermissionStore.getExtensionPermissions(id).values().stream().noneMatch(Boolean::booleanValue));
    }

    @Test
    void modelCannotInventPermissionIdsOrOmitActionPermission() {
        String unknown = """
                {
                  "displayName": "Unknown permission",
                  "permissions": ["hud_notify", "execute_arbitrary_java"],
                  "trigger": {"type":"hunger_below","threshold":10,"cooldownSeconds":60},
                  "action": {"type":"notify","message":"Hello"}
                }
                """;
        String missingRequired = """
                {
                  "displayName": "Missing action permission",
                  "permissions": ["player_status_read"],
                  "trigger": {"type":"hunger_below","threshold":10,"cooldownSeconds":60},
                  "action": {"type":"notify","message":"Hello"}
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(unknown));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(missingRequired));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void chatSendActionDeclaresItsOwnPermissionAndRejectsSlashCommands() throws Exception {
        String proposal = """
                {
                  "displayName": "Chat announcement",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "chat_send",
                    "message": "I need food"
                  }
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertTrue(VectorPermissionStore.getExtensionPermissions(id).containsKey("chat_send"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "chat_send"));
        assertFalse(VectorPermissionStore.getExtensionPermissions(id).containsKey("hud_notify"));
        assertEquals("chat_send", VectorAutomationModuleStore.loadRule(id).action);

        String slashCommand = """
                {
                  "displayName": "Slash command",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "chat_send",
                    "message": "/say hello"
                  }
                }
                """;
        assertThrows(IOException.class,
                () -> VectorAutomationModuleStore.createPendingModule(slashCommand));
        assertEquals(1, VectorPermissionStore.getExtensionIds().size());
    }

    @Test
    void unsupportedActionIsRejectedWithoutRegisteringAnExtension() {
        String proposal = """
                {
                  "displayName": "Unsupported action",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "run_command",
                    "message": "not allowed"
                  }
                }
                """;

        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(proposal));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void outOfRangeThresholdAndExtraFieldsAreRejected() {
        String invalidThreshold = """
                {
                  "displayName": "Invalid threshold",
                  "trigger": {
                    "type": "durability_below",
                    "threshold": 100,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Warning"
                  }
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(invalidThreshold));

        String extraField = """
                {
                  "displayName": "Extra field",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60,
                    "command": "/op"
                  },
                  "action": {
                    "type": "notify",
                    "message": "Warning"
                  }
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(extraField));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void markdownWrappedOrOversizedResponsesAreRejected() {
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(
                "```json\n{}\n```"
        ));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule("{" + " ".repeat(8192) + "}"));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void generatedAutomationPackageStoresDigestAndRejectsTampering() throws Exception {
        String proposal = """
                {
                  "displayName": "Integrity check",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Original message"
                  }
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        Path directory = VectorExtensionStore.getExtensionDirectory(id);
        Path manifest = directory.resolve("manifest.json");
        var parsed = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(manifest)).getAsJsonObject();
        assertTrue(parsed.has("apiVersion"));
        assertEquals(1, parsed.get("apiVersion").getAsInt());
        assertTrue(parsed.has("files"));
        assertTrue(parsed.getAsJsonObject("files").has("automation.json"));

        Path automation = directory.resolve("automation.json");
        String content = java.nio.file.Files.readString(automation);
        java.nio.file.Files.writeString(automation, content.replace("Original message", "Tampered message"));

        assertFalse(VectorExtensionStore.approveExtension(id));
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
        assertFalse(VectorPermissionStore.isExtensionEnabled(id));
    }


    @Test
    void runtimeRejectsAutomationFileChangedAfterApproval() throws Exception {
        String proposal = """
                {
                  "displayName": "Runtime integrity",
                  "trigger": {
                    "type": "health_below",
                    "threshold": 8,
                    "cooldownSeconds": 90
                  },
                  "action": {
                    "type": "notify",
                    "message": "Health warning"
                  }
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertTrue(VectorExtensionStore.approveExtension(id));
        Path automation = VectorExtensionStore.getExtensionDirectory(id).resolve("automation.json");
        String content = java.nio.file.Files.readString(automation);
        java.nio.file.Files.writeString(automation, content.replace("Health warning", "Changed later"));

        assertThrows(IOException.class, () -> VectorAutomationModuleStore.loadRule(id));
    }

    @Test
    void runtimeDetectsPackageTamperingAfterRuleWasLoadedAndDisablesOnlyThatExtension() throws Exception {
        String proposal = """
                {
                  "displayName": "Loaded integrity check",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Original message"
                  }
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertTrue(VectorExtensionStore.approveExtension(id));
        assertTrue(VectorPermissionStore.setExtensionEnabled(id, true));

        // Simulate a rule already parsed and held in the runtime cache.
        VectorAutomationModuleStore.Rule loaded = VectorAutomationModuleStore.loadRule(id);
        assertEquals("hunger_below", loaded.trigger);

        Path automation = VectorExtensionStore.getExtensionDirectory(id).resolve("automation.json");
        String content = java.nio.file.Files.readString(automation);
        java.nio.file.Files.writeString(automation, content.replace("Original message", "Tampered message"));

        assertFalse(VectorAutomationRuntime.verifyPackageBeforeExecution(id, null));
        assertFalse(VectorAutomationRuntime.verifyPackageBeforeExecution(id, null));
        assertEquals("failed", VectorExtensionStore.getStatus(id));
        assertFalse(VectorPermissionStore.isExtensionEnabled(id));
        assertEquals(1, java.nio.file.Files.readString(VectorExtensionManager.getLogFile())
                .split("проверки целостности во время выполнения", -1).length - 1);
    }


    @Test
    void createsAndLoadsVersionTwoModuleWithComposableOperations() throws Exception {
        String proposal = """
                {
                  "displayName": "Combined HUD helper",
                  "permissions": ["hud_notify", "hud_actionbar"],
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Food is low"}},
                    {"id": "hud.actionbar", "arguments": {"message": "Find food"}}
                  ]
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("hud_notify", "hud_actionbar", "player_status_read"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(2, rule.operations.size());
        assertEquals("hud.notify", rule.operations.get(0).id());
        assertEquals("hud.actionbar", rule.operations.get(1).id());
        assertNull(rule.action);
    }

    @Test
    void soundOperationAutomaticallyRequestsItsOwnDefaultOffPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Sound reminder",
                  "permissions": ["hud_sound"],
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "operations": [
                    {"id": "hud.sound", "arguments": {"message": "reminder"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_sound"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_sound"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("hud.sound", rule.operations.get(0).id());
        assertEquals("reminder", rule.operations.get(0).message());
    }

    @Test
    void rejectsVersionTwoModuleWhenItOmitsAnOperationPermission() {
        String proposal = """
                {
                  "displayName": "Missing operation grant",
                  "permissions": ["hud_notify"],
                  "trigger": {"type":"hunger_below","threshold":10,"cooldownSeconds":60},
                  "operations": [
                    {"id":"hud.notify","arguments":{"message":"Hello"}},
                    {"id":"hud.actionbar","arguments":{"message":"Status"}}
                  ]
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(proposal));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }


    @Test
    void createsMultiTriggerModuleAndInfersDefaultOffReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Critical player status",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "hunger_below", "threshold": 9},
                    {"type": "health_below", "threshold": 7}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Health or hunger is critical"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(2, rule.triggers.size());
        assertTrue(rule.requiresPlayerStatusPermission);
        assertTrue(rule.matches(new VectorExtensionSnapshot(8, 20.0f, -1)));
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 6.0f, -1)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(9, 7.0f, -1)));
    }

    @Test
    void createsExperienceLevelTriggerAndEvaluatesItFromSnapshot() throws Exception {
        String proposal = """
                {
                  "displayName": "Experience reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "experience_level_below", "threshold": 5}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Experience is low"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertTrue(rule.requiresPlayerStatusPermission);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 4)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 5)));
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
    }

    @Test
    void worldTimeTriggerAutomaticallyRequestsSeparateWorldReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Sunset reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "world_time_below", "threshold": 13000}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Time is getting late"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "world_info_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("world_info_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 12000)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 13000)));
    }

    @Test
    void biomeCategoryTriggerAutomaticallyRequestsWorldReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Desert reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "biome_category", "threshold": 0}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Desert biome"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("world_info_read"), rule.requiredReadPermissions);
    }


    @Test
    void structureCategoryTriggerAutomaticallyRequestsWorldReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Village reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "structure_category", "threshold": 0}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Village discovered"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("world_info_read"), rule.requiredReadPermissions);
    }

    @Test
    void playerAltitudeTriggerAutomaticallyRequestsPositionReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Altitude reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "player_y_below", "threshold": 64}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Below Y 64"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_position_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("player_position_read"), rule.requiredReadPermissions);
    }

    @Test
    void horizontalCoordinateTriggerAutomaticallyRequestsPositionReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Coordinate reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "player_x_above", "threshold": 1200},
                    {"type": "player_z_below", "threshold": -800}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Entered coordinate region"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_position_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("player_position_read"), rule.requiredReadPermissions);
        assertFalse(rule.matchAllTriggers);
    }

    @Test
    void rectangleZoneRequiresAllFourInclusiveCoordinateBounds() throws Exception {
        String proposal = """
                {
                  "displayName": "Base perimeter",
                  "cooldownSeconds": 120,
                  "matchMode": "all",
                  "triggers": [
                    {"type": "player_x_above", "threshold": -101},
                    {"type": "player_x_below", "threshold": 201},
                    {"type": "player_z_above", "threshold": 49},
                    {"type": "player_z_below", "threshold": 151}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Inside the area"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertTrue(rule.matchAllTriggers);
        assertEquals(java.util.Set.of("player_position_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());

        var inside = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, -100, 50);
        var outsideX = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, 201, 50);
        var outsideZ = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, 100, 151);
        assertTrue(rule.matches(inside));
        assertFalse(rule.matches(outsideX));
        assertFalse(rule.matches(outsideZ));

        var oppositeCorner = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, 200, 150);
        var belowMinimumX = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, -101, 50);
        var belowMinimumZ = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, 100, 49);
        assertTrue(rule.matches(oppositeCorner));
        assertFalse(rule.matches(belowMinimumX));
        assertFalse(rule.matches(belowMinimumZ));
    }

    @Test
    void rejectsUnknownMultiTriggerMatchMode() {
        String proposal = """
                {
                  "displayName": "Invalid match mode",
                  "cooldownSeconds": 120,
                  "matchMode": "sometimes",
                  "triggers": [{"type": "player_x_above", "threshold": 0}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "No"} }]
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(proposal));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void onEnterFiresOnlyOnFalseToTrueTransitionsAndResetsAfterLeaving() {
        java.util.Map<String, Boolean> previous = new java.util.HashMap<>();
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", false));
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", false));
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone", true));
    }

    @Test
    void onEnterFireModeIsExplicitAndDefaultsToRepeat() throws Exception {
        String proposal = """
                {
                  "displayName": "Zone entry reminder",
                  "cooldownSeconds": 90,
                  "matchMode": "all",
                  "fireMode": "on_enter",
                  "triggers": [
                    {"type": "player_x_above", "threshold": -101},
                    {"type": "player_x_below", "threshold": 201}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Entered zone"}}
                  ]
                }
                """;
        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertTrue(rule.matchAllTriggers);
        assertTrue(rule.fireOnEnter);

        String legacyProposal = """
                {
                  "displayName": "Repeat reminder",
                  "cooldownSeconds": 90,
                  "triggers": [{"type": "player_x_above", "threshold": 0}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "Inside"}}]
                }
                """;
        String legacyId = VectorAutomationModuleStore.createPendingModule(legacyProposal);
        assertFalse(VectorAutomationModuleStore.loadRule(legacyId).fireOnEnter);
    }

    @Test
    void worldDimensionTriggerAutomaticallyRequestsWorldReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Nether reminder",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "world_dimension", "threshold": 1}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "In the Nether"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("world_info_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 1)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1)));
    }

    @Test
    void selectedHotbarTriggerAutomaticallyRequestsInventoryReadPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Hotbar slot reminder",
                  "cooldownSeconds": 90,
                  "triggers": [
                    {"type": "selected_hotbar_slot", "threshold": 4}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Slot four selected"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("inventory_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("inventory_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 3)));
    }

    @Test
    void sprintingPlayerTriggerInfersPlayerStatusPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Sprint reminder",
                  "cooldownSeconds": 90,
                  "triggers": [
                    {"type": "player_sprinting", "threshold": 1}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Sprinting"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("player_status_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, true)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false)));
    }

    @Test
    void groundedPlayerTriggerInfersPlayerStatusPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Grounded reminder",
                  "cooldownSeconds": 90,
                  "triggers": [
                    {"type": "player_on_ground", "threshold": 1}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "You are on the ground"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("player_status_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, false)));
    }

    @Test
    void selectedHotbarItemCountTriggerInfersInventoryPermission() throws Exception {
        String proposal = """
                {
                  "displayName": "Low stack reminder",
                  "cooldownSeconds": 90,
                  "triggers": [
                    {"type": "selected_hotbar_item_count_below", "threshold": 5}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Selected stack is low"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("inventory_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "inventory_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("inventory_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 5)));
    }

    @Test
    void weatherTriggersInferWorldReadPermissionForComposedModule() throws Exception {
        String proposal = """
                {
                  "displayName": "Storm alert",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type": "weather_raining", "threshold": 1},
                    {"type": "weather_thundering", "threshold": 1}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Storm detected"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("world_info_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("world_info_read"), rule.requiredReadPermissions);
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000, true, false)));
        assertTrue(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000, false, true)));
        assertFalse(rule.matches(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000, false, false)));
    }

    @Test
    void rejectsMultiTriggerModulesWithUnknownConditionsOrTooManyConditions() {
        String unknown = """
                {
                  "displayName": "Unknown trigger",
                  "cooldownSeconds": 120,
                  "triggers": [{"type": "execute_anything", "threshold": 1}],
                  "operations": [{"id": "hud.notify", "arguments": {"message": "No"} }]
                }
                """;
        String tooMany = """
                {
                  "displayName": "Too many triggers",
                  "cooldownSeconds": 120,
                  "triggers": [
                    {"type":"hunger_below","threshold":1},
                    {"type":"hunger_below","threshold":2},
                    {"type":"hunger_below","threshold":3},
                    {"type":"hunger_below","threshold":4},
                    {"type":"hunger_below","threshold":5},
                    {"type":"hunger_below","threshold":6},
                    {"type":"hunger_below","threshold":7},
                    {"type":"hunger_below","threshold":8},
                    {"type":"hunger_below","threshold":9}
                  ],
                  "operations": [{"id":"hud.notify","arguments":{"message":"No"}}]
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(unknown));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(tooMany));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }


    @Test
    void multipleMovementTriggersInferPlayerStatusPermissionTogether() throws Exception {
        String proposal = """
                {
                  "displayName": "Movement state watcher",
                  "cooldownSeconds": 90,
                  "triggers": [
                    {"type": "player_sneaking", "threshold": 1},
                    {"type": "player_swimming", "threshold": 1},
                    {"type": "player_in_water", "threshold": 1},
                    {"type": "player_climbing", "threshold": 1}
                  ],
                  "operations": [
                    {"id": "hud.notify", "arguments": {"message": "Movement state changed"}}
                  ]
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);
        assertEquals(java.util.Set.of("player_status_read", "hud_notify"),
                VectorPermissionStore.getExtensionPermissions(id).keySet());
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "player_status_read"));
        var rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals(java.util.Set.of("player_status_read"), rule.requiredReadPermissions);
        var active = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false,
                true, true, true, true);
        assertTrue(rule.matches(active));
        var inactive = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false);
        assertFalse(rule.matches(inactive));
    }


    @Test
    void onEnterTransitionStateIsIsolatedPerModule() {
        java.util.Map<String, Boolean> previous = new java.util.HashMap<>();

        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", true));
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_b", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_b", true));

        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", false));
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_b", true));
    }

    @Test
    void clearingOnEnterStateAllowsFreshEntryWithoutAffectingOtherModules() {
        java.util.Map<String, Boolean> previous = new java.util.HashMap<>();

        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", true));
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_b", true));

        VectorAutomationRuntime.clearOnEnterState(previous, "zone_a");

        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", true));
        assertFalse(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_b", true));
    }

    @Test
    void clearingUnknownOnEnterStateIsSafe() {
        java.util.Map<String, Boolean> previous = new java.util.HashMap<>();
        previous.put("zone_a", true);

        assertDoesNotThrow(() -> VectorAutomationRuntime.clearOnEnterState(previous, "missing"));
        assertTrue(previous.get("zone_a"));
    }

    @Test
    void clearingAllOnEnterStateStartsFreshAfterWorldDiscontinuity() {
        java.util.Map<String, Boolean> previous = new java.util.HashMap<>();
        previous.put("zone_a", true);
        previous.put("zone_b", true);

        VectorAutomationRuntime.clearAllOnEnterState(previous);

        assertTrue(previous.isEmpty());
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_a", true));
        assertTrue(VectorAutomationRuntime.shouldFireOnEnter(previous, "zone_b", true));
    }

    @Test
    void cooldownUsesMonotonicElapsedTimeAndHonorsExactBoundary() {
        long previous = 5_000_000_000L;

        assertFalse(VectorAutomationRuntime.isCooldownElapsed(
                previous + 29_999_999_999L, previous, 30));
        assertTrue(VectorAutomationRuntime.isCooldownElapsed(
                previous + 30_000_000_000L, previous, 30));
        assertTrue(VectorAutomationRuntime.isCooldownElapsed(
                previous + 31_000_000_000L, previous, 30));
    }

    @Test
    void cooldownRejectsNegativeDurations() {
        assertFalse(VectorAutomationRuntime.isCooldownElapsed(10_000L, 0L, -1));
    }

    @Test
    void cooldownElapsedCalculationHandlesMonotonicCounterWraparound() {
        long previous = Long.MAX_VALUE - 10_000_000_000L;
        long now = Long.MIN_VALUE + 25_000_000_000L;

        assertTrue(VectorAutomationRuntime.isCooldownElapsed(now, previous, 30));
    }


}
