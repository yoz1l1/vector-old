package dev.vector;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.HashMap;
import java.util.Map;

/** Optional, rate-limited local reminders. No gameplay actions are performed. */
public final class VectorReminderManager {
    private static final long CHECK_INTERVAL_MS = 4_000L;
    private static final long ALERT_COOLDOWN_MS = 90_000L;
    private static Path settingsFile;
    private static boolean lowHealthEnabled;
    private static boolean lowFoodEnabled;
    private static boolean lowDurabilityEnabled;
    private static final Map<String, Long> LAST_ALERT = new HashMap<>();
    private static long lastCheckAt;

    private VectorReminderManager() {}

    public static synchronized void initialize(Path gameDirectory) {
        settingsFile = gameDirectory.resolve("vector-data").resolve("reminders.json");
        lowHealthEnabled = false;
        lowFoodEnabled = false;
        lowDurabilityEnabled = false;
        LAST_ALERT.clear();
        lastCheckAt = 0L;
        load();
    }

    public static synchronized void tick(MinecraftClient client) {
        if (client == null || client.player == null) return;
        long now = System.currentTimeMillis();
        if (now - lastCheckAt < CHECK_INTERVAL_MS) return;
        lastCheckAt = now;

        if (lowHealthEnabled && isLowHealth(client.player.getHealth())) {
            notifyOnce("health", "Низкое здоровье", "Осталось мало здоровья.");
        }
        if (lowFoodEnabled && isLowFood(client.player.getHungerManager().getFoodLevel())) {
            notifyOnce("food", "Заканчивается еда", "Запас сытости стал низким.");
        }
        if (lowDurabilityEnabled) {
            String worn = lowDurabilityItem(client);
            if (!worn.isBlank()) notifyOnce("durability", "Износ экипировки", worn + " почти сломан.");
        }
    }

    static boolean isLowHealth(float health) {
        return health <= 6.0f;
    }

    static boolean isLowFood(int food) {
        return food <= 6;
    }

    static int durabilityPercent(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.isDamageable() || stack.getMaxDamage() <= 0) return 100;
        return Math.max(0, Math.min(100,
                Math.round((stack.getMaxDamage() - stack.getDamage()) * 100.0f / stack.getMaxDamage())));
    }

    private static String lowDurabilityItem(MinecraftClient client) {
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isEmpty() && stack.isDamageable() && durabilityPercent(stack) <= 10) {
                return stack.getName().getString();
            }
        }
        return "";
    }

    private static void notifyOnce(String id, String title, String message) {
        long now = System.currentTimeMillis();
        long last = LAST_ALERT.getOrDefault(id, Long.MIN_VALUE);
        if (last != Long.MIN_VALUE && now >= last && now - last < ALERT_COOLDOWN_MS) return;
        LAST_ALERT.put(id, now);
        VectorToastHud.show("VECTOR · " + title, message);
    }

    public static synchronized boolean lowHealthEnabled() { return lowHealthEnabled; }
    public static synchronized boolean lowFoodEnabled() { return lowFoodEnabled; }
    public static synchronized boolean lowDurabilityEnabled() { return lowDurabilityEnabled; }

    public static synchronized void toggleLowHealth() {
        lowHealthEnabled = !lowHealthEnabled;
        save();
    }

    public static synchronized void toggleLowFood() {
        lowFoodEnabled = !lowFoodEnabled;
        save();
    }

    public static synchronized void toggleLowDurability() {
        lowDurabilityEnabled = !lowDurabilityEnabled;
        save();
    }

    private static void load() {
        if (settingsFile == null || !Files.isRegularFile(settingsFile)) {
            save();
            return;
        }
        try {
            if (Files.size(settingsFile) > 16 * 1024) throw new IOException("Файл напоминаний слишком большой");
            JsonObject json = JsonParser.parseString(Files.readString(settingsFile, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            lowHealthEnabled = bool(json, "lowHealth", false);
            lowFoodEnabled = bool(json, "lowFood", false);
            lowDurabilityEnabled = bool(json, "lowDurability", false);
        } catch (Exception exception) {
            Path damaged = settingsFile.resolveSibling("reminders.corrupt-" + System.currentTimeMillis() + ".json");
            try {
                Files.move(settingsFile, damaged, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveError) {
                System.err.println("[VECTOR] Не удалось сохранить повреждённые настройки напоминаний: " + moveError.getMessage());
            }
            lowHealthEnabled = false;
            lowFoodEnabled = false;
            lowDurabilityEnabled = false;
        }
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.getAsJsonPrimitive(key).isBoolean()) return fallback;
        return object.get(key).getAsBoolean();
    }

    private static void save() {
        if (settingsFile == null) return;
        JsonObject json = new JsonObject();
        json.addProperty("lowHealth", lowHealthEnabled);
        json.addProperty("lowFood", lowFoodEnabled);
        json.addProperty("lowDurability", lowDurabilityEnabled);
        Path temporary = settingsFile.resolveSibling("reminders.json.tmp");
        try {
            Files.createDirectories(settingsFile.getParent());
            Files.writeString(temporary, json.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, settingsFile, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, settingsFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            System.err.println("[VECTOR] Не удалось сохранить настройки напоминаний: " + exception.getMessage());
        }
    }
}
