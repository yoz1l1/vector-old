package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Closed declarative operation registry. Models may compose registered operations,
 * but cannot supply code, reflection targets, commands, or Minecraft object names.
 * Permission checks are performed immediately before every operation.
 */
public final class VectorOperationRegistry {
    public record OperationDescriptor(String id, String description, String permissionId,
                                      String permissionDescription, int maximumMessageLength) {}
    public record OperationCall(String id, String message) {}

    @FunctionalInterface
    private interface Handler {
        boolean execute(MinecraftClient client, String extensionId, String message);
    }

    private record RegisteredOperation(OperationDescriptor descriptor, Handler handler) {}

    private static final Map<String, RegisteredOperation> OPERATIONS;
    private static final Set<String> CALL_FIELDS = Set.of("id", "arguments");
    private static final Set<String> ARGUMENT_FIELDS = Set.of("message");
    private static final int MAX_OPERATIONS_PER_MODULE = 8;

    static {
        Map<String, RegisteredOperation> operations = new LinkedHashMap<>();
        register(operations, new OperationDescriptor("hud.notify",
                "Показывает короткое уведомление VECTOR поверх игрового интерфейса.",
                "hud_notify", "Разрешает показывать уведомления VECTOR на HUD.", 120),
                (client, id, message) -> {
                    VectorToastHud.show(VectorExtensionStore.getDisplayName(id), message);
                    VectorExtensionManager.log(id, "HUD-уведомление показано.");
                    return true;
                });
        register(operations, new OperationDescriptor("hud.notify_voice",
                "Показывает приватное уведомление VECTOR слева на HUD и произносит его настроенным голосом.",
                "hud_notify", "Разрешает показывать текстовые и голосовые уведомления VECTOR на HUD.", 120),
                (client, id, message) -> {
                    if (client.player == null) return false;
                    VectorToastHud.show(VectorExtensionStore.getDisplayName(id), message);
                    if (VectorConfig.ttsEnabled) {
                        VoiceOutput.speak(message);
                    } else {
                        VectorToastHud.show("VECTOR · ГОЛОС ВЫКЛЮЧЕН",
                                "Текст показан. Включи озвучку во вкладке ГОЛОС, чтобы получать голосовые предупреждения.");
                    }
                    VectorExtensionManager.log(id, VectorConfig.ttsEnabled
                            ? "Текстовое и голосовое HUD-уведомление показано."
                            : "Текстовое HUD-уведомление показано; озвучка отключена в настройках.");
                    return true;
                });
        register(operations, new OperationDescriptor("voice.speak",
                "Произносит объявление только настроенным голосом Piper, без текстовой плашки или HUD-сообщения.",
                "voice_speak", "Разрешает VECTOR произносить голосовые объявления без вывода их текста на HUD.", 120),
                (client, id, message) -> {
                    if (client.player == null || !VectorConfig.ttsEnabled) {
                        VectorExtensionManager.log(id, "Голосовое объявление не запущено: голосовой вывод отключён.");
                        return false;
                    }
                    VoiceOutput.speakVoiceOnly(message, error -> {
                        VectorExtensionManager.log(id, "Голосовое объявление не воспроизведено: "
                                + (error == null ? "неизвестная ошибка" : error));
                        VectorToastHud.show("VECTOR · ГОЛОС",
                                "Не удалось воспроизвести голосовое объявление: "
                                        + (error == null ? "неизвестная ошибка" : error));
                    });
                    VectorExtensionManager.log(id, "Запущено голосовое объявление без текстовой плашки.");
                    return true;
                });
        register(operations, new OperationDescriptor("chat.send",
                "Отправляет обычный текст в игровой чат; slash-команды запрещены.",
                "chat_send", "Разрешает отправлять обычный текст в чат; slash-команды запрещены.", 256),
                (client, id, message) -> {
                    if (client.player == null || client.player.networkHandler == null
                            || message.startsWith("/")) return false;
                    client.player.networkHandler.sendChatMessage(message);
                    VectorExtensionManager.log(id, "Сообщение отправлено в игровой чат.");
                    return true;
                });
        register(operations, new OperationDescriptor("hud.actionbar",
                "Показывает короткий текст в строке над панелью быстрого доступа.",
                "hud_actionbar", "Разрешает показывать обычный текст в строке actionbar над панелью быстрого доступа.", 256),
                (client, id, message) -> {
                    if (client.player == null) return false;
                    client.player.sendMessage(Text.literal(message), true);
                    VectorExtensionManager.log(id, "Сообщение actionbar показано.");
                    return true;
                });
        register(operations, new OperationDescriptor("hud.title",
                "Показывает короткий заголовок по центру экрана игры.",
                "hud_title", "Разрешает показывать заголовки на экране игры.", 128),
                (client, id, message) -> {
                    if (client.player == null || client.inGameHud == null) return false;
                    client.inGameHud.setTitle(Text.literal(message));
                    VectorExtensionManager.log(id, "Заголовок HUD показан.");
                    return true;
                });
        register(operations, new OperationDescriptor("hud.subtitle",
                "Показывает короткий подзаголовок под текущим заголовком экрана.",
                "hud_subtitle", "Разрешает показывать подзаголовки на экране игры.", 128),
                (client, id, message) -> {
                    if (client.player == null || client.inGameHud == null) return false;
                    client.inGameHud.setSubtitle(Text.literal(message));
                    VectorExtensionManager.log(id, "Подзаголовок HUD показан.");
                    return true;
                });
        register(operations, new OperationDescriptor("hud.sound",
                "Воспроизводит один из трёх встроенных коротких звуковых сигналов.",
                "hud_sound", "Разрешает воспроизводить ограниченные звуковые сигналы интерфейса.", 16),
                (client, id, signal) -> {
                    if (client.player == null) return false;
                    switch (signal) {
                        case "success" -> client.player.playSound(
                                SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.6F, 1.0F);
                        case "alert" -> client.player.playSound(
                                SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), 0.6F, 1.0F);
                        case "reminder" -> client.player.playSound(
                                SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45F, 1.0F);
                        default -> { return false; }
                    }
                    VectorExtensionManager.log(id, "Звуковой сигнал HUD воспроизведён: " + signal + ".");
                    return true;
                });
        register(operations, new OperationDescriptor("inventory.select_hotbar_slot",
                "Выбирает слот хотбара текущего игрока (1–9), не используя предмет и не взаимодействуя с миром.",
                "inventory_hotbar_select",
                "Разрешает выбирать слот хотбара текущего игрока (1–9). Не использует предметы, не взаимодействует с миром и не перемещает игрока.",
                1),
                (client, id, message) -> {
                    if (client.player == null || !isValidHotbarSlotMessage(message)) return false;
                    int slot = Integer.parseInt(message);
                    client.player.getInventory().selectedSlot = slot - 1;
                    VectorExtensionManager.log(id, "Выбран слот хотбара " + slot + ".");
                    return true;
                });

