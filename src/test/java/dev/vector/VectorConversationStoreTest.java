package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorConversationStoreTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorMemoryStore.initialize(gameDirectory);
        VectorPhoneChatStore.initialize(gameDirectory);
        VectorConversationStore.initialize(gameDirectory);
    }

    @Test
    void searchesPhoneArchiveAcrossConversationsWithRussianInflections() {
        VectorConversationStore.appendMessage("user", "Напоминай мне, если здоровье станет низким.");
        VectorConversationStore.appendMessage("assistant", "Хорошо, предупрежу о низком здоровье.");
        VectorConversationStore.createNewConversation();
        VectorConversationStore.appendMessage("user", "Как настроить звук?");
        VectorConversationStore.appendMessage("assistant", "Открой вкладку звуков.");

        List<VectorConversationStore.HistoryHit> hits = VectorConversationStore.searchHistory(
                "помнишь, я просил оповещать меня когда у меня мало здоровья?", 3);

        assertEquals(1, hits.size());
        assertEquals(2, hits.get(0).matchScore());
        assertTrue(hits.get(0).user().contains("здоровье"));
    }

    @Test
    void archiveOverviewAndRelevantMemoryKeepTheirOriginatingChat() {
        VectorConversationStore.appendMessage("user", "Напоминай мне, если здоровье станет низким.");
        VectorConversationStore.appendMessage("assistant", "Хорошо, предупрежу о низком здоровье.");
        VectorConversationStore.Conversation first = VectorConversationStore.activeConversation();

        VectorConversationStore.createNewConversation();
        VectorConversationStore.appendMessage("user", "Как настроить звук?");
        VectorConversationStore.appendMessage("assistant", "Открой вкладку звуков.");
        for (int i = 0; i < 8; i++) {
            VectorConversationStore.appendMessage("user", "Покажи текущее здоровье " + i);
            VectorConversationStore.appendMessage("assistant", "Здоровье проверено " + i);
        }

        String overview = VectorConversationStore.buildArchiveOverview(4000);
        String relevant = VectorConversationStore.buildRelevantHistoryContext(
                "помнишь, я просил оповещать меня когда у меня мало здоровья?", 4000, 3);

        assertTrue(overview.contains("Напоминай мне, если здоровье"));
        assertTrue(relevant.contains(first.title()));
        assertTrue(relevant.contains("Напоминай мне"));
        assertTrue(relevant.contains("Хорошо, предупрежу"));
    }

    @Test
    void migratesLegacyVoiceTurnsEvenWhenPhoneConversationsAlreadyExist() {
        VectorConversationStore.appendMessage("user", "Сообщение в существующем чате телефона");
        VectorConversationStore.appendMessage("assistant", "Ответ в чате телефона.");
        VectorMemoryStore.recordTurn("Старый голосовой запрос: поменяй громкость.", 
                "Громкость изменена на 40 процентов.");

        VectorConversationStore.initialize(gameDirectory);

        assertTrue(VectorConversationStore.recentConversations().stream()
                .anyMatch(row -> row.title().equals("Архив прошлых разговоров")));
        String archive = VectorConversationStore.buildArchiveOverview(4000);
        assertTrue(archive.contains("Архив прошлых разговоров"));
        assertTrue(VectorConversationStore.buildRelevantHistoryContext(
                "громкость", 4000, 5).contains("Громкость изменена"));
    }

    @Test
    void archiveSummaryDoesNotPairAnUnansweredRequestWithAnOlderReply() {
        VectorConversationStore.appendMessage("user", "Первый запрос о настройках");
        VectorConversationStore.appendMessage("assistant", "Ответ о настройках.");
        VectorConversationStore.appendMessage("user", "Незавершённый новый вопрос");
        VectorConversationStore.createNewConversation();

        String overview = VectorConversationStore.buildArchiveOverview(4000);

        assertTrue(overview.contains("Первый запрос о настройках"));
        assertTrue(overview.contains("Ответ о настройках."));
        assertFalse(overview.contains("Незавершённый новый вопрос"));
    }

    @Test
    void localRecallSearchSkipsTheCurrentUnansweredPhonePrompt() {
        String previousRequest = "Напоминай мне, когда здоровье станет низким.";
        VectorConversationStore.appendMessage("user", previousRequest);
        VectorConversationStore.appendMessage("assistant", "Хорошо, предупрежу о низком здоровье.");
        String previousConversationId = VectorConversationStore.activeConversationId();

        VectorConversationStore.createNewConversation();
        VectorConversationStore.appendMessage("user", previousRequest);

        List<VectorConversationStore.HistoryHit> hits =
                VectorConversationStore.searchHistoryWithoutCurrentPendingMessage(previousRequest, 3);

        assertEquals(1, hits.size());
        assertEquals(previousConversationId, hits.get(0).conversationId());
        assertEquals("Хорошо, предупрежу о низком здоровье.", hits.get(0).assistant());
    }

    @Test
    void createsAndPersistsOneConversationSharedByPhoneAndVoice() {
        assertTrue(VectorConversationStore.appendMessage("user", "Как работает история?"));
        assertTrue(VectorConversationStore.appendMessage("assistant", "Она сохраняется локально."));
        String id = VectorConversationStore.activeConversationId();

        VectorConversationStore.initialize(gameDirectory);

        assertEquals(id, VectorConversationStore.activeConversationId());
        List<VectorConversationStore.Message> messages = VectorConversationStore.activeMessages();
        assertEquals(2, messages.size());
        assertEquals("Как работает история?", messages.get(0).text());
        assertEquals("Она сохраняется локально.", messages.get(1).text());
    }

    @Test
    void switchingConversationsChangesTheOnlyContextUsedForReplies() {
        assertTrue(VectorConversationStore.appendMessage("user", "Тема первого разговора"));
        assertTrue(VectorConversationStore.appendMessage("assistant", "Ответ по первой теме."));
        String firstId = VectorConversationStore.activeConversationId();

        VectorConversationStore.Conversation second = VectorConversationStore.createNewConversation();
        assertNotNull(second);
        assertTrue(VectorConversationStore.appendMessage("user", "Совсем другая тема"));
        assertTrue(VectorConversationStore.appendMessage("assistant", "Ответ по второй теме."));

        assertTrue(VectorConversationStore.selectConversation(firstId));
        String context = VectorConversationStore.buildActiveContext(4000);
        assertTrue(context.contains("Тема первого разговора"));
        assertTrue(context.contains("Ответ по первой теме."));
        assertFalse(context.contains("Совсем другая тема"));
        assertFalse(context.contains("Ответ по второй теме."));
    }

    @Test
    void lateReplyIsSavedToItsOriginatingThreadAfterTheUserSwitchesAway() {
        VectorConversationStore.appendMessage("user", "Первый разговор");
        String firstId = VectorConversationStore.activeConversationId();

        VectorConversationStore.Conversation second = VectorConversationStore.createNewConversation();
        assertNotNull(second);
        String secondId = second.id();
        VectorConversationStore.appendMessage("user", "Второй разговор");

        assertTrue(VectorConversationStore.appendMessageToConversation(firstId, "assistant",
                "Ответ на первый разговор."));
        assertEquals(secondId, VectorConversationStore.activeConversationId());

        assertTrue(VectorConversationStore.selectConversation(firstId));
        assertTrue(VectorConversationStore.buildActiveContext(4000).contains("Ответ на первый разговор."));
        assertFalse(VectorConversationStore.buildActiveContext(4000).contains("Второй разговор"));
    }

    @Test
    void pendingPhoneMessageIsNotDuplicatedInVoiceReplyContext() {
        VectorConversationStore.appendMessage("user", "Первый вопрос");
        VectorConversationStore.appendMessage("assistant", "Первый ответ");
        VectorConversationStore.appendMessage("user", "Вопрос, на который сейчас нужен ответ");

        String normalContext = VectorConversationStore.buildActiveContext(4000);
        String replyContext = VectorConversationStore.buildActiveContextForReply(4000);

        assertTrue(normalContext.contains("Вопрос, на который сейчас нужен ответ"));
        assertFalse(replyContext.contains("Вопрос, на который сейчас нужен ответ"));
        assertTrue(replyContext.contains("Первый ответ"));
    }

    @Test
    void retainsOnlyTheNewestTwentyConversationsAndKeepsTheSelectionAfterRestart() throws Exception {
        for (int i = 0; i < 21; i++) {
            VectorConversationStore.createNewConversation();
            assertTrue(VectorConversationStore.appendMessage("user", "Вопрос " + i));
            assertTrue(VectorConversationStore.appendMessage("assistant", "Ответ " + i));
            Thread.sleep(2L);
        }

        List<VectorConversationStore.Conversation> rows = VectorConversationStore.recentConversations();
        assertEquals(20, rows.size());
        assertTrue(rows.stream().noneMatch(row -> row.title().equals("Вопрос 0")));
        assertTrue(rows.stream().anyMatch(row -> row.title().equals("Вопрос 20")));
        String activeId = VectorConversationStore.activeConversationId();

        VectorConversationStore.initialize(gameDirectory);

        assertEquals(20, VectorConversationStore.recentConversations().size());
        assertEquals(activeId, VectorConversationStore.activeConversationId());
        assertEquals("Вопрос 20", VectorConversationStore.activeConversation().title());
    }

    @Test
    void messageHistoryIsChronologicalAndTitleComesFromFirstUserMessage() {
        VectorConversationStore.appendMessage("user", "Обсуждаем настройки телефона");
        VectorConversationStore.appendMessage("assistant", "Продолжим.");
        VectorConversationStore.appendMessage("user", "А голос тоже?");

        VectorConversationStore.Conversation active = VectorConversationStore.activeConversation();
        assertEquals("Обсуждаем настройки телефона", active.title());
        assertEquals(3, active.messageCount());
        assertTrue(VectorConversationStore.buildActiveContext(4000)
                .indexOf("Обсуждаем настройки телефона")
                < VectorConversationStore.buildActiveContext(4000).indexOf("Продолжим."));
    }

    @Test
    void importedPhoneTranscriptBecomesOneSelectableConversation() {
        assertTrue(VectorPhoneChatStore.append("user", "Старый вопрос из телефона"));
        assertTrue(VectorPhoneChatStore.append("assistant", "Старый ответ из телефона"));

        // Simulate the first start after upgrading, before a conversation archive exists.
        try {
            java.nio.file.Files.deleteIfExists(gameDirectory.resolve("vector-data")
                    .resolve("phone").resolve("conversations.json"));
        } catch (java.io.IOException exception) {
            fail(exception);
        }
        VectorConversationStore.initialize(gameDirectory);

        assertTrue(VectorConversationStore.buildActiveContext(4000).contains("Старый вопрос из телефона"));
        assertTrue(VectorConversationStore.buildActiveContext(4000).contains("Старый ответ из телефона"));
    }

    @Test
    void identicalConsecutiveMessagesAreNotSilentlyDeduplicated() {
        assertTrue(VectorConversationStore.appendMessage("user", "Повтори это"));
        assertTrue(VectorConversationStore.appendMessage("user", "Повтори это"));

        assertEquals(2, VectorConversationStore.activeMessages().size());
    }

    @Test
    void selectingAnOlderConversationDoesNotMakeItLookRecentlyActive() throws Exception {
        VectorConversationStore.appendMessage("user", "Первый разговор");
        String firstId = VectorConversationStore.activeConversationId();
        Thread.sleep(3L);

        VectorConversationStore.createNewConversation();
        VectorConversationStore.appendMessage("user", "Второй разговор");
        String secondId = VectorConversationStore.activeConversationId();

        assertEquals(secondId, VectorConversationStore.recentConversations().get(0).id());
        assertTrue(VectorConversationStore.selectConversation(firstId));

        assertEquals(firstId, VectorConversationStore.activeConversationId());
        assertEquals(secondId, VectorConversationStore.recentConversations().get(0).id());
    }

    @Test
    void boundedContextKeepsTheTopicAndNeverStartsInsideAnOldMessage() {
        VectorConversationStore.appendMessage("user", "Короткая тема");
        VectorConversationStore.appendMessage("assistant", "Очень длинный ответ. ".repeat(40));

        String context = VectorConversationStore.buildActiveContext(90);

        assertTrue(context.startsWith("ТЕМА ДИАЛОГА: Короткая тема"));
        assertTrue(context.contains("VECTOR: …"));
        assertEquals(10, context.charAt(context.length() - 1));
        assertTrue(context.length() <= 90);
    }

}
