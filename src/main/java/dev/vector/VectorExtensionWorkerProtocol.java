package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

/**
 * Versioned, bounded JSON envelope for a future out-of-process extension worker.
 *
 * This class only validates and serializes messages. It does not start a process,
 * execute extension code, grant capabilities, or trust worker-supplied permission state.
 */
public final class VectorExtensionWorkerProtocol {
    public static final int PROTOCOL_VERSION = 2;
    public static final int MAX_MESSAGE_BYTES = 64 * 1024;

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z][a-z0-9_-]{2,47}");
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[a-zA-Z0-9_-]{1,64}");
    private static final Set<String> MESSAGE_TYPES = Set.of(
            "hello", "hello_ack", "heartbeat", "event",
            "capability_request", "capability_result", "shutdown", "error"
    );
    private static final Set<String> ROOT_KEYS = Set.of(
            "protocolVersion", "type", "extensionId", "requestId", "payload"
    );

    private VectorExtensionWorkerProtocol() {}

    /** Reads the exact, integer protocol version from a handshake payload. */
    public static int readHandshakeVersion(JsonObject payload) throws IOException {
        if (payload == null || !payload.keySet().equals(Set.of("protocolVersion"))
                || !payload.get("protocolVersion").isJsonPrimitive()
                || !payload.getAsJsonPrimitive("protocolVersion").isNumber()) {
            throw new IOException("Некорректная структура версии протокола worker.");
        }
        try {
            return payload.getAsJsonPrimitive("protocolVersion").getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IOException("Версия протокола worker должна быть целым числом.", exception);
        }
    }

    public static String encode(Message message) throws IOException {
        validate(message, null);
        validatePayload(message);
        JsonObject root = new JsonObject();
        root.addProperty("protocolVersion", PROTOCOL_VERSION);
        root.addProperty("type", message.type);
        root.addProperty("extensionId", message.extensionId);
        if (message.requestId == null) root.add("requestId", com.google.gson.JsonNull.INSTANCE);
        else root.addProperty("requestId", message.requestId);
        root.add("payload", message.payload.deepCopy());
        String encoded = root.toString();
        if (encoded.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new IOException("Сообщение worker превышает допустимый размер.");
        }
        return encoded;
    }

    /**
     * expectedExtensionId is supplied by the host registry, never by the worker.
     * A mismatch is rejected before the message can be routed to any capability.
     */
    public static Message decode(String encoded, String expectedExtensionId) throws IOException {
        if (expectedExtensionId == null || !ID_PATTERN.matcher(expectedExtensionId).matches()) {
            throw new IOException("Для проверки сообщения требуется доверенный ID расширения от host.");
        }
        if (encoded == null || encoded.isBlank()
                || encoded.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new IOException("Пустое или слишком большое сообщение worker.");
        }

        final JsonObject root;
        try {
            JsonReader reader = new JsonReader(new StringReader(encoded));
            reader.setLenient(false);
            JsonElement parsed = readStrictValue(reader, 0, new int[]{0});
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("После JSON-сообщения обнаружены лишние данные.");
            }
            if (parsed == null || !parsed.isJsonObject()) {
                throw new IOException("Сообщение worker должно быть JSON-объектом.");
            }
            root = parsed.getAsJsonObject();
        } catch (IOException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IOException("Некорректный JSON от worker.", exception);
        }

        if (!root.keySet().equals(ROOT_KEYS)) {
            throw new IOException("Сообщение worker содержит отсутствующие или неизвестные поля.");
        }
        if (!root.get("protocolVersion").isJsonPrimitive()
                || !root.getAsJsonPrimitive("protocolVersion").isNumber()
                || !Integer.toString(PROTOCOL_VERSION).equals(root.get("protocolVersion").getAsString())) {
            throw new IOException("Несовместимая версия протокола worker.");
        }
        if (!root.get("type").isJsonPrimitive() || !root.getAsJsonPrimitive("type").isString()
                || !root.get("extensionId").isJsonPrimitive()
                || !root.getAsJsonPrimitive("extensionId").isString()) {
            throw new IOException("Некорректные поля type или extensionId.");
        }

        String requestId = null;
        JsonElement requestElement = root.get("requestId");
        if (!requestElement.isJsonNull()) {
            if (!requestElement.isJsonPrimitive() || !requestElement.getAsJsonPrimitive().isString()) {
                throw new IOException("requestId должен быть строкой или null.");
            }
            requestId = requestElement.getAsString();
        }
        if (!root.get("payload").isJsonObject()) {
            throw new IOException("payload должен быть JSON-объектом.");
        }

        Message message = new Message(root.get("type").getAsString(),
                root.get("extensionId").getAsString(), requestId, root.getAsJsonObject("payload"));
        validate(message, expectedExtensionId);
        validatePayload(message);
        return message;
    }


    /**
     * Parses JSON while rejecting duplicate keys, excessive nesting and excessive
     * element counts. Gson's convenience parser otherwise silently keeps the last
     * value for duplicate object keys, which is ambiguous for an authorization protocol.
     */
    private static JsonElement readStrictValue(JsonReader reader, int depth, int[] elements)
            throws IOException {
        if (depth > 32 || ++elements[0] > 4096) {
            throw new IOException("JSON worker-сообщения слишком сложный.");
        }
        JsonToken token = reader.peek();
        switch (token) {
            case BEGIN_OBJECT -> {
                JsonObject object = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (object.has(name)) {
                        throw new IOException("JSON worker-сообщение содержит повторяющийся ключ.");
                    }
                    object.add(name, readStrictValue(reader, depth + 1, elements));
                }
                reader.endObject();
                return object;
            }
            case BEGIN_ARRAY -> {
                JsonArray array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) {
                    array.add(readStrictValue(reader, depth + 1, elements));
                }
                reader.endArray();
                return array;
            }
            case STRING -> {
                return new JsonPrimitive(reader.nextString());
            }
            case NUMBER -> {
                return new JsonPrimitive(new BigDecimal(reader.nextString()));
            }
            case BOOLEAN -> {
                return new JsonPrimitive(reader.nextBoolean());
            }
            case NULL -> {
                reader.nextNull();
                return com.google.gson.JsonNull.INSTANCE;
            }
            default -> throw new IOException("Недопустимый JSON-токен в worker-сообщении.");
        }
    }

    private static void validate(Message message, String expectedExtensionId) throws IOException {
        if (message == null || message.type == null || !MESSAGE_TYPES.contains(message.type)) {
            throw new IOException("Неизвестный тип сообщения worker.");
        }
        if (message.extensionId == null || !ID_PATTERN.matcher(message.extensionId).matches()) {
            throw new IOException("Некорректный ID расширения в сообщении worker.");
        }
        if (expectedExtensionId != null && !expectedExtensionId.equals(message.extensionId)) {
            throw new IOException("Worker прислал сообщение от другого extensionId.");
        }
        if (message.payload == null) throw new IOException("Отсутствует payload.");
        validateJsonTree(message.payload, 0, new int[]{0});
        boolean requiresRequestId = "capability_request".equals(message.type)
                || "capability_result".equals(message.type);
        if (requiresRequestId != (message.requestId != null)) {
            throw new IOException("Для этого типа сообщения requestId должен быть "
                    + (requiresRequestId ? "задан." : "отсутствовать."));
        }
        if (message.requestId != null && !REQUEST_ID_PATTERN.matcher(message.requestId).matches()) {
            throw new IOException("Некорректный requestId.");
        }
    }

    /**
     * Enforces the v1 message contract. Worker-originated messages are deliberately
     * narrower than host-originated messages; unknown fields are rejected rather
     * than silently ignored by future handlers.
     */
    private static void validatePayload(Message message) throws IOException {
        JsonObject payload = message.payload;
        switch (message.type) {
            case "hello", "hello_ack" -> {
                requireKeys(payload, Set.of("protocolVersion"));
                if (!isExactInteger(payload.get("protocolVersion"), PROTOCOL_VERSION)) {
                    throw new IOException("Некорректная версия протокола в handshake.");
                }
            }
            case "heartbeat", "shutdown" -> requireKeys(payload, Set.of());
            case "capability_request" -> {
                requireKeys(payload, Set.of("capability", "message"));
                requireString(payload, "capability", 1, 48);
                requireString(payload, "message", 1, 120);
            }
            case "capability_result" -> {
                if (!payload.has("allowed") || !payload.get("allowed").isJsonPrimitive()
                        || !payload.getAsJsonPrimitive("allowed").isBoolean()) {
                    throw new IOException("capability_result должен содержать allowed.");
                }
                boolean allowed = payload.get("allowed").getAsBoolean();
                requireKeys(payload, allowed ? Set.of("allowed", "capability") : Set.of("allowed", "error"));
                requireString(payload, allowed ? "capability" : "error", 1, 160);
            }
            case "event" -> {
                requireString(payload, "event", 1, 64);
                String event = payload.get("event").getAsString();
                if ("player_snapshot".equals(event)) {
                    requireKeys(payload, Set.of("event", "foodLevel", "health",
                            "lowestEquippedDurabilityPercent", "foodSaturation",
                            "experienceLevel", "airSupply", "onGround", "sprinting", "sneaking",
                            "swimming", "touchingWater", "climbing", "fallFlying", "inLava", "wet"));
                    if (!isExactIntegerInRange(payload.get("foodLevel"), 0, 20)
                            || !isNumberInRange(payload.get("health"), 0, 2048)
                            || !isExactIntegerInRange(payload.get("lowestEquippedDurabilityPercent"), -1, 100)
                            || !isNumberInRange(payload.get("foodSaturation"), -1, 20)
                            || !isExactIntegerInRange(payload.get("experienceLevel"), -1, 21_863)
                            || !isExactIntegerInRange(payload.get("airSupply"), -1, 300)
                            || !isBoolean(payload.get("onGround"))
                            || !isBoolean(payload.get("sprinting"))
                            || !isBoolean(payload.get("sneaking"))
                            || !isBoolean(payload.get("swimming"))
                            || !isBoolean(payload.get("touchingWater"))
                            || !isBoolean(payload.get("climbing"))
                            || !isBoolean(payload.get("fallFlying"))
                            || !isBoolean(payload.get("inLava"))
                            || !isBoolean(payload.get("wet"))) {
                        throw new IOException("Некорректные данные события player_snapshot.");
                    }
                } else if ("world_snapshot".equals(event)) {
                    requireKeys(payload, Set.of("event", "worldTime", "dimension", "raining", "thundering",
                            "blockBelowId", "blockLight", "skyLight", "biomeCategory", "structureCategory"));
                    requireString(payload, "dimension", 3, 128);
                    JsonElement blockIdValue = payload.get("blockBelowId");
                    if (blockIdValue == null || !blockIdValue.isJsonPrimitive()
                            || !blockIdValue.getAsJsonPrimitive().isString()) {
                        throw new IOException("Поле blockBelowId должно быть строкой.");
                    }
                    String blockBelowId = blockIdValue.getAsString();
                    boolean validBlockId = blockBelowId.isEmpty()
                            || (blockBelowId.length() <= 128
                            && blockBelowId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
                    if (!payload.get("dimension").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                            || !validBlockId
                            || !isExactIntegerInRange(payload.get("worldTime"), 0, 23_999)
                            || !isExactIntegerInRange(payload.get("blockLight"), -1, 15)
                            || !isExactIntegerInRange(payload.get("skyLight"), -1, 15)
                            || !isExactIntegerInRange(payload.get("biomeCategory"), -1, 12)
                            || !isExactIntegerInRange(payload.get("structureCategory"), -1, 16)
                            || !isBoolean(payload.get("raining"))
                            || !isBoolean(payload.get("thundering"))) {
                        throw new IOException("Некорректные данные события world_snapshot.");
                    }
                } else if ("inventory_snapshot".equals(event)) {
                    requireKeys(payload, Set.of("event", "slots", "selectedSlot"));
                    if (!isExactIntegerInRange(payload.get("selectedSlot"), 0, 8)) {
                        throw new IOException("Некорректный выбранный слот inventory_snapshot.");
                    }
                    JsonElement slotsElement = payload.get("slots");
                    if (!slotsElement.isJsonArray() || slotsElement.getAsJsonArray().size() > 41) {
                        throw new IOException("Некорректный список слотов inventory_snapshot.");
                    }
                    Set<Integer> seenSlots = new java.util.HashSet<>();
                    for (JsonElement slotElement : slotsElement.getAsJsonArray()) {
                        if (!slotElement.isJsonObject()) throw new IOException("Слот инвентаря должен быть объектом.");
                        JsonObject slot = slotElement.getAsJsonObject();
                        if (!slot.keySet().equals(Set.of("slot", "itemId", "count"))
                                || !isExactIntegerInRange(slot.get("slot"), 0, 40)
                                || !isExactIntegerInRange(slot.get("count"), 1, 99)
                                || !slot.has("itemId") || !slot.get("itemId").isJsonPrimitive()
                                || !slot.getAsJsonPrimitive("itemId").isString()) {
                            throw new IOException("Некорректные поля слота inventory_snapshot.");
                        }
                        String itemId = slot.get("itemId").getAsString();
                        int slotNumber = slot.get("slot").getAsInt();
                        if (itemId.length() < 3 || itemId.length() > 128
                                || !itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                                || !seenSlots.add(slotNumber)) {
                            throw new IOException("Некорректный ID предмета или повторяющийся слот.");
                        }
                    }
                } else if ("position_snapshot".equals(event)) {
                    requireKeys(payload, Set.of("event", "x", "y", "z"));
                    if (!isExactIntegerInRange(payload.get("x"), -30_000_000, 30_000_000)
                            || !isExactIntegerInRange(payload.get("y"), -2048, 2048)
                            || !isExactIntegerInRange(payload.get("z"), -30_000_000, 30_000_000)) {
                        throw new IOException("Некорректные координаты position_snapshot.");
                    }
                } else {
                    throw new IOException("Неизвестное событие worker.");
                }
            }
            case "error" -> {
                requireKeys(payload, Set.of("error"));
                requireString(payload, "error", 1, 160);
            }
            default -> throw new IOException("Неизвестный тип сообщения worker.");
        }
    }

    private static void requireKeys(JsonObject payload, Set<String> expected) throws IOException {
        if (!payload.keySet().equals(expected)) {
            throw new IOException("Payload содержит отсутствующие или неизвестные поля.");
        }
    }

    private static void requireString(JsonObject payload, String key, int min, int max)
            throws IOException {
        JsonElement value = payload.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IOException("Поле " + key + " должно быть строкой.");
        }
        String text = value.getAsString();
        if (text.length() < min || text.length() > max || text.isBlank()) {
            throw new IOException("Поле " + key + " имеет недопустимую длину.");
        }
    }

    private static boolean isExactInteger(JsonElement value, int expected) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
        try {
            return value.getAsBigDecimal().intValueExact() == expected;
        } catch (ArithmeticException | NumberFormatException ignored) {
            return false;
        }
    }

    private static boolean isExactIntegerInRange(JsonElement value, int min, int max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
        try {
            int number = value.getAsBigDecimal().intValueExact();
            return number >= min && number <= max;
        } catch (ArithmeticException | NumberFormatException ignored) {
            return false;
        }
    }

    private static boolean isBoolean(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
    }

    private static boolean isNumberInRange(JsonElement value, double min, double max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
        double number = value.getAsDouble();
        return Double.isFinite(number) && number >= min && number <= max;
    }

    private static void validateJsonTree(JsonElement value, int depth, int[] elements)
            throws IOException {
        if (value == null || depth > 32 || ++elements[0] > 4096) {
            throw new IOException("JSON worker-сообщения слишком сложный.");
        }
        if (value.isJsonObject()) {
            for (var entry : value.getAsJsonObject().entrySet()) {
                if (entry.getKey() == null) {
                    throw new IOException("JSON worker-сообщение содержит пустой ключ.");
                }
                validateJsonTree(entry.getValue(), depth + 1, elements);
            }
        } else if (value.isJsonArray()) {
            for (JsonElement item : value.getAsJsonArray()) {
                validateJsonTree(item, depth + 1, elements);
            }
        }
    }

    public static final class Message {
        public final String type;
        public final String extensionId;
        public final String requestId;
        public final JsonObject payload;

        public Message(String type, String extensionId, String requestId, JsonObject payload) {
            this.type = type;
            this.extensionId = extensionId;
            this.requestId = requestId;
            this.payload = payload == null ? null : payload.deepCopy();
        }
    }
}
