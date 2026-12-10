package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Executes only the fixed, validated automation DSL; it never loads generated code. */
public final class VectorAutomationRuntime {
    private static final Map<String, VectorAutomationModuleStore.Rule> RULES = new HashMap<>();
    private static final Map<String, Long> LAST_NOTIFICATION = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();

    private VectorAutomationRuntime() {}

    public static synchronized void initialize() {
        RULES.clear();
        LAST_NOTIFICATION.clear();
        FAILED.clear();
    }

    /** Drops cached state after an extension manifest/spec update. */
    public static synchronized void invalidate(String extensionId) {
        if (extensionId == null) return;
        RULES.remove(extensionId);
        LAST_NOTIFICATION.remove(extensionId);
        FAILED.remove(extensionId);
    }

    /** Must be called on END_CLIENT_TICK. */
    public static synchronized void tick(MinecraftClient client) {
        if (client == null || client.player == null) return;
        for (String id : VectorPermissionStore.getExtensionIds()) {
            if (!VectorExtensionStore.isRegistered(id)) continue;
            if (!"installed".equals(VectorExtensionStore.getStatus(id))
                    || !VectorPermissionStore.isExtensionEnabled(id)
                    || !VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify")) {
                RULES.remove(id);
                LAST_NOTIFICATION.remove(id);
                continue;
            }
            // Cached rules are not trusted indefinitely: verify the on-disk package
            // before every execution so post-load tampering is detected as well.
            if (!verifyPackageBeforeExecution(id, client)) continue;

            Path specFile = VectorExtensionStore.getExtensionDirectory(id).resolve("automation.json");
            if (!Files.isRegularFile(specFile)) continue; // Trusted Java extensions are handled by VectorExtensionManager.

            VectorAutomationModuleStore.Rule rule = RULES.get(id);
            if (rule == null) {
                try {
                    rule = VectorAutomationModuleStore.loadRule(id);
                    RULES.put(id, rule);
                    FAILED.remove(id);
                    VectorExtensionManager.log(id, "Декларативная автоматизация загружена.");
                } catch (IOException | RuntimeException exception) {
                    if (FAILED.add(id)) {
                        VectorPermissionStore.setExtensionEnabled(id, false);
                        VectorExtensionStore.setStatus(id, "failed");
                        VectorExtensionManager.log(id, "Ошибка проверки automation.json: " + exception.getMessage());
                        client.player.sendMessage(Text.literal("[VECTOR] Расширение " + id
                                + " отключено: файл автоматизации не прошёл проверку."), false);
                    }
                    continue;
                }
            }

            boolean triggered;
            if ("hunger_below".equals(rule.trigger)) {
                triggered = client.player.getHungerManager().getFoodLevel() < rule.threshold;
            } else if ("health_below".equals(rule.trigger)) {
                triggered = client.player.getHealth() < rule.threshold;
            } else {
                triggered = "durability_below".equals(rule.trigger)
                        && hasEquippedItemBelowDurability(client, rule.threshold);
            }
            if (!triggered) continue;

            long now = System.currentTimeMillis();
            long previous = LAST_NOTIFICATION.getOrDefault(id, 0L);
            if (now - previous < rule.cooldownSeconds * 1000L) continue;
            LAST_NOTIFICATION.put(id, now);
            client.player.sendMessage(Text.literal("[VECTOR · " + VectorExtensionStore.getDisplayName(id)
                    + "] " + rule.message), false);
            VectorExtensionManager.log(id, "Уведомление отправлено.");
        }
    }
    /**
     * Revalidates the package even when its parsed rule is cached.
     * Returns false and fail-closes the extension after any integrity failure.
     */
    static synchronized boolean verifyPackageBeforeExecution(String id, MinecraftClient client) {
        if (VectorExtensionStore.verifyPackageIntegrity(id)) return true;
        RULES.remove(id);
        LAST_NOTIFICATION.remove(id);
        if (FAILED.add(id)) {
            VectorPermissionStore.setExtensionEnabled(id, false);
            VectorExtensionStore.setStatus(id, "failed");
            VectorExtensionManager.log(id, "Ошибка проверки целостности во время выполнения; расширение отключено.");
            if (client != null && client.player != null) {
                client.player.sendMessage(Text.literal("[VECTOR] Расширение " + id
                        + " отключено: контрольная сумма пакета изменилась."), false);
            }
        }
        return false;
    }

    private static boolean hasEquippedItemBelowDurability(MinecraftClient client, int thresholdPercent) {
        if (client.player == null) return false;
        if (isBelowDurability(client.player.getMainHandStack(), thresholdPercent)
                || isBelowDurability(client.player.getOffHandStack(), thresholdPercent)) return true;
        for (ItemStack armorPiece : client.player.getArmorItems()) {
            if (isBelowDurability(armorPiece, thresholdPercent)) return true;
        }
        return false;
    }

    private static boolean isBelowDurability(ItemStack stack, int thresholdPercent) {
        if (stack == null || stack.isEmpty() || !stack.isDamageable()) return false;
        int maximum = stack.getMaxDamage();
        if (maximum <= 0) return false;
        int remainingPercent = (maximum - stack.getDamage()) * 100 / maximum;
        return remainingPercent < thresholdPercent;
    }

}
