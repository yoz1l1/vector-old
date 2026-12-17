package dev.vector;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local, bounded text history for the dedicated VECTOR phone chat. */
public final class VectorPhoneChatStore {
    private static final int MAX_MESSAGES = 200;
    private static final int MAX_MESSAGE_CHARS = 6000;
    private static final long MAX_FILE_BYTES = 2L * 1024L * 1024L;
    private static Path file;
    private static volatile List<Message> cachedMessages = List.of();

    public record Message(long timestamp, String role, String text) {}

    private VectorPhoneChatStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        Path directory = gameDirectory.resolve("vector-data").resolve("phone");
        file = directory.resolve("chat.jsonl");
        try {
            Files.createDirectories(directory);
            if (!Files.exists(file)) Files.createFile(file);
            prune();
            cachedMessages = readRecentMessages(MAX_MESSAGES);
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось инициализировать историю телефонного чата: "
                    + exception.getMessage());
        }
    }

    public static synchronized boolean append(String role, String text) {
        if (file == null || !validRole(role) || text == null || text.isBlank()) return false;
        String normalized = sanitize(text);
        if (normalized.isBlank()) return false;
        JsonObject entry = new JsonObject();
        entry.addProperty("timestamp", System.currentTimeMillis());
        entry.addProperty("role", role);
        entry.addProperty("text", normalized);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            List<Message> updated = new ArrayList<>(cachedMessages);
            updated.add(new Message(System.currentTimeMillis(), role, normalized));
            if (updated.size() > MAX_MESSAGES) {
                updated = new ArrayList<>(updated.subList(updated.size() - MAX_MESSAGES, updated.size()));
            }
            cachedMessages = List.copyOf(updated);
            prune();
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить сообщение телефонного чата: "
                    + exception.getMessage());
            return false;
        }
    }

    public static synchronized List<Message> recentMessages(int limit) {
        if (limit <= 0) return List.of();
        List<Message> snapshot = cachedMessages;
        int boundedLimit = Math.min(MAX_MESSAGES, limit);
        int start = Math.max(0, snapshot.size() - boundedLimit);
        return Collections.unmodifiableList(new ArrayList<>(snapshot.subList(start, snapshot.size())));
    }

    private static List<Message> readRecentMessages(int limit) {
        if (file == null || !Files.isRegularFile(file) || limit <= 0) return List.of();
        List<Message> messages = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                Message message = parse(line);
                if (message != null) messages.add(message);
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось прочитать историю телефонного чата: "
                    + exception.getMessage());
            return List.of();
        }
        int start = Math.max(0, messages.size() - Math.min(MAX_MESSAGES, limit));
        return List.copyOf(messages.subList(start, messages.size()));
    }

    /** Bounded textual context for the next answer; messages remain in their original order. */
    public static synchronized String buildRecentContext(int maxMessages, int maxChars) {
        List<String> lines = new ArrayList<>();
        int totalChars = 0;
        for (Message message : recentMessages(Math.max(1, Math.min(20, maxMessages)))) {
            String speaker = "user".equals(message.role()) ? "Пользователь"
                    : "assistant".equals(message.role()) ? "VECTOR" : "Системное сообщение";
            String line = speaker + ": " + message.text() + "\n";
            lines.add(line);
            totalChars += line.length();
        }
        // Keep the newest context rather than letting an old long reply crowd out recent turns.
        while (lines.size() > 1 && totalChars > maxChars) {
            totalChars -= lines.remove(0).length();
        }
        String context = String.join("", lines);
        return context.length() <= maxChars ? context : context.substring(context.length() - maxChars);
    }

    public static synchronized boolean clear() {
        if (file == null) return false;
        Path temporary = file.resolveSibling("chat.jsonl.tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temporary, "", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            moveAtomically(temporary, file);
            cachedMessages = List.of();
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось очистить историю телефонного чата: "
                    + exception.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            return false;
        }
    }

    public static synchronized Path getFile() { return file; }

    private static void prune() throws IOException {
        if (file == null || !Files.isRegularFile(file)) return;
        long size = Files.size(file);
        if (size <= MAX_FILE_BYTES && countValidMessages(file) <= MAX_MESSAGES) return;
        List<Message> messages = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                Message message = parse(line);
                if (message != null) messages.add(message);
            }
        }
        int start = messages.size();
        long retainedBytes = 0L;
        int retainedMessages = 0;
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message message = messages.get(i);
            JsonObject entry = new JsonObject();
            entry.addProperty("timestamp", message.timestamp());
            entry.addProperty("role", message.role());
            entry.addProperty("text", message.text());
            long lineBytes = (entry + System.lineSeparator()).getBytes(StandardCharsets.UTF_8).length;
            if (retainedMessages >= MAX_MESSAGES || retainedBytes + lineBytes > MAX_FILE_BYTES) break;
            retainedBytes += lineBytes;
            retainedMessages++;
            start = i;
        }
        Path temporary = file.resolveSibling("chat.jsonl.tmp");
        try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            for (int i = start; i < messages.size(); i++) {
                Message message = messages.get(i);
                JsonObject entry = new JsonObject();
                entry.addProperty("timestamp", message.timestamp());
                entry.addProperty("role", message.role());
                entry.addProperty("text", message.text());
                writer.write(entry.toString());
                writer.newLine();
            }
        }
        moveAtomically(temporary, file);
    }

    private static int countValidMessages(Path source) throws IOException {
        int count = 0;
        try (BufferedReader reader = Files.newBufferedReader(source, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (parse(line) != null) count++;
                if (count > MAX_MESSAGES) return count;
            }
        }
        return count;
    }

    private static Message parse(String line) {
        if (line == null || line.isBlank() || line.length() > MAX_MESSAGE_CHARS + 256) return null;
        try {
            JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
            if (!entry.has("timestamp") || !entry.get("timestamp").isJsonPrimitive()
                    || !entry.get("timestamp").getAsJsonPrimitive().isNumber()
                    || !entry.has("role") || !entry.get("role").isJsonPrimitive()
                    || !entry.get("role").getAsJsonPrimitive().isString()
                    || !entry.has("text") || !entry.get("text").isJsonPrimitive()
                    || !entry.get("text").getAsJsonPrimitive().isString()) return null;
            String role = entry.get("role").getAsString();
            String text = entry.get("text").getAsString();
            long timestamp = entry.get("timestamp").getAsLong();
            if (!validRole(role) || text.isBlank() || text.length() > MAX_MESSAGE_CHARS
                    || timestamp < 0L) return null;
            return new Message(timestamp, role, text);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean validRole(String role) {
        return "user".equals(role) || "assistant".equals(role) || "error".equals(role);
    }

    private static String sanitize(String value) {
        String normalized = value.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n');
        return normalized.length() > MAX_MESSAGE_CHARS
                ? normalized.substring(0, MAX_MESSAGE_CHARS) : normalized;
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
