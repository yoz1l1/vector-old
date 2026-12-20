package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Optional client-side hunger watcher. It only uses food already in the player's
 * inventory and restores any temporary hotbar swap after the eating sequence.
 */
public final class VectorAutoEatManager {
    private static final Pattern THRESHOLD_PATTERN =
            Pattern.compile("(?:ниже|меньше|до|порог(?:а|ом)?)[^0-9]{0,32}([0-9]{1,3})");
    private static final int EATING_RETRY_TICKS = 36;
    private static final int MAX_INVENTORY_SLOTS = 36;

    private static int assignedHotbarSlot = -1;
    private static int swappedInventorySlot = -1;
    private static int rememberedSelectedSlot = -1;
    private static String expectedFoodId = "";
    private static String expectedFoodRemainderId = "";
    /** Owning module for a one-shot-to-full-hunger inventory eating task. */
    private static String moduleEatingExtensionId;
    private static boolean sessionActive;
    private static int nextAttemptAge;
    private static int lastNoFoodNoticeAge = Integer.MIN_VALUE;

    private VectorAutoEatManager() {}

    private record FoodChoice(int inventorySlot, String itemId, String remainderItemId,
                              int hunger, float saturation) {}

    public static boolean tryHandle(MinecraftClient client, String spokenText) {
        if (client == null || client.player == null || spokenText == null) return false;
        String command = spokenText.toLowerCase(Locale.ROOT).trim();
        if (isModuleCreationRequest(command)) return false;
        boolean enable = isEnableRequest(command);
        boolean disable = isDisableRequest(command);
        boolean thresholdUpdate = isThresholdUpdateRequest(command);

        if (!enable && !disable && !thresholdUpdate) return false;

        if (disable) {
            VectorConfig.autoEatEnabled = false;
            VectorConfig.save();
            String reply = "Контроль голода выключен.";
            VectorSessionContext.recordTurn(spokenText, reply);
            VectorHud.setRequest(spokenText);
            VectorHud.setResponse(reply);
            VectorToastHud.show("VECTOR · АВТОПОЕДАНИЕ", reply);
            return true;
        }

        if (thresholdUpdate && !enable) {
            Matcher matcher = THRESHOLD_PATTERN.matcher(command);
            if (matcher.find()) {
                VectorConfig.autoEatThreshold = clampThreshold(Integer.parseInt(matcher.group(1)));
                VectorConfig.save();
                String reply = "Порог автопоедания установлен на " + VectorConfig.autoEatThreshold
                        + "/20. Автопоедание " + (VectorConfig.autoEatEnabled ? "включено." : "пока выключено.");
                VectorSessionContext.recordTurn(spokenText, reply);
                VectorHud.setRequest(spokenText);
                VectorHud.setResponse(reply);
                VectorToastHud.show("VECTOR · АВТОПОЕДАНИЕ", reply);
            } else {
                String reply = "Укажи порог голода числом от 1 до 20, например: «установи порог голода 8».";
                VectorHud.setRequest(spokenText);
                VectorHud.setResponse(reply);
                VectorToastHud.show("VECTOR · АВТОПОЕДАНИЕ", reply);
            }
            return true;
        }

        if (!VectorConfig.permissionInventory) {
            String reply = "Автопоедание требует разрешения на работу с инвентарём. Включи его в VECTOR → Доступ.";
            VectorHud.setRequest(spokenText);
            VectorHud.setResponse(reply);
            VectorToastHud.show("VECTOR · ДОСТУП", reply);
            return true;
        }

        Matcher matcher = THRESHOLD_PATTERN.matcher(command);
        if (matcher.find()) {
            try {
                VectorConfig.autoEatThreshold = clampThreshold(Integer.parseInt(matcher.group(1)));
            } catch (NumberFormatException ignored) {
                String reply = "Порог голода должен быть числом от 1 до 20.";
                VectorHud.setRequest(spokenText);
                VectorHud.setResponse(reply);
                VectorToastHud.show("VECTOR", reply);
                return true;
            }
        }

        VectorConfig.autoEatEnabled = true;
        VectorConfig.save();
        String reply = "Включено: еда при голоде ниже " + VectorConfig.autoEatThreshold
                + "/20, до полного насыщения.";
        VectorSessionContext.recordTurn(spokenText, reply);
        VectorHud.setRequest(spokenText);
        VectorHud.setResponse(reply);
        VectorToastHud.show("VECTOR · АВТОПОЕДАНИЕ", reply);
        return true;
    }


