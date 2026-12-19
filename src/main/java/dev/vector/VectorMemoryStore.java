package dev.vector;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.io.RandomAccessFile;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;

/**
 * Disk-backed text memory for VECTOR. Raw microphone audio and generated WAV
 * files are deliberately never accepted or persisted by this class.
 */
public final class VectorMemoryStore {
    private static Path root;
    private static Path historyFile;
    private static Path memoriesFile;
    private static final int MAX_TEXT_CHARS = 7_000;
    private static final int MAX_CATEGORY_CHARS = 128;
    private static final int MAX_RECORD_BYTES = 64 * 1024;
    private static final int MAX_RECORD_CHARS = 16_000;
    private static final int MAX_HISTORY_TURNS = 100;
    private static final long MAX_HISTORY_TAIL_BYTES = 8L * 1024 * 1024;

    private VectorMemoryStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        root = gameDirectory.resolve("vector-data").resolve("memory");
        historyFile = root.resolve("history.jsonl");
        memoriesFile = root.resolve("memories.jsonl");
        try {
            Files.createDirectories(root);
            if (!Files.exists(historyFile)) Files.createFile(historyFile);
            if (!Files.exists(memoriesFile)) Files.createFile(memoriesFile);
            pruneHistory();
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось инициализировать локальную память: " + exception.getMessage());
        }
    }

    public static synchronized void recordTurn(String userText, String assistantText) {
        if (!isInitialized() || userText == null || userText.isBlank()) return;
        JsonObject entry = new JsonObject();
        entry.addProperty("timestamp", System.currentTimeMillis());
        entry.addProperty("user", limitText(userText, MAX_TEXT_CHARS));
        entry.addProperty("assistant", limitText(assistantText, MAX_TEXT_CHARS));
        if (append(historyFile, entry)) pruneHistory();
    }

    /**
     * Adds a durable text fact. Pinned memories are never automatically
     * removed. When the configured memory budget is exhausted, new facts are
     * rejected instead of silently deleting existing memories.
     */
    public static synchronized boolean addMemory(String category, String content,
                                                  int importance, boolean pinned) {
        if (!isInitialized() || content == null || content.isBlank()) return false;
        String normalized = limitText(content.trim(), MAX_TEXT_CHARS);
        try {
            // Exclude an interrupted final JSONL fragment from the memory budget.
            if (!repairTrailingPartialLine(memoriesFile)) return false;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось проверить конец файла памяти: " + exception.getMessage());
            return false;
        }
        if (containsDuplicate(normalized)) return true;

        JsonObject entry = new JsonObject();
        entry.addProperty("timestamp", System.currentTimeMillis());
        entry.addProperty("category", limitText(
                category == null || category.isBlank() ? "general" : category.trim(), MAX_CATEGORY_CHARS));
        entry.addProperty("content", limitText(normalized, MAX_TEXT_CHARS));
        entry.addProperty("importance", Math.max(1, Math.min(5, importance)));
        entry.addProperty("pinned", pinned);

        long current = fileSize(memoriesFile);
        long addition = (entry.toString() + System.lineSeparator()).getBytes(StandardCharsets.UTF_8).length;
        long maximum = Math.max(1L, VectorConfig.memoryMaxBytes);
        if (addition > MAX_RECORD_BYTES || current > maximum || addition > maximum - current) {
            System.err.println("[VECTOR] Долговременная память достигла лимита; запись не добавлена.");
            return false;
        }
        return append(memoriesFile, entry);
    }

    /**
     * Explicitly removes a saved fact by exact normalized content. Pinned facts
     * are protected from automatic eviction, not from an explicit user request.
     * The original file is replaced only after the filtered temporary file is complete.
     */
    public static synchronized boolean removeMemory(String content) {
        if (!isInitialized() || content == null || content.isBlank()) return false;
        String target = normalizeMemoryContent(content);
        Path temporary = memoriesFile.resolveSibling("memories.tmp");
        boolean removed = false;
        try (BufferedReader reader = Files.newBufferedReader(memoriesFile, StandardCharsets.UTF_8);
             BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8,
                     StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            String line;
            while ((line = readBoundedLine(reader)) != null) {
                // Refuse to replace the source if any record cannot be preserved.
                // Skipping a damaged line here would turn a user-requested deletion
                // into permanent loss of unrelated memory data.
                if (line.isEmpty()) continue;
                if ("\\0".equals(line) || !isValidJsonObject(line)) {
                    throw new IOException("Файл памяти содержит повреждённую или слишком большую запись");
                }
                JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
                String saved = entry.has("content") && entry.get("content").isJsonPrimitive()
                        && entry.get("content").getAsJsonPrimitive().isString()
                        ? entry.get("content").getAsString() : "";
                if (!removed && target.equals(normalizeMemoryContent(saved))) {
                    removed = true;
                    continue;
                }
                writer.write(line);
                writer.newLine();
            }
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось удалить запись памяти: " + exception.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            return false;
        }
        if (!removed) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            return false;
        }
        try {
            forceFile(temporary);
            try {
                Files.move(temporary, memoriesFile, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, memoriesFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось завершить удаление записи памяти: " + exception.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            return false;
        }
    }

    private static String normalizeMemoryContent(String content) {
        return content.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /** Returns the newest text turns, oldest first, reading only the file tail. */
    public static synchronized List<JsonObject> recentHistory(int maxTurns) {
        List<JsonObject> result = new ArrayList<>();
        if (!isInitialized() || maxTurns <= 0) return result;
        int boundedTurns = Math.min(maxTurns, MAX_HISTORY_TURNS);
        try (RandomAccessFile file = new RandomAccessFile(historyFile.toFile(), "r")) {
            long fileLength = file.length();
            long minimumPosition = Math.max(0L, fileLength - MAX_HISTORY_TAIL_BYTES);
            // Read the bounded tail, not merely the last N physical lines: malformed
            // records must not hide earlier valid turns from the conversation context.
            long position = minimumPosition;
            long tailLength = fileLength - position;
            if (tailLength <= 0 || tailLength > MAX_HISTORY_TAIL_BYTES) return result;
            byte[] tail = new byte[(int) tailLength];
            file.seek(position);
            file.readFully(tail);
            String text = new String(tail, StandardCharsets.UTF_8);
            if (position > 0) {
                int firstLineBreak = text.indexOf('\n');
                if (firstLineBreak >= 0) text = text.substring(firstLineBreak + 1);
            }
            String[] lines = text.split("\\R");
            List<JsonObject> newestFirst = new ArrayList<>(boundedTurns);
            for (int i = lines.length - 1; i >= 0 && newestFirst.size() < boundedTurns; i--) {
                if (lines[i].isBlank()) continue;
                try {
                    JsonObject entry = JsonParser.parseString(lines[i]).getAsJsonObject();
                    // A syntactically valid JSON line can still have an invalid history schema.
                    // Skip it and continue looking for the newest valid dialogue records.
                    if (stringProperty(entry, "user") == null
                            || stringProperty(entry, "assistant") == null) continue;
                    newestFirst.add(entry);
                } catch (Exception ignored) {}
            }
            for (int i = newestFirst.size() - 1; i >= 0; i--) {
                result.add(newestFirst.get(i));
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось прочитать историю: " + exception.getMessage());
        }
        return result;
    }

    /** Finds relevant previous voice/session turns so the phone can answer memory questions precisely. */
    public static synchronized List<JsonObject> searchHistory(String query, int limit) {
        List<JsonObject> matches = new ArrayList<>();
        if (!isInitialized() || query == null || query.isBlank() || limit <= 0) return matches;
        java.util.Set<String> terms = new java.util.LinkedHashSet<>();
        for (String token : limitText(query, 4096).toLowerCase(Locale.ROOT)
                .split("[^\\p{L}\\p{N}_]+")) {
            String term = normalizeHistoryTerm(token);
            if (term.length() >= 4 && terms.size() < 32) terms.add(term);
        }
        terms.removeAll(java.util.Set.of("помн", "пожалуйст", "мен", "теб", "когд", "мал", "мне",
                "чтоб", "просил", "сказ", "сдел", "ответ", "вектор", "попросил"));
        if (terms.isEmpty()) return matches;
        int boundedLimit = Math.min(limit, 12);
        PriorityQueue<JsonObject> best = new PriorityQueue<>(boundedLimit,
                Comparator.comparingInt(item -> numericIntProperty(item, "_matchScore", 0)));
        for (JsonObject entry : recentHistory(MAX_HISTORY_TURNS)) {
            String user = stringProperty(entry, "user");
            String assistant = stringProperty(entry, "assistant");
            String text = ((user == null ? "" : user) + " " + (assistant == null ? "" : assistant))
                    .toLowerCase(Locale.ROOT);
            java.util.Set<String> contentTerms = new java.util.HashSet<>();
            for (String token : text.split("[^\\p{L}\\p{N}_]+")) {
                String normalized = normalizeHistoryTerm(token);
                if (normalized.length() >= 3) contentTerms.add(normalized);
            }
            int score = 0;
            for (String term : terms) if (contentTerms.contains(term)) score++;
            if (score > 0) {
                JsonObject copy = entry.deepCopy();
                copy.addProperty("_matchScore", score);
                if (best.size() < boundedLimit) best.add(copy);
                else if (score > numericIntProperty(best.peek(), "_matchScore", 0)) {
                    best.poll();
                    best.add(copy);
                }
            }
        }
        matches.addAll(best);
        matches.sort(Comparator
                .comparingInt((JsonObject item) -> numericIntProperty(item, "_matchScore", 0)).reversed()
                .thenComparing(Comparator.comparingLong(
                        (JsonObject item) -> numericLongProperty(item, "timestamp", 0L)).reversed()));
        return matches;
    }

    /** Light stemming for common Russian inflections; exact-token semantics are retained after stemming. */
    static String normalizeHistoryTerm(String token) {
        if (token == null || token.isBlank()) return "";
        String value = token.toLowerCase(Locale.ROOT);
        if (value.startsWith("здоров")) return "health";
        if (value.startsWith("оповещ") || value.startsWith("напомин")
                || value.startsWith("предупреж") || value.startsWith("предупред")
                || value.startsWith("уведом") || value.startsWith("сообщ")) return "notify";
        String[] suffixes = {
                "иями", "ями", "ами", "иями", "ого", "ему", "ыми", "ими",
                "ать", "ять", "ить", "еть", "уть", "ыть", "ишь", "ешь", "уют", "ай", "яй", "уй",
                "ала", "яла", "али", "яли", "ает", "яет", "ают", "яют",
                "ая", "яя", "ое", "ее", "ые", "ие", "ый", "ий", "ой", "ей",
                "ого", "ему", "ому", "ых", "их", "ам", "ям", "ом", "ем", "ах", "ях",
                "ов", "ев", "ей", "ью", "ия", "ья", "ье", "ь", "а", "я", "ы", "и", "е", "о", "у", "ю"
        };
        String stem = value;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String suffix : suffixes) {
                if (stem.length() >= suffix.length() + 3 && stem.endsWith(suffix)) {
                    stem = stem.substring(0, stem.length() - suffix.length());
                    changed = true;
                    break;
                }
            }
        }
        return stem;
    }

    /** Returns the newest saved facts, newest first, with bounded result memory. */
    public static synchronized List<JsonObject> recentMemories(int limit) {
        List<JsonObject> result = new ArrayList<>();
        if (!isInitialized() || limit <= 0) return result;
        int boundedLimit = Math.min(limit, 100);
        Comparator<JsonObject> oldestFirst = Comparator.comparingLong(
                item -> numericLongProperty(item, "timestamp", 0L));
        PriorityQueue<JsonObject> newest = new PriorityQueue<>(boundedLimit, oldestFirst);
        try (BufferedReader reader = Files.newBufferedReader(memoriesFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = readBoundedLine(reader)) != null) {
                try {
                    if (line.isBlank() || "\\0".equals(line)) continue;
                    JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
                    if (stringProperty(entry, "content") == null) continue;
                    if (newest.size() < boundedLimit) newest.add(entry);
                    else if (oldestFirst.compare(entry, newest.peek()) > 0) {
                        newest.poll();
                        newest.add(entry);
                    }
                } catch (Exception ignored) {}
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось прочитать список памяти: " + exception.getMessage());
        }
        result.addAll(newest);
        result.sort(oldestFirst.reversed());
        return result;
    }

    /** Finds relevant memory entries using lightweight keyword matching. */
    public static synchronized List<JsonObject> searchMemories(String query, int limit) {
        List<JsonObject> matches = new ArrayList<>();
        if (!isInitialized() || query == null || query.isBlank() || limit <= 0) return matches;
        // Distinct terms prevent repeated query words from inflating relevance.
        // Exact token matching also avoids substring false positives (for example,
        // "cat" matching "catalog"). Limit term count to bound per-record work.
        java.util.Set<String> terms = new java.util.LinkedHashSet<>();
        for (String term : limitText(query, 4096).toLowerCase(Locale.ROOT)
                .split("[^\\p{L}\\p{N}_]+")) {
            String normalized = normalizeHistoryTerm(term);
            if (normalized.codePointCount(0, normalized.length()) >= 3 && terms.size() < 32) terms.add(normalized);
        }
        if (terms.isEmpty()) return matches;

        // Keep only the best N results while scanning. This bounds temporary
        // memory usage even when the durable memory file grows large.
        int boundedLimit = Math.min(limit, 100);
        PriorityQueue<JsonObject> best = new PriorityQueue<>(boundedLimit, MEMORY_ORDER.reversed());
        try (BufferedReader reader = Files.newBufferedReader(memoriesFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = readBoundedLine(reader)) != null) {
                try {
                    if (line.isBlank() || "\\0".equals(line)) continue;
                    JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
                    String savedContent = stringProperty(entry, "content");
                    if (savedContent == null) continue;
                    java.util.Set<String> contentTerms = new java.util.HashSet<>();
                    for (String token : savedContent.toLowerCase(Locale.ROOT)
                            .split("[^\\p{L}\\p{N}_]+")) {
                        String normalized = normalizeHistoryTerm(token);
                        if (!normalized.isEmpty()) contentTerms.add(normalized);
                    }
                    int score = 0;
                    for (String term : terms) {
                        if (contentTerms.contains(term)) score++;
                    }
                    if (score > 0) {
                        entry.addProperty("_matchScore", score);
                        retainBestMatch(best, entry, boundedLimit);
                    }
                } catch (Exception ignored) {}
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось прочитать долговременную память: " + exception.getMessage());
        }
        matches.addAll(best);
        matches.sort(MEMORY_ORDER);
        return matches;
    }

    private static final Comparator<JsonObject> MEMORY_ORDER = Comparator
            .comparingInt((JsonObject item) -> numericIntProperty(item, "_matchScore", 0)).reversed()
            .thenComparing(Comparator.comparingInt(
                    (JsonObject item) -> numericIntProperty(item, "importance", 1)).reversed())
            .thenComparing(Comparator.comparingLong(
                    (JsonObject item) -> numericLongProperty(item, "timestamp", 0L)).reversed());

    private static String stringProperty(JsonObject entry, String key) {
        if (entry == null || !entry.has(key) || !entry.get(key).isJsonPrimitive()
                || !entry.get(key).getAsJsonPrimitive().isString()) return null;
        return entry.get(key).getAsString();
    }

    private static int numericIntProperty(JsonObject entry, String key, int fallback) {
        if (entry == null || !entry.has(key) || !entry.get(key).isJsonPrimitive()
                || !entry.get(key).getAsJsonPrimitive().isNumber()) return fallback;
        try { return entry.get(key).getAsInt(); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static long numericLongProperty(JsonObject entry, String key, long fallback) {
        if (entry == null || !entry.has(key) || !entry.get(key).isJsonPrimitive()
                || !entry.get(key).getAsJsonPrimitive().isNumber()) return fallback;
        try { return entry.get(key).getAsLong(); }
        catch (RuntimeException ignored) { return fallback; }
    }

    static void retainBestMatch(PriorityQueue<JsonObject> best, JsonObject candidate, int limit) {
        int boundedLimit = Math.min(limit, 100);
        if (boundedLimit <= 0) return;
        if (best.size() < boundedLimit) {
            best.add(candidate);
        } else if (MEMORY_ORDER.compare(candidate, best.peek()) < 0) {
            best.poll();
            best.add(candidate);
        }
    }

    public static Path getRoot() { return root; }

    private static boolean containsDuplicate(String content) {
        String normalized = normalizeMemoryContent(content);
        try (BufferedReader reader = Files.newBufferedReader(memoriesFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = readBoundedLine(reader)) != null) {
                try {
                    if (line.isBlank() || "\\0".equals(line)) continue;
                    JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
                    String savedContent = stringProperty(entry, "content");
                    if (savedContent != null && normalized.equals(normalizeMemoryContent(savedContent))) {
                        return true;
                    }
                } catch (Exception ignored) {}
            }
        } catch (IOException ignored) {}
        return false;
    }

    private static boolean append(Path file, JsonObject value) {
        String serialized = value.toString();
        if (serialized.getBytes(StandardCharsets.UTF_8).length > MAX_RECORD_BYTES) {
            System.err.println("[VECTOR] Запись локальной памяти превышает допустимый размер.");
            return false;
        }
        try {
            Files.createDirectories(file.getParent());
            if (!repairTrailingPartialLine(file)) return false;
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.APPEND);
                 BufferedWriter writer = new BufferedWriter(Channels.newWriter(
                         channel, StandardCharsets.UTF_8.newEncoder(), -1))) {
                writer.write(serialized);
                writer.newLine();
                writer.flush();
                channel.force(true);
            }
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить локальные данные: " + exception.getMessage());
            return false;
        }
    }

    private static boolean repairTrailingPartialLine(Path file) throws IOException {
        try (RandomAccessFile access = new RandomAccessFile(file.toFile(), "rw")) {
            long length = access.length();
            if (length == 0) return true;
            access.seek(length - 1);
            if (access.read() == '\n') return true;
            long position = length - 1;
            while (position >= 0) {
                access.seek(position);
                if (access.read() == '\n') {
                    access.setLength(position + 1);
                    return true;
                }
                position--;
            }
            access.setLength(0);
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось восстановить конец файла памяти: " + exception.getMessage());
            return false;
        }
    }

    static String readBoundedLine(BufferedReader reader) throws IOException {
        StringBuilder line = new StringBuilder();
        boolean oversized = false;
        int value;
        while ((value = reader.read()) != -1) {
            if (value == '\n') break;
            if (value == '\r') continue;
            if (line.length() < MAX_RECORD_CHARS) line.append((char) value);
            else oversized = true;
        }
        if (value == -1 && line.length() == 0 && !oversized) return null;
        return oversized ? "\\0" : line.toString();
    }

    private static String limitText(String value, int maxCodePoints) {
        if (value == null || value.isEmpty()) return "";
        String trimmed = value.trim();
        int count = trimmed.codePointCount(0, trimmed.length());
        if (count <= maxCodePoints) return trimmed;
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, maxCodePoints));
    }

    private static void pruneHistory() {
        if (!isInitialized()) return;
        long max = Math.max(1L, VectorConfig.historyMaxBytes);
        long size = fileSize(historyFile);
        if (size <= max) return;

        Path temporary = historyFile.resolveSibling("history.tmp");
        long target = (long) (max * 0.85);
        long bytesToSkip = Math.max(0L, size - target);
        long skipped = 0L;
        boolean writing = false;
        try (BufferedReader reader = Files.newBufferedReader(historyFile, StandardCharsets.UTF_8);
             BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8,
                     StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            String line;
            while ((line = readBoundedLine(reader)) != null) {
                // Compaction must not silently discard records it cannot parse.
                if (line.isEmpty()) continue;
                if ("\\0".equals(line) || !isValidJsonObject(line)) {
                    throw new IOException("История содержит повреждённую или слишком большую запись");
                }
                long lineBytes = (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8).length;
                if (!writing && skipped < bytesToSkip) {
                    skipped += lineBytes;
                    continue;
                }
                writing = true;
                writer.write(line);
                writer.newLine();
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сжать историю: " + exception.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            return;
        }
        try {
            forceFile(temporary);
            try {
                Files.move(temporary, historyFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, historyFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось обновить историю после сжатия: " + exception.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
        }
    }

    /** Flushes completed replacement-file contents before swapping it into place. */
    private static void forceFile(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static boolean isValidJsonObject(String line) {
        try {
            return JsonParser.parseString(line).isJsonObject();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static long fileSize(Path file) {
        try { return Files.exists(file) ? Files.size(file) : 0L; }
        catch (IOException ignored) { return 0L; }
    }

    private static boolean isInitialized() {
        return root != null && historyFile != null && memoriesFile != null;
    }
}
