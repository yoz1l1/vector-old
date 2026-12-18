package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Local, bounded conversation archive shared by voice and phone chat.
 * The selected conversation is the single source of dialogue context for both interfaces.
 */
public final class VectorConversationStore {
    public static final int MAX_CONVERSATIONS = 20;
    public static final int MAX_MESSAGES_PER_CONVERSATION = 100;
    private static final int MAX_MESSAGE_CHARS = 3_500;
    private static final int MAX_TITLE_CHARS = 48;
    private static final long MAX_FILE_BYTES = 32L * 1024L * 1024L;

    private static final com.google.gson.Gson GSON = new com.google.gson.GsonBuilder().disableHtmlEscaping().create();
    private static Path file;
    private static List<Conversation> conversations = List.of();
    private static String activeConversationId = "";

    public record Message(long timestamp, String role, String text) {}
    public record Conversation(String id, long createdAt, long updatedAt, String title,
                               List<Message> messages) {
        public Conversation {
            messages = messages == null ? List.of() : List.copyOf(messages);
            title = title == null || title.isBlank() ? "Новый диалог" : title;
        }

        public int messageCount() { return messages.size(); }

        public String preview() {
            if (messages.isEmpty()) return "Пока нет сообщений";
            String value = messages.get(messages.size() - 1).text().replace('\n', ' ').trim();
            return value.length() <= 64 ? value : value.substring(0, 61) + "…";
        }
    }

    private VectorConversationStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        file = gameDirectory == null ? null
                : gameDirectory.resolve("vector-data").resolve("phone").resolve("conversations.json");
        conversations = List.of();
        activeConversationId = "";
        if (file == null) return;