    /**
     * Starts food consumption on behalf of an approved module. The module's own
     * inventory_consume permission is checked here and again on every tick.
     */
    public static boolean startModuleEating(MinecraftClient client, String extensionId) {
        if (client == null || client.player == null || client.interactionManager == null
                || extensionId == null || !hasModuleEatingGrant(extensionId)) return false;
        if (moduleEatingExtensionId != null && !moduleEatingExtensionId.equals(extensionId)) return false;
        boolean alreadyRunning = extensionId.equals(moduleEatingExtensionId);
        moduleEatingExtensionId = extensionId;
        sessionActive = true;
        nextAttemptAge = Math.min(nextAttemptAge, client.player.age);
        if (!alreadyRunning) {
            VectorToastHud.show("VECTOR · АВТОПОЕДАНИЕ",
                    "Модуль ищет безопасную еду в инвентаре и будет есть до полного уровня еды.");
            VectorExtensionManager.log(extensionId, "Запущен поиск безопасной еды в инвентаре до полного уровня еды.");
        }
        return true;
    }

    private static boolean hasModuleEatingGrant(String extensionId) {
        return VectorExtensionStore.isRegistered(extensionId)
                && "installed".equals(VectorExtensionStore.getStatus(extensionId))
                && VectorPermissionStore.isExtensionEnabled(extensionId)
                // hunger_below requires this read grant; do not let a running task
                // outlive the module's permission to inspect the hunger bar.
                && VectorPermissionStore.isExtensionPermissionEnabled(extensionId, "player_status_read")
                && VectorPermissionStore.isExtensionPermissionEnabled(extensionId, "inventory_consume")
                && VectorExtensionStore.verifyPackageIntegrity(extensionId);
    }

