package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;

/**
 * Small, explicit allow-list of local game actions.
 * Arbitrary server commands are never forwarded from voice input.
 */
public final class GameActions {
    private GameActions() {}

    public static boolean tryHandle(MinecraftClient client, String spokenText) {
        if (client == null || client.player == null || spokenText == null) return false;
        // Automation commands must be resolved before generic read-only
        // status lookups such as "how hungry am I?".
        if (VectorAutoEatManager.tryHandle(client, spokenText)) return true;
        if (VectorPlayerAssist.tryHandle(client, spokenText)) return true;

        String command = spokenText.trim().toLowerCase(java.util.Locale.ROOT);

        if (command.matches("^(открой|открывай) (инвентарь|инвентарь игрока)$")
                || command.equals("инвентарь")) {
            if (!VectorConfig.permissionInventory) { feedback(client, "Доступ к инвентарю отключён в VECTOR → Доступ."); return true; }
            client.setScreen(new InventoryScreen(client.player));
            feedback(client, "Открываю инвентарь.");
            return true;
        }

        if (command.matches("^(закрой|закрывай) (инвентарь|окно)$")
                || command.equals("закрой меню")) {
            client.setScreen(null);
            feedback(client, "Закрываю окно.");
            return true;
        }

        // Normalize natural variations and small speech-recognition errors, but only
        // resolve to this fixed allow-list; arbitrary slash commands remain blocked.
        String serverCommand = resolveServerMenuCommand(command);
        if (serverCommand != null) {
            if (!VectorConfig.permissionMenuCommands) { feedback(client, "Команды меню сервера отключены в VECTOR → Доступ."); return true; }
            client.player.networkHandler.sendChatCommand(serverCommand);
            feedback(client, switch (serverCommand) {
                case "pass" -> "Открываю паспорт.";
                case "med card" -> "Открываю медицинскую карту.";
                default -> "Открываю вызовы.";
            });
            return true;
        }

        String message = extractChatMessage(spokenText.trim());
        if (message != null) {
            if (message.isBlank()) {
                feedback(client, "Не расслышал текст для чата.");
            } else if (message.startsWith("/")) {
                feedback(client, "Произвольные slash-команды запрещены. Доступны только паспорт, медкарта и вызовы.");
            } else if (!VectorConfig.permissionChatSend) {
                feedback(client, "Отправка сообщений в чат отключена в VECTOR → Доступ.");
            } else {
                client.player.networkHandler.sendChatMessage(message);
                feedback(client, "Отправлено в чат.");
            }
            return true;
        }

        return false;
    }

    public static String resolveServerMenuCommand(String phrase) {
        String value = phrase == null ? "" : phrase.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^A-Za-zА-Яа-яЁё0-9]", "");
        for (String prefix : new String[]{"откроймне", "открой", "открывай", "покажимне", "покажи", "сделай"}) {
            if (value.startsWith(prefix)) { value = value.substring(prefix.length()); break; }
        }
        if (value.isBlank()) return null;
        if (value.equals("pass")) return "pass";
        if (value.equals("medcard")) return "med card";
        String[][] groups = {
                {"pass", "паспорт", "пасс", "мойпаспорт", "моихпаспорт"},
                {"med card", "медкарта", "медкарту", "медицинскаякарта", "медицинскуюкарту",
                        "медицинскойкарты", "моюмедкарту", "моюмедицинскуюкарту", "моямедкарта"},
                {"calls", "вызовы", "вызов"}
        };
        for (String[] group : groups) {
            for (int i = 1; i < group.length; i++) {
                String alias = group[i];
                if (value.equals(alias) || editDistanceAtMost(value, alias, alias.length() >= 9 ? 2 : 1)) return group[0];
            }
        }
        return null;
    }

    private static boolean editDistanceAtMost(String a, String b, int limit) {
        if (Math.abs(a.length() - b.length()) > limit) return false;
        int[] previous = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] current = new int[b.length() + 1];
            current[0] = i;
            int rowMin = current[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
                rowMin = Math.min(rowMin, current[j]);
            }
            if (rowMin > limit) return false;
            previous = current;
        }
        return previous[b.length()] <= limit;
    }

    private static String extractChatMessage(String text) {
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        String[] prefixes = {"напиши в чат ", "скажи в чат ", "отправь в чат "};
        for (String prefix : prefixes) {
            if (lower.startsWith(prefix)) return text.substring(prefix.length()).trim();
        }
        return null;
    }

    public static boolean shouldHandleFromPhone(String request) {
        if (request == null || request.isBlank()) return false;
        String lower = request.toLowerCase(java.util.Locale.ROOT);
        return resolveServerMenuCommand(lower) != null
                || extractChatMessage(request.trim()) != null
                || lower.matches("^(открой|открывай) (инвентарь|инвентарь игрока)$")
                || lower.equals("инвентарь")
                || lower.matches("^(закрой|закрывай) (инвентарь|окно)$")
                || lower.equals("закрой меню");
    }

    private static void feedback(MinecraftClient client, String message) {
        VectorHud.setResponse(message);
        if (!VectorHud.isPhoneOutputMode()) VectorToastHud.show("VECTOR", message);
    }
}
