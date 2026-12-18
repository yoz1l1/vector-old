package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorPhoneChatStoreTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStore() {
        VectorPhoneChatStore.initialize(gameDirectory);
    }

    @Test
    void keepsMessagesInMemoryForTheActiveServerSession() {
        assertTrue(VectorPhoneChatStore.append("user", "Привет, VECTOR"));
        assertTrue(VectorPhoneChatStore.append("assistant", "На связи."));

        List<VectorPhoneChatStore.Message> messages = VectorPhoneChatStore.recentMessages(10);
        assertEquals(2, messages.size());
        assertEquals("user", messages.get(0).role());
        assertEquals("Привет, VECTOR", messages.get(0).text());
        assertEquals("assistant", messages.get(1).role());
        assertEquals("На связи.", messages.get(1).text());

        // Reopening the phone within the same connection reads the same session transcript.
        assertEquals(messages, VectorPhoneChatStore.recentMessages(10));
    }

    @Test
    void newServerSessionKeepsTheExistingPhoneTranscript() {
        VectorPhoneChatStore.append("user", "Вопрос со старого сервера");
        VectorPhoneChatStore.append("assistant", "Ответ со старого сервера");

        VectorPhoneChatStore.beginSession();

        List<VectorPhoneChatStore.Message> messages = VectorPhoneChatStore.recentMessages(10);
        assertEquals(2, messages.size());
        assertEquals("Вопрос со старого сервера", messages.get(0).text());
        assertEquals("Ответ со старого сервера", messages.get(1).text());
        assertTrue(VectorPhoneChatStore.append("user", "Новый вопрос"));
        assertEquals(3, VectorPhoneChatStore.recentMessages(10).size());
    }

    @Test
    void transcriptSurvivesStoreReinitialization() {
        assertTrue(VectorPhoneChatStore.append("user", "Question saved to disk"));
        assertTrue(VectorPhoneChatStore.append("assistant", "Answer saved to disk"));

        VectorPhoneChatStore.initialize(gameDirectory);

        List<VectorPhoneChatStore.Message> messages = VectorPhoneChatStore.recentMessages(10);
        assertEquals(2, messages.size());
        assertEquals("Question saved to disk", messages.get(0).text());
        assertEquals("Answer saved to disk", messages.get(1).text());
    }

    @Test
    void oversizedUtf8TranscriptIsCompactedAndStillReadableAfterRestart() throws Exception {
        Path directory = gameDirectory.resolve("vector-data").resolve("phone");
        Files.createDirectories(directory);
        Path file = directory.resolve("chat.jsonl");
        String largeMessage = "界".repeat(6000);
        StringBuilder legacySizedLog = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            legacySizedLog.append("{\"schemaVersion\":1,\"timestamp\":").append(i)
                    .append(",\"role\":\"user\",\"text\":\"")
                    .append(largeMessage).append("\"}\n");
        }
        Files.writeString(file, legacySizedLog, StandardCharsets.UTF_8);
        assertTrue(Files.size(file) > 8L * 1024L * 1024L);

        VectorPhoneChatStore.initialize(gameDirectory);

        assertTrue(Files.size(file) <= 8L * 1024L * 1024L);
        List<VectorPhoneChatStore.Message> compacted = VectorPhoneChatStore.recentMessages(500);
        assertTrue(compacted.size() < 500);
        assertEquals(largeMessage, compacted.get(compacted.size() - 1).text());

        VectorPhoneChatStore.initialize(gameDirectory);

        assertEquals(compacted, VectorPhoneChatStore.recentMessages(500));
    }

    @Test
    void cachedTranscriptUpdatesAfterAppendAndClear() {    @Test
    void cachedTranscriptUpdatesAfterAppendAndClear() {
        assertTrue(VectorPhoneChatStore.append("user", "Cached question"));
        assertEquals("Cached question", VectorPhoneChatStore.recentMessages(1).get(0).text());
        assertTrue(VectorPhoneChatStore.clear());
        assertTrue(VectorPhoneChatStore.recentMessages(10).isEmpty());
    }

    @Test
    void rejectsUnknownRolesAndEmptyMessages() {
        assertFalse(VectorPhoneChatStore.append("system", "arbitrary role"));
        assertFalse(VectorPhoneChatStore.append("user", "   "));
        assertFalse(VectorPhoneChatStore.append("assistant", null));
        assertTrue(VectorPhoneChatStore.append("user", "valid"));
        assertEquals(1, VectorPhoneChatStore.recentMessages(10).size());
        assertEquals("valid", VectorPhoneChatStore.recentMessages(10).get(0).text());
    }

    @Test
    void historyIsBoundedToMostRecentFiveHundredMessages() {
        for (int i = 0; i < 505; i++) {
            assertTrue(VectorPhoneChatStore.append("user", "message-" + i));
        }
        List<VectorPhoneChatStore.Message> messages = VectorPhoneChatStore.recentMessages(600);
        assertEquals(500, messages.size());
        assertEquals("message-5", messages.get(0).text());
        assertEquals("message-504", messages.get(499).text());
    }

    @Test
    void migratesLegacyPersistentPhoneLogIntoSharedHistoryAndKeepsBackup() throws Exception {
        VectorMemoryStore.initialize(gameDirectory);
        Path legacyDirectory = gameDirectory.resolve("vector-data").resolve("phone");
        Files.createDirectories(legacyDirectory);
        Path legacyFile = legacyDirectory.resolve("chat.jsonl");
        Files.writeString(legacyFile,
                "{\"timestamp\":1,\"role\":\"user\",\"text\":\"Старый вопрос\"}\n"
                        + "{\"timestamp\":2,\"role\":\"assistant\",\"text\":\"Старый ответ\"}\n",
                StandardCharsets.UTF_8);

        VectorPhoneChatStore.initialize(gameDirectory);

        assertTrue(Files.isRegularFile(legacyFile));
        assertEquals(2, VectorPhoneChatStore.recentMessages(10).size());
        assertEquals("Старый вопрос", VectorPhoneChatStore.recentMessages(10).get(0).text());
        assertTrue(VectorMemoryStore.recentHistory(10).stream().anyMatch(turn ->
                "Старый вопрос".equals(turn.get("user").getAsString())
                        && "Старый ответ".equals(turn.get("assistant").getAsString())));
        try (Stream<Path> files = Files.list(legacyDirectory)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().startsWith("chat.jsonl.legacy-")));
        }
    }

    @Test
    void archivesSessionMessagesIntoDurableHistoryOnDisconnect() {
        VectorMemoryStore.initialize(gameDirectory);
        VectorPhoneChatStore.append("user", "Вопрос текущего сервера");
        VectorPhoneChatStore.append("assistant", "Ответ текущего сервера");

        VectorPhoneChatStore.archiveSession();

        assertEquals(2, VectorPhoneChatStore.recentMessages(10).size());
        assertTrue(VectorMemoryStore.recentHistory(10).stream().anyMatch(turn ->
                "Вопрос текущего сервера".equals(turn.get("user").getAsString())
                        && "Ответ текущего сервера".equals(turn.get("assistant").getAsString())));
        long archivedCount = VectorMemoryStore.recentHistory(100).stream()
                .filter(turn -> "Вопрос текущего сервера".equals(turn.get("user").getAsString())).count();
        VectorPhoneChatStore.archiveSession();
        long archivedAgain = VectorMemoryStore.recentHistory(100).stream()
                .filter(turn -> "Вопрос текущего сервера".equals(turn.get("user").getAsString())).count();
        assertEquals(archivedCount, archivedAgain);
    }

    @Test
    void invalidRowsAreBackedUpBeforeValidRowsAreCompacted() throws Exception {
        Path directory = gameDirectory.resolve("vector-data").resolve("phone");
        Files.createDirectories(directory);
        Path file = directory.resolve("chat.jsonl");
        String valid = "{\"schemaVersion\":1,\"timestamp\":1,\"role\":\"user\",\"text\":\"keep this message\"}";
        String original = valid + "\n{ this row is damaged\n";
        Files.writeString(file, original, StandardCharsets.UTF_8);

        VectorPhoneChatStore.initialize(gameDirectory);

        assertEquals("keep this message", VectorPhoneChatStore.recentMessages(10).get(0).text());
        assertFalse(Files.readString(file, StandardCharsets.UTF_8).contains("this row is damaged"));
        try (Stream<Path> files = Files.list(directory)) {
            assertTrue(files.anyMatch(candidate ->
                    candidate.getFileName().toString().startsWith("chat.jsonl.corrupt-")));
        }
    }

    @Test
    void contextKeepsChronologicalOrderAndContainsEarlierUserQuestion() {
        VectorPhoneChatStore.append("user", "Как мне быстро спустить голод?");
        VectorPhoneChatStore.append("assistant", "Можно сделать это несколькими игровыми способами.");
        VectorPhoneChatStore.append("user", "Я задал вопрос, ответь на него.");

        String context = VectorPhoneChatStore.buildRecentContext(10, 1000);

        assertTrue(context.indexOf("Как мне быстро спустить голод?")
                < context.indexOf("Можно сделать это несколькими игровыми способами."));
        assertTrue(context.indexOf("Можно сделать это несколькими игровыми способами.")
                < context.indexOf("Я задал вопрос, ответь на него."));
    }
}