        register(operations, new OperationDescriptor("player.eat_food",
                "Ищет безопасную еду во всех 36 слотах инвентаря, выбирает наиболее полезную и ест до полного уровня еды; слот и ID предмета не нужны.",
                "inventory_consume",
                "Разрешает модулю автоматически выбирать и использовать безопасную пищу из инвентаря игрока до полного уровня еды. Не выбрасывает предметы и не перемещает игрока.",
                16),
                (client, id, message) -> "until_full".equals(message)
                        && VectorAutoEatManager.startModuleEating(client, id));
        OPERATIONS = Map.copyOf(operations);
    }

    private VectorOperationRegistry() {}

    private static void register(Map<String, RegisteredOperation> target,
                                 OperationDescriptor descriptor, Handler handler) {
        target.put(descriptor.id(), new RegisteredOperation(descriptor, handler));
    }

    public static Map<String, String> getCatalog() {
        Map<String, String> result = new LinkedHashMap<>();
        for (RegisteredOperation operation : OPERATIONS.values()) {
            result.put(operation.descriptor().id(), operation.descriptor().description());
        }
        return Map.copyOf(result);
    }

    public static Map<String, String> getRequiredPermissions() {
        Map<String, String> result = new LinkedHashMap<>();
        for (RegisteredOperation operation : OPERATIONS.values()) {
            result.put(operation.descriptor().permissionId(),
                    operation.descriptor().permissionDescription());
        }
        return Map.copyOf(result);
    }

    public static String getRequiredPermission(String operationId) {
        RegisteredOperation operation = OPERATIONS.get(operationId);
        return operation == null ? null : operation.descriptor().permissionId();
    }

    /** Only the player's nine hotbar slots can be selected. */
    static boolean isValidHotbarSlotMessage(String message) {
        return message != null && message.length() == 1 && message.charAt(0) >= '1' && message.charAt(0) <= '9';
    }

    public static List<OperationCall> parseOperations(JsonArray source) throws IOException {
        if (source == null || source.isEmpty() || source.size() > MAX_OPERATIONS_PER_MODULE) {
            throw new IOException("Модуль должен содержать от 1 до " + MAX_OPERATIONS_PER_MODULE + " операций.");
        }
        List<OperationCall> calls = new ArrayList<>();
        for (var element : source) {
            if (!element.isJsonObject()) throw new IOException("Каждая операция должна быть JSON-объектом.");
            JsonObject operation = element.getAsJsonObject();
            if (!operation.keySet().equals(CALL_FIELDS)
                    || !operation.has("id") || !operation.get("id").isJsonPrimitive()
                    || !operation.getAsJsonPrimitive("id").isString()
                    || !operation.has("arguments") || !operation.get("arguments").isJsonObject()) {
                throw new IOException("Операция должна содержать только строковый id и объект arguments.");
            }
            String id = operation.get("id").getAsString();
            RegisteredOperation registered = OPERATIONS.get(id);
            if (registered == null) throw new IOException("Неизвестная операция SDK: " + id + ".");
            JsonObject arguments = operation.getAsJsonObject("arguments");
            if (!arguments.keySet().equals(ARGUMENT_FIELDS)
                    || !arguments.has("message") || !arguments.get("message").isJsonPrimitive()
                    || !arguments.getAsJsonPrimitive("message").isString()) {
                throw new IOException("Операция " + id + " должна содержать только строковый arguments.message.");
            }
            String message = sanitize(arguments.get("message").getAsString());
            if (message.isBlank() || message.length() > registered.descriptor().maximumMessageLength()) {
                throw new IOException("Недопустимая длина аргумента операции " + id + ".");
            }
            if ("hud.sound".equals(id)
                    && !Set.of("success", "alert", "reminder").contains(message)) {
                throw new IOException("hud.sound поддерживает только сигналы success, alert и reminder.");
            }
            if ("player.eat_food".equals(id) && !"until_full".equals(message)) {
                throw new IOException("player.eat_food поддерживает только аргумент until_full.");
            }
            if ("chat.send".equals(id) && message.startsWith("/")) {
                throw new IOException("Операция chat.send не может отправлять slash-команды.");
            }
            if ("inventory.select_hotbar_slot".equals(id) && !isValidHotbarSlotMessage(message)) {
                throw new IOException("inventory.select_hotbar_slot принимает только номер слота от 1 до 9.");
            }
            calls.add(new OperationCall(id, message));
        }
        return List.copyOf(calls);
    }

    public static boolean execute(String extensionId, OperationCall call, MinecraftClient client) {
        if (extensionId == null || call == null || client == null) return false;
        RegisteredOperation operation = OPERATIONS.get(call.id());
        if (operation == null || !isPermissionAuthorized(extensionId, operation.descriptor().permissionId())) return false;
        if (call.message() == null || call.message().isBlank()
                || call.message().length() > operation.descriptor().maximumMessageLength()
                || ("chat.send".equals(call.id()) && call.message().startsWith("/"))
                || ("hud.sound".equals(call.id())
                && !Set.of("success", "alert", "reminder").contains(call.message()))
                || ("inventory.select_hotbar_slot".equals(call.id())
                && !isValidHotbarSlotMessage(call.message()))
                || ("player.eat_food".equals(call.id()) && !"until_full".equals(call.message()))) return false;
        try {
            return operation.handler().execute(client, extensionId, call.message());
        } catch (RuntimeException exception) {
            VectorExtensionManager.log(extensionId, "Операция " + call.id()
                    + " завершилась ошибкой: " + exception.getClass().getSimpleName());
            return false;
        }
    }

    public static boolean isAuthorized(String extensionId, String operationId) {
        RegisteredOperation operation = OPERATIONS.get(operationId);
        return operation != null && isPermissionAuthorized(extensionId, operation.descriptor().permissionId());
    }

    private static boolean isPermissionAuthorized(String extensionId, String permissionId) {
        return VectorExtensionStore.isRegistered(extensionId)
                && "installed".equals(VectorExtensionStore.getStatus(extensionId))
                && VectorPermissionStore.isExtensionEnabled(extensionId)
                && VectorPermissionStore.isExtensionPermissionEnabled(extensionId, permissionId)
                && VectorExtensionStore.verifyPackageIntegrity(extensionId);
    }

    private static String sanitize(String value) {
        return value.replaceAll("[\\p{Cntrl}§]", " ").replaceAll("\\s+", " ").trim();
    }
}
