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

    /** Drops cached state after an extension manifest/spec update. */
    public static synchronized void invalidate(String extensionId) {
        if (extensionId == null) return;
        RULES.remove(extensionId);
        LAST_NOTIFICATION.remove(extensionId);
        FAILED.remove(extensionId);
    }

    /** Must be called on END_CLIENT_TICK. */
    public static synchronized void tick(MinecraftClient client) {
        VectorExtensionSnapshot snapshot = VectorExtensionSnapshot.capture(client);
        if (snapshot == null || client.player == null) return;
        for (String id : VectorPermissionStore.getExtensionIds()) {
            if (!VectorExtensionStore.isRegistered(id)) continue;
            if (!"installed".equals(VectorExtensionStore.getStatus(id))
                    || !VectorPermissionStore.isExtensionEnabled(id)) {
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
                        VectorToastHud.show("VECTOR · " + id,
                                "Расширение отключено: файл автоматизации не прошло проверку.");
                    }
                    continue;
                }
            }

            VectorExtensionSdk.ActionDescriptor action = VectorExtensionSdk.getAction(rule.action);
            if (action == null
                    || !VectorPermissionStore.isExtensionPermissionEnabled(id, action.requiredPermission())) continue;
            if (!snapshot.matchesTrigger(rule.trigger, rule.threshold)) continue;

            long now = System.currentTimeMillis();
            long previous = LAST_NOTIFICATION.getOrDefault(id, 0L);
            if (now - previous < rule.cooldownSeconds * 1000L) continue;
            if ("notify".equals(rule.action)) {
                VectorToastHud.show(VectorExtensionStore.getDisplayName(id), rule.message);
                VectorExtensionManager.log(id, "HUD-уведомление показано.");
            } else if ("chat_send".equals(rule.action)) {
                if (rule.message.startsWith("/") || client.player.networkHandler == null) continue;
                client.player.networkHandler.sendChatMessage(rule.message);
                VectorExtensionManager.log(id, "Сообщение отправлено в игровой чат.");
            } else {
                continue;
            }
            LAST_NOTIFICATION.put(id, now);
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
                VectorToastHud.show("VECTOR · " + id,
                        "Расширение отключено: контрольная сумма пакета изменилась.");
            }
        }
        return false;
    }
}