    public static void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.interactionManager == null) {
            clearTracking();
            return;
        }

        // Never send a slot action into an open container. A temporary hotbar swap
        // is restored only after returning to the normal player inventory handler.
        // The dedicated VECTOR phone is an overlay screen, not an inventory
        // container. Keep module food tasks running while the user chats with VECTOR.
        // Real container screens remain blocked by the handler identity check below.
        if ((client.currentScreen != null && !(client.currentScreen instanceof VectorPhoneScreen))
                || client.player.currentScreenHandler != client.player.playerScreenHandler
                || client.player.isUsingItem()) return;

        boolean moduleTask = moduleEatingExtensionId != null;
        if (moduleTask && !hasModuleEatingGrant(moduleEatingExtensionId)) {
            String revokedModule = moduleEatingExtensionId;
            moduleEatingExtensionId = null;
            restoreTemporarySwap(client);
            VectorExtensionManager.log(revokedModule,
                    "Автопоедание остановлено: разрешение inventory_consume отозвано.");
            return;
        }
        if (!moduleTask && (!VectorConfig.autoEatEnabled || !VectorConfig.permissionInventory)) {
            restoreTemporarySwap(client);
            return;
        }
        if (client.player.age < nextAttemptAge) return;

        PlayerInventory inventory = client.player.getInventory();
        int foodLevel = client.player.getHungerManager().getFoodLevel();
        if (foodLevel >= 20) {
            restoreTemporarySwap(client);
            if (moduleTask) {
                VectorExtensionManager.log(moduleEatingExtensionId,
                        "Автопоедание завершено: уровень еды заполнен.");
                moduleEatingExtensionId = null;
            }
            return;
        }
        // Once a sequence starts, keep eating to full hunger even if the first
        // item lifts the hunger bar back above the activation threshold.
        if (!sessionActive) {
            if (!moduleTask && !shouldTrigger(foodLevel, VectorConfig.autoEatThreshold)) return;
            sessionActive = true;
        }

        if (assignedHotbarSlot >= 0) {
            ItemStack held = inventory.getStack(assignedHotbarSlot);
            String heldId = held.isEmpty() ? "" : Registries.ITEM.getId(held.getItem()).toString();
            if (inventory.selectedSlot != assignedHotbarSlot) {
                restoreTemporarySlotSwap(client);
                sessionActive = false;
                if (moduleTask) stopModuleEating("Автопоедание остановлено: игрок вручную переключил слот хотбара.");
                return;
            }
            if (held.isEmpty() || isConsumedFoodRemainder(
                    expectedFoodId, expectedFoodRemainderId, heldId)) {
                // The food was consumed. If it left a bowl/bottle in the selected
                // slot, return that container to the food's original inventory slot
                // while restoring whatever was temporarily displaced from the hotbar.
                restoreTemporarySlotSwap(client);
            } else if (!expectedFoodId.equals(heldId)) {
                restoreTemporarySwap(client);
                if (moduleTask) stopModuleEating("Автопоедание остановлено: выбранный модулем предмет изменился.");
                return;
            } else {
                startEating(client);
                return;
            }
        }

        FoodChoice choice = findBestFood(inventory);
        if (choice == null) {
            if (lastNoFoodNoticeAge == Integer.MIN_VALUE
                    || client.player.age - lastNoFoodNoticeAge >= 200) {
                lastNoFoodNoticeAge = client.player.age;
                VectorToastHud.show("VECTOR · АВТОПОЕДАНИЕ",
                        "Голод низкий, но подходящей еды в инвентаре нет.");
            }
            nextAttemptAge = client.player.age + 40;
            if (moduleTask) stopModuleEating("Автопоедание остановлено: безопасной еды в инвентаре не найдено.");
            return;
        }

        rememberedSelectedSlot = inventory.selectedSlot;
        expectedFoodId = choice.itemId();
        expectedFoodRemainderId = choice.remainderItemId();
        if (choice.inventorySlot() <= 8) {
            assignedHotbarSlot = choice.inventorySlot();
            swappedInventorySlot = -1;
        } else {
            int hotbarTarget = findEmptyHotbarSlot(inventory);
            if (hotbarTarget < 0) hotbarTarget = inventory.selectedSlot;
            int screenSlot = findPlayerScreenSlot(client, choice.inventorySlot());
            if (screenSlot < 0) {
                nextAttemptAge = client.player.age + 20;
                return;
            }
            client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId,
                    screenSlot, hotbarTarget, SlotActionType.SWAP, client.player);
            assignedHotbarSlot = hotbarTarget;
            swappedInventorySlot = choice.inventorySlot();
        }

        inventory.selectedSlot = assignedHotbarSlot;
        startEating(client);
    }

    private static void startEating(MinecraftClient client) {
        if (assignedHotbarSlot < 0 || client.player.isUsingItem()) return;
        ItemStack food = client.player.getInventory().getStack(assignedHotbarSlot);
        if (food.isEmpty() || food.getItem().getFoodComponent() == null) {
            restoreTemporarySwap(client);
            return;
        }
        client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
        nextAttemptAge = client.player.age + EATING_RETRY_TICKS;
    }

    private static FoodChoice findBestFood(PlayerInventory inventory) {
        FoodChoice best = null;
        for (int slot = 0; slot < Math.min(MAX_INVENTORY_SLOTS, inventory.size()); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isEmpty()) continue;
            FoodComponent food = stack.getItem().getFoodComponent();
            if (food == null) continue;

            String id = Registries.ITEM.getId(stack.getItem()).toString();
            if (isUndesirableFood(id) || hasHarmfulFoodEffects(food)) continue;
            net.minecraft.item.Item remainder = stack.getItem().getRecipeRemainder();
            String remainderId = remainder == null ? ""
                    : Registries.ITEM.getId(remainder).toString();
            FoodChoice candidate = new FoodChoice(slot, id, remainderId,
                    food.getHunger(), food.getSaturationModifier());
            if (best == null || candidate.hunger() > best.hunger()
                    || (candidate.hunger() == best.hunger()
                    && candidate.saturation() > best.saturation())) best = candidate;
        }
        return best;
    }

    static boolean isModuleCreationRequest(String spokenText) {
        if (spokenText == null) return false;
        String command = spokenText.toLowerCase(Locale.ROOT).trim();
        return containsAny(command, "создай модуль", "создать модуль", "сделай модуль",
                "сделать модуль", "сгенерируй модуль", "создание модуля",
                "новый модуль", "сконструируй модуль", "собери модуль");
    }

    static boolean isEnableRequest(String spokenText) {
        if (spokenText == null) return false;
        String command = spokenText.toLowerCase(Locale.ROOT).trim();
        if (isModuleCreationRequest(command)) return false;
        boolean hungerTopic = command.contains("голод") || command.contains("сытост");
        boolean automationIntent = containsAny(command,
                "автопоед", "автоед", "следи", "следить", "контролируй", "отслеживай",
                "не давай", "не позволяй", "не допускай", "опуск", "опуст", "поддерживай", "автоматическ",
                "съешь", "ешь", "достань еду", "возьми еду", "восполняй", "пополни");
        return hungerTopic && automationIntent || command.contains("включи автопоедание");
    }

    static boolean isThresholdUpdateRequest(String spokenText) {
        if (spokenText == null) return false;
        String command = spokenText.toLowerCase(Locale.ROOT).trim();
        if (isModuleCreationRequest(command)) return false;
        return (command.contains("голод") || command.contains("сытост"))
                && containsAny(command, "порог", "лимит", "установи", "поставь");
    }

    static boolean isDisableRequest(String spokenText) {
        if (spokenText == null) return false;
        String command = spokenText.toLowerCase(Locale.ROOT).trim();
        if (isModuleCreationRequest(command)) return false;
        boolean hungerTopic = command.contains("голод") || command.contains("сытост");
        boolean disableIntent = containsAny(command, "выключи", "отключи", "перестань",
                "не надо", "останови", "не следи", "не контролируй", "не отслеживай");
        return disableIntent && (hungerTopic || command.contains("автопоед") || command.contains("автоед"));
    }

    private static boolean containsAny(String value, String... terms) {
        for (String term : terms) if (value.contains(term)) return true;
        return false;
    }

    static boolean hasHarmfulFoodEffects(FoodComponent food) {
        if (food == null) return true;
        return food.getStatusEffects().stream().anyMatch(effect ->
                isHarmfulFoodEffect(effect.getSecond(), effect.getFirst().getEffectType().isBeneficial()));
    }

    static boolean isHarmfulFoodEffect(float applicationChance, boolean beneficial) {
        return applicationChance > 0.0f && !beneficial;
    }

    static boolean isConsumedFoodRemainder(String expectedFoodId, String expectedRemainderId,
                                           String currentItemId) {
        return expectedFoodId != null && expectedRemainderId != null && currentItemId != null
                && !expectedRemainderId.isBlank()
                && !expectedRemainderId.equals(expectedFoodId)
                && expectedRemainderId.equals(currentItemId);
    }

    private static boolean isUndesirableFood(String id) {
        return id.equals("minecraft:rotten_flesh")
                || id.equals("minecraft:spider_eye")
                || id.equals("minecraft:poisonous_potato")
                || id.equals("minecraft:pufferfish")
                || id.equals("minecraft:chicken");
    }

    private static int findEmptyHotbarSlot(PlayerInventory inventory) {
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getStack(slot).isEmpty()) return slot;
        }
        return -1;
    }

    private static int findPlayerScreenSlot(MinecraftClient client, int inventorySlot) {
        for (int i = 0; i < client.player.playerScreenHandler.slots.size(); i++) {
            Slot candidate = client.player.playerScreenHandler.slots.get(i);
            if (candidate.inventory == client.player.getInventory()
                    && candidate.getIndex() == inventorySlot) return i;
        }
        return -1;
    }

    private static void restoreTemporarySwap(MinecraftClient client) {
        restoreTemporarySlotSwap(client);
        sessionActive = false;
    }

    private static void restoreTemporarySlotSwap(MinecraftClient client) {
        if (assignedHotbarSlot < 0) return;
        PlayerInventory inventory = client.player.getInventory();
        if (swappedInventorySlot >= 0
                && client.player.currentScreenHandler == client.player.playerScreenHandler) {
            int screenSlot = findPlayerScreenSlot(client, swappedInventorySlot);
            ItemStack hotbarStack = inventory.getStack(assignedHotbarSlot);
            String currentId = hotbarStack.isEmpty()
                    ? "" : Registries.ITEM.getId(hotbarStack.getItem()).toString();
            if (screenSlot >= 0 && (hotbarStack.isEmpty() || expectedFoodId.equals(currentId)
                    || isConsumedFoodRemainder(expectedFoodId, expectedFoodRemainderId, currentId))) {
                client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId,
                        screenSlot, assignedHotbarSlot, SlotActionType.SWAP, client.player);
            }
        }
        if (inventory.selectedSlot == assignedHotbarSlot && rememberedSelectedSlot >= 0) {
            inventory.selectedSlot = rememberedSelectedSlot;
        }
        clearSlotTracking();
    }

    private static void stopModuleEating(String reason) {
        String extensionId = moduleEatingExtensionId;
        moduleEatingExtensionId = null;
        sessionActive = false;
        if (extensionId != null) VectorExtensionManager.log(extensionId, reason);
    }

    private static void clearSlotTracking() {
        assignedHotbarSlot = -1;
        swappedInventorySlot = -1;
        rememberedSelectedSlot = -1;
        expectedFoodId = "";
        expectedFoodRemainderId = "";
        nextAttemptAge = 0;
    }

    private static void clearTracking() {
        clearSlotTracking();
        sessionActive = false;
        moduleEatingExtensionId = null;
    }

    static boolean shouldTrigger(int foodLevel, int threshold) {
        return foodLevel >= 0 && foodLevel < 20 && foodLevel < clampThreshold(threshold);
    }

    static int clampThreshold(int threshold) {
        return Math.max(1, Math.min(20, threshold));
    }

    public static void onSessionEnded() {
        clearTracking();
        lastNoFoodNoticeAge = Integer.MIN_VALUE;
    }

    static int parseThreshold(String command, int fallback) {
        if (command == null) return clampThreshold(fallback);
        Matcher matcher = THRESHOLD_PATTERN.matcher(command.toLowerCase(Locale.ROOT));
        if (!matcher.find()) return clampThreshold(fallback);
        try {
            return clampThreshold(Integer.parseInt(matcher.group(1)));
        } catch (NumberFormatException ignored) {
            return clampThreshold(fallback);
        }
    }
}
