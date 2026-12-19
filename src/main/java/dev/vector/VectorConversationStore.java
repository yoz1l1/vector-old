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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Local, bounded conversation archive shared by voice and phone chat.
 * The selected conversation is the single source of dialogue context for both interfaces.
 */
public final class VectorConversationStore {
    public static final int MAX_CONVERSATIONS = 20;
    public static final int MAX_MESSAGES_PER_CONVERSATION = 100;
    private static final int MAX_MESSAGE_CHARS = 6_000;
    private static final int MAX_TITLE_CHARS = 48;
    private static final long MAX_FILE_BYTES = 32L * 1024L * 1024L;

    private static final com.google.gson.Gson GSON = new com.google.gson.GsonBuilder().disableHtmlEscaping().create();
    private static Path file;
    private static List<Conversation> conversations = List.of();
    private static String activeConversationId = "";

    public record Message(long timestamp, String role, String text) {}
    public record HistoryHit(long timestamp, String user, String assistant, int matchScore,
                             String conversationId, String conversationTitle) {}
    public record Conversation(String id, long createdAt, long updatedAt, String title,
                               List<Message> messages) {
        public Conversation {
            messages = messages == null ? List.of() : List.copyOf(messages);
            title = sanitizeTitle(title);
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
        // Older versions kept voice turns only in the global memory journal.
        // Import those turns as a separately selectable thread even when a phone
        // conversations file already exists; the title guard makes this one-time.
        importLegacyVoiceArchiveIfNeeded();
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
        // Selecting a thread is not new activity: do not reorder the archive.
        activeConversationId = id;
        if (persistCurrent()) return true;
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
        // Identical consecutive messages are still distinct user turns. Completion
        // callbacks are guarded by request IDs, so the store must not silently dedupe them.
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
    /** Searches all retained phone conversations by normalized Russian terms, newest/best first. */
    public static synchronized List<HistoryHit> searchHistory(String query, int limit) {
        return searchHistoryInternal(query, limit, null, null, null);
    }

    private static List<HistoryHit> searchHistoryInternal(String query, int limit,
                                                           String excludedConversationId,
                                                           String pendingConversationId,
                                                           String pendingUserText) {
        if (query == null || query.isBlank() || limit <= 0) return List.of();
        Set<String> terms = new HashSet<>();
        for (String token : query.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}_]+")) {
            String normalized = VectorMemoryStore.normalizeHistoryTerm(token);
            if (normalized.length() >= 3 && terms.size() < 32) terms.add(normalized);
        }
        terms.removeAll(Set.of("помн", "пожалуйст", "мен", "теб", "когд", "мал", "мне",
                "чтоб", "просил", "сказ", "сдел", "ответ", "вектор", "попросил"));
        if (terms.isEmpty()) return List.of();

        List<HistoryHit> matches = new ArrayList<>();
        for (Conversation conversation : newestFirst()) {
            if (excludedConversationId != null && excludedConversationId.equals(conversation.id())) continue;
            String pendingUser = "";
            long pendingTimestamp = 0L;
            for (Message message : conversation.messages()) {
                if ("user".equals(message.role())) {
                    // A second user message before an assistant reply closes the previous pair.
                    if (!pendingUser.isBlank()
                            && !(conversation.id().equals(pendingConversationId)
                            && pendingUser.equals(pendingUserText))) {
                        addHistoryHit(matches, terms, pendingTimestamp, pendingUser, "",
                                conversation.id(), conversation.title());
                    }
                    pendingUser = message.text();
                    pendingTimestamp = message.timestamp();
                } else if ("assistant".equals(message.role()) && !pendingUser.isBlank()) {
                    addHistoryHit(matches, terms, pendingTimestamp, pendingUser, message.text(),
                            conversation.id(), conversation.title());
                    pendingUser = "";
                    pendingTimestamp = 0L;
                }
            }
            if (!pendingUser.isBlank()
                    && !(conversation.id().equals(pendingConversationId)
                    && pendingUser.equals(pendingUserText))) {
                addHistoryHit(matches, terms, pendingTimestamp, pendingUser, "",
                        conversation.id(), conversation.title());
            }
        }
        matches.sort(Comparator.comparingInt(HistoryHit::matchScore).reversed()
                .thenComparing(Comparator.comparingLong(HistoryHit::timestamp).reversed()));
        return List.copyOf(matches.subList(0, Math.min(Math.min(limit, 12), matches.size())));
    }

