package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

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

    /** Must be called on END_CLIENT_TICK. */
    public static synchronized void tick(MinecraftClient client) {
        if (client == null || client.player == null) return;
        for (String id : VectorPermissionStore.getExtensionIds()) {
            if (!VectorExtensionStore.isRegistered(id)) continue;
            if (!"installed".equals(VectorExtensionStore.getStatus(id))
                    || !VectorPermissionStore.isExtensionEnabled(id)
                    || !VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify")) {
                continue;
            }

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

            boolean triggered = "hunger_below".equals(rule.trigger)
                    ? client.player.getHungerManager().getFoodLevel() < rule.threshold
                    : "health_below".equals(rule.trigger) && client.player.getHealth() < rule.threshold;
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
}