        boolean loaded = load();
        if (!loaded || conversations.isEmpty()) {
            importLegacyHistory();
        }
        if (conversations.isEmpty()) {
            Conversation first = newConversation("Новый диалог");
            conversations = List.of(first);
            activeConversationId = first.id();
        } else if (find(activeConversationId) == null) {
            activeConversationId = newestFirst().get(0).id();
        }
        persistCurrent();
    }

    /** Returns up to the newest twenty conversations, newest activity first. */
    public static synchronized List<Conversation> recentConversations() {
        return List.copyOf(newestFirst());
    }

    public static synchronized Conversation activeConversation() {
        return find(activeConversationId);
    }

    public static synchronized String activeConversationId() {
        return activeConversationId;
    }

    public static synchronized List<Message> activeMessages() {
        Conversation active = find(activeConversationId);
        return active == null ? List.of() : active.messages();
    }

    /** Makes an existing conversation active and persists that selection across restarts. */
    public static synchronized boolean selectConversation(String id) {
        Conversation selected = find(id);
        if (selected == null) return false;
        if (id.equals(activeConversationId)) return true;
        String previous = activeConversationId;
        Conversation resumed = new Conversation(selected.id(), selected.createdAt(),
                System.currentTimeMillis(), selected.title(), selected.messages());
        List<Conversation> updated = new ArrayList<>(conversations);
        int index = indexOf(updated, id);
        updated.set(index, resumed);
        activeConversationId = id;
        if (persist(updated, id)) {
            conversations = List.copyOf(updated);
            return true;
        }
        activeConversationId = previous;
        return false;
    }

    /** Starts a new empty conversation without deleting any of the retained twenty. */
    public static synchronized Conversation createNewConversation() {
        Conversation created = newConversation("Новый диалог");
        List<Conversation> updated = new ArrayList<>(conversations);
        updated.add(created);
        updated = trimConversationList(updated);
        String previousId = activeConversationId;
        String retainedId = containsId(updated, created.id())
                ? created.id() : updated.get(updated.size() - 1).id();
        activeConversationId = retainedId;
        if (!persist(updated, retainedId)) {
            activeConversationId = previousId;
            return find(previousId);
        }
        conversations = List.copyOf(updated);
        return find(activeConversationId);
    }

    /** Appends a message to whichever conversation is currently selected. */
    public static synchronized boolean appendMessage(String role, String text) {
        return appendMessageToConversation(activeConversationId, role, text);
    }

    /** Appends to the conversation that owned a request, even if the user selected another thread meanwhile. */
    public static synchronized boolean appendMessageToConversation(String conversationId, String role, String text) {
        if (!validRole(role) || text == null || text.isBlank() || file == null) return false;
        String normalized = sanitize(text);
        if (normalized.isBlank()) return false;

        Conversation current = find(conversationId);
        if (current == null) return false;
        List<Message> messages = new ArrayList<>(current.messages());
        long now = System.currentTimeMillis();
        if (!messages.isEmpty()) {
            Message last = messages.get(messages.size() - 1);
            if (last.role().equals(role) && last.text().equals(normalized)) return true;
        }
        messages.add(new Message(now, role, normalized));
        if (messages.size() > MAX_MESSAGES_PER_CONVERSATION) {
            messages = new ArrayList<>(messages.subList(
                    messages.size() - MAX_MESSAGES_PER_CONVERSATION, messages.size()));
        }

        String title = current.title();
        if ("user".equals(role) && ("Новый диалог".equals(title) || "Импортированный диалог".equals(title))) {
            title = titleFrom(normalized);
        }
        Conversation replacement = new Conversation(current.id(), current.createdAt(), now, title, messages);
        List<Conversation> updated = new ArrayList<>(conversations);
        int index = indexOf(updated, current.id());
        if (index >= 0) updated.set(index, replacement);
        else updated.add(replacement);
        updated = trimConversationList(updated);
        if (!persist(updated, activeConversationId)) return false;
        conversations = List.copyOf(updated);
        return true;
    }

    /** Builds chronological context from only the active conversation, never other threads. */
    public static synchronized String buildActiveContext(int maxChars) {
        return buildActiveContext(maxChars, false);
    }

    /**
     * Context for a response currently being generated. A pending final user message
     * is omitted because the request itself is supplied separately by the caller.
     */
    public static synchronized String buildActiveContextForReply(int maxChars) {
        return buildActiveContext(maxChars, true);
    }

    private static String buildActiveContext(int maxChars, boolean omitPendingUserMessage) {
        if (maxChars <= 0) return "";
        Conversation current = find(activeConversationId);
        if (current == null || current.messages().isEmpty()) return "";
        List<Message> messages = current.messages();
        int end = messages.size();
        if (omitPendingUserMessage && "user".equals(messages.get(end - 1).role())) end--;
        List<String> lines = new ArrayList<>();
        String titleLine = "ТЕМА ДИАЛОГА: " + current.title() + "\n";
        lines.add(titleLine);
        int total = titleLine.length();
        for (int i = 0; i < end; i++) {
            Message message = messages.get(i);
            String speaker = "user".equals(message.role()) ? "Пользователь"
                    : "assistant".equals(message.role()) ? "VECTOR" : "Ошибка";
            String line = speaker + ": " + message.text() + "\n";
            lines.add(line);
            total += line.length();
        }
        while (lines.size() > 1 && total > maxChars) {
            total -= lines.remove(0).length();
        }
        String context = String.join("", lines);
        return context.length() <= maxChars ? context : context.substring(context.length() - maxChars);
    }

    /** Number of retained threads, for the compact phone history control. */
    public static synchronized int conversationCount() {
        return conversations.size();
    }

    private static boolean load() {
        if (!Files.isRegularFile(file)) return false;
        try {
            long size = Files.size(file);
            if (size < 1 || size > MAX_FILE_BYTES) {
                Path backup = file.resolveSibling("conversations.json.oversized-" + System.currentTimeMillis());
                try { Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING); }
                catch (IOException ignored) {}
                System.err.println("[VECTOR] Архив диалогов имеет недопустимый размер; резервная копия сохранена.");
                return false;
            }
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            activeConversationId = string(root, "activeConversationId", "");
            JsonArray rows = root.has("conversations") && root.get("conversations").isJsonArray()
                    ? root.getAsJsonArray("conversations") : new JsonArray();
            List<Conversation> loaded = new ArrayList<>();
            for (JsonElement element : rows) {
                if (!element.isJsonObject()) continue;
                Conversation conversation = parseConversation(element.getAsJsonObject());
                if (conversation != null) loaded.add(conversation);
            }
            conversations = List.copyOf(trimConversationList(loaded));
            return true;
        } catch (Exception exception) {
            Path backup = file.resolveSibling("conversations.json.corrupt-" + System.currentTimeMillis());
            try { Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING); }
            catch (IOException ignored) {}
            System.err.println("[VECTOR] Не удалось прочитать архив диалогов: " + exception.getMessage());
            return false;
        }
    }

    private static Conversation parseConversation(JsonObject row) {
        String id = string(row, "id", "");
        if (id.isBlank()) return null;
        long created = number(row, "createdAt", System.currentTimeMillis());
        long updated = number(row, "updatedAt", created);
        String title = string(row, "title", "Новый диалог");
        JsonArray messageRows = row.has("messages") && row.get("messages").isJsonArray()
                ? row.getAsJsonArray("messages") : new JsonArray();
        List<Message> messages = new ArrayList<>();
        for (JsonElement element : messageRows) {
            if (!element.isJsonObject()) continue;
            JsonObject message = element.getAsJsonObject();
            String role = string(message, "role", "");
            String text = string(message, "text", "");
            if (!validRole(role) || text.isBlank()) continue;
            messages.add(new Message(number(message, "timestamp", updated), role, sanitize(text)));
        }
        if (messages.size() > MAX_MESSAGES_PER_CONVERSATION) {
            messages = new ArrayList<>(messages.subList(messages.size() - MAX_MESSAGES_PER_CONVERSATION,
                    messages.size()));
        }
        return new Conversation(id, created, updated, title, messages);
    }

    private static void importLegacyHistory() {
        List<Conversation> imported = new ArrayList<>();
        List<VectorPhoneChatStore.Message> legacyPhone =
                VectorPhoneChatStore.recentMessages(VectorPhoneChatStore.MAX_MESSAGES);
        if (!legacyPhone.isEmpty()) {
            Conversation phone = newConversation("История телефона");
            List<Message> messages = new ArrayList<>();
            for (VectorPhoneChatStore.Message message : legacyPhone) {
                if (!validRole(message.role()) || message.text().isBlank()) continue;
                messages.add(new Message(message.timestamp(), message.role(), sanitize(message.text())));
            }
            imported.add(withMessages(phone, "История телефона", messages, System.currentTimeMillis()));
        }

        // Preserve older voice/session turns as a separate selectable archive as well.
        List<com.google.gson.JsonObject> legacyTurns = VectorMemoryStore.recentHistory(80);
        if (!legacyTurns.isEmpty()) {
            Conversation voice = newConversation("Архив прошлых разговоров");
            List<Message> messages = new ArrayList<>();
            for (com.google.gson.JsonObject turn : legacyTurns) {
                String user = turn.has("user") ? turn.get("user").getAsString() : "";
                String assistant = turn.has("assistant") ? turn.get("assistant").getAsString() : "";
                long timestamp = turn.has("timestamp") ? turn.get("timestamp").getAsLong()
                        : System.currentTimeMillis();
                if (!user.isBlank()) messages.add(new Message(timestamp, "user", sanitize(user)));
                if (!assistant.isBlank()) messages.add(new Message(timestamp, "assistant", sanitize(assistant)));
            }
            imported.add(withMessages(voice, voice.title(), messages, System.currentTimeMillis()));
        }

        conversations = List.copyOf(imported);
        if (!imported.isEmpty()) {
            Conversation latest = imported.stream()
                    .max(Comparator.comparingLong(Conversation::updatedAt)).orElse(imported.get(0));
            activeConversationId = latest.id();
        }
    }

    private static Conversation withMessages(Conversation source, String title,
                                             List<Message> messages, long updatedAt) {
        List<Message> bounded = messages.size() > MAX_MESSAGES_PER_CONVERSATION
                ? new ArrayList<>(messages.subList(messages.size() - MAX_MESSAGES_PER_CONVERSATION, messages.size()))
                : messages;
        return new Conversation(source.id(), source.createdAt(), updatedAt, title, bounded);
    }

    private static Conversation newConversation(String title) {
        long now = System.currentTimeMillis();
        return new Conversation(UUID.randomUUID().toString(), now, now, title, List.of());
    }

    private static List<Conversation> trimConversationList(List<Conversation> source) {
        List<Conversation> ordered = new ArrayList<>(source);
        ordered.sort(Comparator.comparingLong(Conversation::updatedAt));
        if (ordered.size() > MAX_CONVERSATIONS) {
            ordered = new ArrayList<>(ordered.subList(ordered.size() - MAX_CONVERSATIONS, ordered.size()));
        }
        return ordered;
    }

    private static List<Conversation> newestFirst() {
        List<Conversation> ordered = new ArrayList<>(conversations);
        ordered.sort(Comparator.comparingLong(Conversation::updatedAt).reversed());
        return ordered;
    }

    private static Conversation find(String id) {
        if (id == null || id.isBlank()) return null;
        for (Conversation conversation : conversations) {
            if (id.equals(conversation.id())) return conversation;
        }
        return null;
    }

    private static int indexOf(List<Conversation> rows, String id) {
        for (int i = 0; i < rows.size(); i++) if (id.equals(rows.get(i).id())) return i;
        return -1;
    }

    private static boolean containsId(List<Conversation> rows, String id) {
        return indexOf(rows, id) >= 0;
    }

    private static boolean persistCurrent() {
        return persist(conversations, activeConversationId);
    }

    private static boolean persist(List<Conversation> rows, String activeId) {
        if (file == null) return false;
        try {
            JsonObject root = new JsonObject();
            root.addProperty("schemaVersion", 1);
            root.addProperty("activeConversationId", activeId == null ? "" : activeId);
            JsonArray serializedRows = new JsonArray();
            for (Conversation conversation : rows) {
                JsonObject row = new JsonObject();
                row.addProperty("id", conversation.id());
                row.addProperty("createdAt", conversation.createdAt());
                row.addProperty("updatedAt", conversation.updatedAt());
                row.addProperty("title", conversation.title());
                JsonArray messages = new JsonArray();
                for (Message message : conversation.messages()) {
                    JsonObject item = new JsonObject();
                    item.addProperty("timestamp", message.timestamp());
                    item.addProperty("role", message.role());
                    item.addProperty("text", message.text());
                    messages.add(item);
                }
                row.add("messages", messages);
                serializedRows.add(row);
            }
            root.add("conversations", serializedRows);
            byte[] bytes = GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_FILE_BYTES) {
                System.err.println("[VECTOR] Архив диалогов достиг лимита размера; сообщение не сохранено.");
                return false;
            }
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить архив диалогов: " + exception.getMessage());
            return false;
        }
    }

    private static String titleFrom(String message) {
        String normalized = message.replaceAll("\\s+", " ").trim();
        return normalized.length() <= MAX_TITLE_CHARS
                ? normalized : normalized.substring(0, MAX_TITLE_CHARS - 1) + "…";
    }

    private static String sanitize(String value) {
        if (value == null) return "";
        String normalized = value.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n').trim();
        return normalized.length() <= MAX_MESSAGE_CHARS
                ? normalized : normalized.substring(0, MAX_MESSAGE_CHARS);
    }

    private static boolean validRole(String role) {
        return "user".equals(role) || "assistant".equals(role) || "error".equals(role);
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive()
                ? object.get(key).getAsString() : fallback;
    }

    private static long number(JsonObject object, String key, long fallback) {
        try { return object.has(key) ? object.get(key).getAsLong() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }
}
