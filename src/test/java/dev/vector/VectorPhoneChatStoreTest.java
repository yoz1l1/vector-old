package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
    void newServerSessionStartsWithAnEmptyPhoneTranscript() {
        VectorPhoneChatStore.append("user", "Вопрос со старого сервера");
        VectorPhoneChatStore.append("assistant", "Ответ со старого сервера");

        VectorPhoneChatStore.beginSession();

        assertTrue(VectorPhoneChatStore.recentMessages(10).isEmpty());
    }

    @Test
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
