package dev.vector;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Versioned, bounded JSON envelope for a future out-of-process extension worker.
 *
 * This class only validates and serializes messages. It does not start a process,
 * execute extension code, grant capabilities, or trust worker-supplied permission state.
 */
public final class VectorExtensionWorkerProtocol {
    public static final int PROTOCOL_VERSION = 1;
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

    public static String encode(Message message) throws IOException {
        validate(message, null);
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
            JsonElement parsed = JsonParser.parseString(encoded);
            if (!parsed.isJsonObject()) throw new IOException("Сообщение worker должно быть JSON-объектом.");
            root = parsed.getAsJsonObject();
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
        return message;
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
