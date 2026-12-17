package dev.vector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ephemeral transcript for the currently connected Minecraft session.
 * Completed turns are copied into VectorMemoryStore when the session ends;
 * the phone transcript itself is never persisted across server connections.
 */
public final class VectorPhoneChatStore {
    private static final int MAX_MESSAGES = 200;
    private static final int MAX_MESSAGE_CHARS = 6000;
    private static volatile List<Message> cachedMessages = List.of();

    public record Message(long timestamp, String role, String text) {}

    private VectorPhoneChatStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        cachedMessages = List.of();
        removeLegacyTranscript(gameDirectory);
    }

    /** Starts a clean chat for a new server or single-player connection. */
    public static synchronized void beginSession() {
        cachedMessages = List.of();
    }

    public static synchronized boolean append(String role, String text) {
        if (!validRole(role) || text == null || text.isBlank()) return false;
        String normalized = sanitize(text);
        if (normalized.isBlank()) return false;

        List<Message> updated = new ArrayList<>(cachedMessages);
        updated.add(new Message(System.currentTimeMillis(), role, normalized));
        if (updated.size() > MAX_MESSAGES) {
            updated = new ArrayList<>(updated.subList(updated.size() - MAX_MESSAGES, updated.size()));
        }
        cachedMessages = List.copyOf(updated);
        return true;
    }

    public static synchronized List<Message> recentMessages(int limit) {
        if (limit <= 0) return List.of();
        List<Message> snapshot = cachedMessages;
        int boundedLimit = Math.min(MAX_MESSAGES, limit);
        int start = Math.max(0, snapshot.size() - boundedLimit);
        return Collections.unmodifiableList(new ArrayList<>(snapshot.subList(start, snapshot.size())));
    }

    /** Builds a bounded, chronological context from the active server-session chat only. */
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

    /** Clears only the active phone transcript; archived history is left untouched. */
    public static synchronized boolean clear() {
        cachedMessages = List.of();
        return true;
    }

    /**
     * Archives this session's user/assistant pairs to the shared dialogue history,
     * then drops the transient transcript. An interrupted final question is retained
     * with an explicit marker instead of being silently lost.
     */
    public static void archiveSession() {
        List<Message> snapshot;
        synchronized (VectorPhoneChatStore.class) {
            snapshot = cachedMessages;
            cachedMessages = List.of();
        }

        String pendingUser = null;
        for (Message message : snapshot) {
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

    private static void removeLegacyTranscript(Path gameDirectory) {
        if (gameDirectory == null) return;
        Path legacyFile = gameDirectory.resolve("vector-data").resolve("phone").resolve("chat.jsonl");
        try {
            Files.deleteIfExists(legacyFile);
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось удалить старую постоянную копию чата телефона: "
                    + exception.getMessage());
        }
    }
}
