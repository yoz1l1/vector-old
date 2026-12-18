package dev.vector;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Durable phone transcript. Messages remain visible across server changes and
 * game restarts; disconnect only archives newly completed turns to shared history.
 */
public final class VectorPhoneChatStore {
    static final int MAX_MESSAGES = 500;
    private static final int MAX_MESSAGE_CHARS = 6000;
    private static final long MAX_TRANSCRIPT_BYTES = 8L * 1024L * 1024L;
    /** Permit bounded recovery/compaction of logs written by earlier versions. */
    private static final long MAX_TRANSCRIPT_READ_BYTES = 32L * 1024L * 1024L;
    private static volatile List<Message> cachedMessages = List.of();
    private static Path transcriptFile;
    /** Prevent appends from replacing a transcript that was too large to inspect safely. */
    private static boolean transcriptLoadBlocked;
    /** Number of retained messages already considered part of an archived session. */
    private static int archivedMessageCount;

    public record Message(long timestamp, String role, String text) {}

    private VectorPhoneChatStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        cachedMessages = List.of();
        archivedMessageCount = 0;
        transcriptLoadBlocked = false;
        transcriptFile = gameDirectory == null ? null
                : gameDirectory.resolve("vector-data").resolve("phone").resolve("chat.jsonl");
        loadTranscript();
        // Existing transcript entries belong to earlier sessions and must not be
        // copied into shared history again merely because the game was restarted.
        archivedMessageCount = cachedMessages.size();
    }

    /** Starts a new server session without clearing the phone's visible transcript. */
    public static synchronized void beginSession() {
        archivedMessageCount = cachedMessages.size();
    }

    public static synchronized boolean append(String role, String text) {
        if (!validRole(role) || text == null || text.isBlank()) return false;
        String normalized = sanitize(text);
        if (normalized.isBlank()) return false;

        if (transcriptLoadBlocked) {
            System.err.println("[VECTOR] Запись телефонного чата остановлена: существующий журнал слишком велик для безопасного чтения. Очисти журнал вручную.");
            return false;
        }

        List<Message> updated = new ArrayList<>(cachedMessages);
        updated.add(new Message(System.currentTimeMillis(), role, normalized));
        if (updated.size() > MAX_MESSAGES) {
            updated = new ArrayList<>(updated.subList(updated.size() - MAX_MESSAGES, updated.size()));
        }
        List<Message> snapshot = trimToStorageLimit(updated);
        int removed = Math.max(0, cachedMessages.size() + 1 - snapshot.size());
        try {
            persistMessages(snapshot);
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить сообщение телефонного чата: "
                    + exception.getMessage());
            return false;
        }
        cachedMessages = snapshot;
        archivedMessageCount = Math.max(0, archivedMessageCount - removed);
        return true;
    }

    public static synchronized List<Message> recentMessages(int limit) {
        if (limit <= 0) return List.of();
        List<Message> snapshot = cachedMessages;
        int boundedLimit = Math.min(MAX_MESSAGES, limit);
        int start = Math.max(0, snapshot.size() - boundedLimit);
        return Collections.unmodifiableList(new ArrayList<>(snapshot.subList(start, snapshot.size())));
    }

    /** Builds a bounded, chronological context from the retained phone transcript. */
    public static synchronized String buildRecentContext(int maxMessages, int maxChars) {
        if (maxChars <= 0) return "";
        List<String> lines = new ArrayList<>();
        int totalChars = 0;
        for (Message message : recentMessages(Math.max(1, Math.min(MAX_MESSAGES, maxMessages)))) {
            String speaker = "user".equals(message.role()) ? "Пользователь"
                    : "assistant".equals(message.role()) ? "VECTOR" : "Системное сообщение";
            String line = speaker + ": " + message.text() + "\n";
            lines.add(line);
            totalChars += line.length();
        }
        while (lines.size() > 1 && totalChars > maxChars) {
            totalChars -= lines.remove(0).length();
        }
        String context = String.join("", lines);
        return context.length() <= maxChars ? context : context.substring(context.length() - maxChars);
    }

    /** Clears the phone transcript on disk and in memory; shared history is untouched. */
    public static synchronized boolean clear() {
        try {
            persistMessages(List.of());
            cachedMessages = List.of();
            archivedMessageCount = 0;
            transcriptLoadBlocked = false;
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось очистить телефонный чат: " + exception.getMessage());
            return false;
        }
    }

    /**
     * Archives only messages added since the last session boundary. The phone log
     * itself is intentionally retained, so closing a world or restarting Minecraft
     * never makes the conversation disappear from the handset.
     */
    public static synchronized void archiveSession() {
        int start = Math.min(archivedMessageCount, cachedMessages.size());
        List<Message> newMessages = new ArrayList<>(cachedMessages.subList(start, cachedMessages.size()));
        archivedMessageCount = cachedMessages.size();

        String pendingUser = null;
        for (Message message : newMessages) {
            if ("user".equals(message.role())) {
                if (pendingUser != null) {
                    VectorMemoryStore.recordTurn(pendingUser,
                            "Сессия завершилась до получения ответа на этот запрос.");
                }
                pendingUser = message.text();
            } else if (("assistant".equals(message.role()) || "error".equals(message.role()))
                    && pendingUser != null) {
                VectorMemoryStore.recordTurn(pendingUser, message.text());
                pendingUser = null;
            }
        }
        if (pendingUser != null) {
            VectorMemoryStore.recordTurn(pendingUser,
                    "Сессия завершилась до получения ответа на этот запрос.");
        }
    }

    static boolean isValidRole(String role) {
        return validRole(role);
    }

    private static boolean validRole(String role) {
        return "user".equals(role) || "assistant".equals(role) || "error".equals(role);
    }

    private static String sanitize(String value) {
        String normalized = value.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n');
        return normalized.length() > MAX_MESSAGE_CHARS
                ? normalized.substring(0, MAX_MESSAGE_CHARS) : normalized;
    }

    private static void loadTranscript() {
        Path file = transcriptFile;
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            long diskBytes = Files.size(file);
            if (diskBytes > MAX_TRANSCRIPT_READ_BYTES) {
                transcriptLoadBlocked = true;
                System.err.println("[VECTOR] История телефона превышает 32 МиБ; файл оставлен без изменений, запись заблокирована до ручной очистки.");
                return;
            }
            List<Message> loaded = new ArrayList<>();
            List<Message> legacyMessages = new ArrayList<>();
            boolean containsLegacyRows = false;
            boolean containsInvalidRows = false;
            try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) continue;
                    Message message = parseMessage(line);
                    if (message == null) {
                        containsInvalidRows = true;
                        continue;
                    }
                    loaded.add(message);
                    if (!hasCurrentSchema(line)) {
                        containsLegacyRows = true;
                        legacyMessages.add(message);
                    }
                }
            }
            if (loaded.size() > MAX_MESSAGES) {
                loaded = new ArrayList<>(loaded.subList(loaded.size() - MAX_MESSAGES, loaded.size()));
            }
            List<Message> bounded = trimToStorageLimit(loaded);
            boolean compacted = bounded.size() != loaded.size() || diskBytes > MAX_TRANSCRIPT_BYTES;
            cachedMessages = bounded;
            if (containsLegacyRows || containsInvalidRows) {
                // Keep a forensic copy before normalizing legacy or damaged rows.
                String suffix = containsLegacyRows ? "legacy-" : "corrupt-";
                Path backup = file.resolveSibling("chat.jsonl." + suffix + System.currentTimeMillis());
                Files.copy(file, backup, StandardCopyOption.COPY_ATTRIBUTES);
                persistMessages(cachedMessages);
                if (containsLegacyRows) archiveLegacyMessages(legacyMessages);
                System.out.println(containsLegacyRows
                        ? "[VECTOR] Старая история телефона перенесена и сохранена в телефоне."
                        : "[VECTOR] Повреждённые строки истории телефона пропущены; исходный журнал сохранён в резервной копии.");
            } else if (compacted || loaded.size() >= MAX_MESSAGES) {
                // Compact oversized historical logs while retaining the newest messages.
                persistMessages(cachedMessages);
            }
        } catch (IOException | RuntimeException exception) {
            if (file != null && Files.exists(file)) transcriptLoadBlocked = true;
            System.err.println("[VECTOR] Не удалось безопасно загрузить историю телефона; запись заблокирована, исходный файл сохранён: "
                    + exception.getMessage());
        }
    }

    private static boolean hasCurrentSchema(String line) {
        try {
            JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
            return entry.has("schemaVersion") && entry.get("schemaVersion").isJsonPrimitive()
                    && entry.get("schemaVersion").getAsInt() == 1;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** Keeps the newest contiguous suffix that fits both history bounds. */
    static List<Message> trimToStorageLimit(List<Message> messages) {
        List<Message> newestFirst = new ArrayList<>();
        long bytes = 0L;
        for (int i = messages.size() - 1; i >= 0; i--) {
            long lineBytes = serializeMessage(messages.get(i)).getBytes(StandardCharsets.UTF_8).length + 1L;
            if (bytes + lineBytes > MAX_TRANSCRIPT_BYTES) break;
            newestFirst.add(messages.get(i));
            bytes += lineBytes;
            if (newestFirst.size() >= MAX_MESSAGES) break;
        }
        Collections.reverse(newestFirst);
        return List.copyOf(newestFirst);
    }

    static long serializedBytes(List<Message> messages) {
        long bytes = 0L;
        for (Message message : messages) {
            bytes += serializeMessage(message).getBytes(StandardCharsets.UTF_8).length + 1L;
        }
        return bytes;
    }

    private static String serializeMessage(Message message) {
        JsonObject entry = new JsonObject();
        entry.addProperty("schemaVersion", 1);
        entry.addProperty("timestamp", message.timestamp());
        entry.addProperty("role", message.role());
        entry.addProperty("text", message.text());
        return entry.toString();
    }

    private static void persistMessages(List<Message> messages) throws IOException {
        Path file = transcriptFile;
        if (file == null) throw new IOException("Каталог игры ещё не инициализирован.");
        if (serializedBytes(messages) > MAX_TRANSCRIPT_BYTES) {
            throw new IOException("Телефонный журнал превышает лимит 8 МиБ.");
        }
        Files.createDirectories(file.getParent());
        StringBuilder content = new StringBuilder();
        for (Message message : messages) {
            content.append(serializeMessage(message)).append('\n');
        }
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void archiveLegacyMessages(List<Message> legacyMessages) {
        String pendingUser = null;
        for (Message message : legacyMessages) {
            if ("user".equals(message.role())) {
                if (pendingUser != null) {
                    VectorMemoryStore.recordTurn(pendingUser,
                            "Диалог телефона был обновлён до новой версии до получения ответа.");
                }
                pendingUser = message.text();
            } else if (("assistant".equals(message.role()) || "error".equals(message.role()))
                    && pendingUser != null) {
                VectorMemoryStore.recordTurn(pendingUser, message.text());
                pendingUser = null;
            }
        }
        if (pendingUser != null) {
            VectorMemoryStore.recordTurn(pendingUser,
                    "Диалог телефона был обновлён до новой версии до получения ответа.");
        }
    }

    private static Message parseMessage(String line) {
        if (line == null || line.isBlank() || line.length() > MAX_MESSAGE_CHARS + 256) return null;
        try {
            JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
            String role = entry.has("role") && entry.get("role").isJsonPrimitive()
                    ? entry.get("role").getAsString() : "";
            String text = entry.has("text") && entry.get("text").isJsonPrimitive()
                    ? entry.get("text").getAsString() : "";
            long timestamp = entry.has("timestamp") && entry.get("timestamp").isJsonPrimitive()
                    ? entry.get("timestamp").getAsLong() : System.currentTimeMillis();
            if (!validRole(role) || text.isBlank() || timestamp < 0L) return null;
            return new Message(timestamp, role, sanitize(text));
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
