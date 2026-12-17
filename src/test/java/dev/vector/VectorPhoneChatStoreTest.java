package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
    void storesAndReloadsOnlyBoundedTextMessages() {
        assertTrue(VectorPhoneChatStore.append("user", "Привет, VECTOR"));
        assertTrue(VectorPhoneChatStore.append("assistant", "На связи."));
        assertTrue(VectorPhoneChatStore.append("error", "Ошибка сети."));

        List<VectorPhoneChatStore.Message> messages = VectorPhoneChatStore.recentMessages(10);
        assertEquals(3, messages.size());
        assertEquals("user", messages.get(0).role());
        assertEquals("Привет, VECTOR", messages.get(0).text());
        assertEquals("assistant", messages.get(1).role());
        assertEquals("error", messages.get(2).role());

        VectorPhoneChatStore.initialize(gameDirectory);
        assertEquals(3, VectorPhoneChatStore.recentMessages(10).size());
    }

    @Test
    void cachedTranscriptUpdatesAfterAppendAndClear() {
        assertTrue(VectorPhoneChatStore.append("user", "Cached question"));
        assertEquals("Cached question", VectorPhoneChatStore.recentMessages(1).get(0).text());
        assertTrue(VectorPhoneChatStore.clear());
        assertTrue(VectorPhoneChatStore.recentMessages(10).isEmpty());
    }

    @Test
    void rejectsUnknownRolesAndEmptyMessagesAndIgnoresMalformedLines() throws Exception {
        Path file = VectorPhoneChatStore.getFile();
        Files.writeString(file, "not-json\n"
                + "{\"timestamp\":1,\"role\":\"admin\",\"text\":\"bad role\"}\n",
                StandardCharsets.UTF_8);

        assertFalse(VectorPhoneChatStore.append("system", "arbitrary role"));
        assertFalse(VectorPhoneChatStore.append("user", "   "));
        assertTrue(VectorPhoneChatStore.append("user", "valid"));
        assertEquals(1, VectorPhoneChatStore.recentMessages(10).size());
        assertEquals("valid", VectorPhoneChatStore.recentMessages(10).get(0).text());
    }

    @Test
    void historyIsBoundedToMostRecentTwoHundredMessages() {
        for (int i = 0; i < 205; i++) {
            assertTrue(VectorPhoneChatStore.append("user", "message-" + i));
        }
        List<VectorPhoneChatStore.Message> messages = VectorPhoneChatStore.recentMessages(300);
        assertEquals(200, messages.size());
        assertEquals("message-5", messages.get(0).text());
        assertEquals("message-204", messages.get(199).text());
    }

    @Test
    void contextKeepsChronologicalOrderAndClearRemovesHistory() {
        VectorPhoneChatStore.append("user", "Первый вопрос");
        VectorPhoneChatStore.append("assistant", "Первый ответ");
        VectorPhoneChatStore.append("user", "Второй вопрос");
        String context = VectorPhoneChatStore.buildRecentContext(10, 1000);

        assertTrue(context.indexOf("Первый вопрос") < context.indexOf("Первый ответ"));
        assertTrue(context.indexOf("Первый ответ") < context.indexOf("Второй вопрос"));
        assertTrue(VectorPhoneChatStore.clear());
        assertTrue(VectorPhoneChatStore.recentMessages(10).isEmpty());
    }
}