    /**
     * Searches past turns but excludes the selected thread's last unanswered
     * user message. The phone writes the current prompt before local recall runs,
     * so without this guard the new question could be mistaken for an old memory.
     */
    public static synchronized List<HistoryHit> searchHistoryWithoutCurrentPendingMessage(
            String query, int limit) {
        if (limit <= 0) return List.of();
        List<Message> active = activeMessages();
        String pendingText = null;
        String pendingConversationId = null;
        if (!active.isEmpty()) {
            Message last = active.get(active.size() - 1);
            if ("user".equals(last.role())) {
                pendingText = last.text();
                pendingConversationId = activeConversationId;
            }
        }
        return searchHistoryInternal(query, limit, null, pendingConversationId, pendingText);
    }

    private static void addHistoryHit(List<HistoryHit> matches, Set<String> terms,
                                      long timestamp, String user, String assistant,
                                      String conversationId, String conversationTitle) {
        Set<String> contentTerms = new HashSet<>();
        String combined = (user == null ? "" : user) + " " + (assistant == null ? "" : assistant);
        for (String token : combined.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}_]+")) {
            String normalized = VectorMemoryStore.normalizeHistoryTerm(token);
            if (!normalized.isEmpty()) contentTerms.add(normalized);
        }
        int score = 0;
        for (String term : terms) if (contentTerms.contains(term)) score++;
        if (score > 0) matches.add(new HistoryHit(timestamp,
                user == null ? "" : user, assistant == null ? "" : assistant, score,
                conversationId == null ? "" : conversationId,
                conversationTitle == null ? "Без названия" : conversationTitle));
    }

    /**
     * Builds a compact index of every retained thread except the selected one.
     * Each row includes the thread title and its latest completed exchange.
     */
    public static synchronized String buildArchiveOverview(int maxChars) {
        if (maxChars <= 0) return "";
        StringBuilder out = new StringBuilder("АРХИВ ДРУГИХ ДИАЛОГОВ (каждый пункт — отдельный чат):\n");
        for (Conversation conversation : newestFirst()) {
            if (conversation.id().equals(activeConversationId) || conversation.messages().isEmpty()) continue;
            String user = "";
            String assistant = "";
            List<Message> messages = conversation.messages();
            int latestAssistantIndex = -1;
            for (int i = messages.size() - 1; i >= 0; i--) {
                if ("assistant".equals(messages.get(i).role())) {
                    assistant = messages.get(i).text();
                    latestAssistantIndex = i;
                    break;
                }
            }
            if (latestAssistantIndex >= 0) {
                for (int i = latestAssistantIndex - 1; i >= 0; i--) {
                    if ("user".equals(messages.get(i).role())) {
                        user = messages.get(i).text();
                        break;
                    }
                }
            } else {
                // A chat may contain an unanswered request; do not pair it with an older reply.
                for (int i = messages.size() - 1; i >= 0; i--) {
                    if ("user".equals(messages.get(i).role())) {
                        user = messages.get(i).text();
                        break;
                    }
                }
            }
            String row = "• «" + shortText(conversation.title(), 32) + "» ("
                    + conversation.messageCount() + "): " + shortText(user, 40)
                    + " → " + shortText(assistant, 28) + "\n";
            if (out.length() + row.length() > maxChars) {
                int remaining = maxChars - out.length();
                if (remaining > 24) out.append(row, 0, Math.min(remaining, row.length()));
                break;
            }
            out.append(row);
        }
        return out.length() <= maxChars ? out.toString() : out.substring(0, maxChars);
    }

    /**
     * Searches every retained conversation and returns matching exchanges with
     * their originating chat title. The active thread is omitted because callers
     * already supply its chronological transcript separately.
     */
    public static synchronized String buildRelevantHistoryContext(String query, int maxChars, int limit) {
        if (maxChars <= 0) return "";
        StringBuilder out = new StringBuilder();
        for (HistoryHit hit : searchHistoryInternal(query, limit,
                activeConversationId, null, null)) {
            String row = "Чат «" + hit.conversationTitle() + "»:\n"
                    + "Пользователь: " + shortText(hit.user(), 420) + "\n"
                    + "VECTOR: " + shortText(hit.assistant(), 420) + "\n";
            if (out.length() + row.length() > maxChars) {
                int remaining = maxChars - out.length();
                if (remaining > 24) out.append(row, 0, Math.min(remaining, row.length()));
                break;
            }
            out.append(row);
        }
        return out.toString();
    }

    private static String shortText(String value, int maximum) {
        String clean = value == null ? "" : value.replaceAll("\\s+", " ").trim();
        if (clean.length() <= maximum) return clean;
        return clean.substring(0, Math.max(0, maximum - 1)) + "…";
    }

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
        if (current == null) return "";

        String titleLine = "ТЕМА ДИАЛОГА: " + current.title() + "\n";
        if (titleLine.length() >= maxChars) return titleLine.substring(0, maxChars);

        List<Message> messages = current.messages();
        int end = messages.size();
        if (omitPendingUserMessage && end > 0 && "user".equals(messages.get(end - 1).role())) end--;

        // Keep a contiguous suffix of complete turns, newest first while budgeting,
        // then reverse it. Never chop the title or start the prompt mid-sentence.
        int remaining = maxChars - titleLine.length();
        List<String> recentLines = new ArrayList<>();
        for (int i = end - 1; i >= 0 && remaining > 0; i--) {
            Message message = messages.get(i);
            String speaker = "user".equals(message.role()) ? "Пользователь"
                    : "assistant".equals(message.role()) ? "VECTOR" : "Ошибка";
            String prefix = speaker + ": ";
            String line = prefix + message.text() + "\n";
            if (line.length() <= remaining) {
                recentLines.add(line);
                remaining -= line.length();
                continue;
            }

            // If the newest retained message alone exceeds the budget, keep its tail
            // with an explicit ellipsis rather than returning a broken speaker label.
            if (recentLines.isEmpty() && remaining > prefix.length() + 1) {
                int availableText = remaining - prefix.length() - 1;
                String value = message.text();
                if (value.length() > availableText) {
                    value = "…" + value.substring(value.length() - availableText + 1);
                }
                recentLines.add(prefix + value + "\n");
            }
            break;
        }
        java.util.Collections.reverse(recentLines);
        StringBuilder context = new StringBuilder(titleLine);
        for (String line : recentLines) context.append(line);
        return context.toString();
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
            Set<String> seenIds = new HashSet<>();
            for (JsonElement element : rows) {
                if (!element.isJsonObject()) continue;
                Conversation conversation = parseConversation(element.getAsJsonObject());
                if (conversation != null && seenIds.add(conversation.id())) loaded.add(conversation);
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
        String id = string(row, "id", "").trim();
        if (id.isBlank()) return null;
        long created = number(row, "createdAt", System.currentTimeMillis());
        long updated = number(row, "updatedAt", created);
        String title = sanitizeTitle(string(row, "title", "Новый диалог"));
        JsonArray messageRows = row.has("messages") && row.get("messages").isJsonArray()
                ? row.getAsJsonArray("messages") : new JsonArray();
        List<Message> messages = new ArrayList<>();
        for (JsonElement element : messageRows) {
            if (!element.isJsonObject()) continue;
            JsonObject message = element.getAsJsonObject();
            String role = string(message, "role", "");
            String text = sanitize(string(message, "text", ""));
            if (!validRole(role) || text.isBlank()) continue;
            messages.add(new Message(number(message, "timestamp", updated), role, text));
        }
        if (messages.size() > MAX_MESSAGES_PER_CONVERSATION) {
            messages = new ArrayList<>(messages.subList(messages.size() - MAX_MESSAGES_PER_CONVERSATION,
                    messages.size()));
        }
        return new Conversation(id, created, updated, title, messages);
    }

    private static void importLegacyVoiceArchiveIfNeeded() {
        if (conversations.stream().anyMatch(row -> "Архив прошлых разговоров".equals(row.title()))) return;
        List<com.google.gson.JsonObject> legacyTurns = VectorMemoryStore.recentHistory(80);
        if (legacyTurns.isEmpty()) return;

        Conversation voice = newConversation("Архив прошлых разговоров");
        List<Message> messages = new ArrayList<>();
        for (com.google.gson.JsonObject turn : legacyTurns) {
            String user = string(turn, "user", "");
            String assistant = string(turn, "assistant", "");
            long timestamp = number(turn, "timestamp", System.currentTimeMillis());
            if (!user.isBlank()) messages.add(new Message(timestamp, "user", sanitize(user)));
            if (!assistant.isBlank()) messages.add(new Message(timestamp, "assistant", sanitize(assistant)));
        }
        if (messages.isEmpty()) return;

        List<Conversation> updated = new ArrayList<>(conversations);
        updated.add(withMessages(voice, voice.title(), messages, System.currentTimeMillis()));
        updated.sort(Comparator.comparingLong(Conversation::updatedAt));
        while (updated.size() > MAX_CONVERSATIONS) {
            // A one-time migration must not evict the thread the player currently has open.
            int removeIndex = !updated.isEmpty()
                    && updated.get(0).id().equals(activeConversationId) ? 1 : 0;
            updated.remove(removeIndex);
        }
        if (persist(updated, activeConversationId)) conversations = List.copyOf(updated);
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
                String user = string(turn, "user", "");
                String assistant = string(turn, "assistant", "");
                long timestamp = number(turn, "timestamp", System.currentTimeMillis());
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
        return sanitizeTitle(message);
    }

    private static String sanitizeTitle(String value) {
        String normalized = value == null ? "" : value.replaceAll("\\s+", " ").trim();
        if (normalized.isBlank()) return "Новый диалог";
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
