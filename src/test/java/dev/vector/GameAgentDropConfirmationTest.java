package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameAgentDropConfirmationTest {
    @Test
    void deterministicPhoneCommandsRecognizeOptimizationFollowupsAndNamedDrops() {
        assertTrue(GameAgent.isPerformanceOptimizationRequest("Оптимизируй мои настройки игры ты"));
        assertTrue(GameAgent.shouldRouteFromPhone("Оптимизируй мои настройки игры ты"));
        assertTrue(GameAgent.isSettingsChangeRecallRequest("Что именно ты изменил?"));
        assertTrue(GameAgent.shouldRouteFromPhone("Что именно ты изменил?"));

        GameAgent.ParsedDropRequest numbered = GameAgent.parseDirectDropRequest(
                "Выкинь 5 алмазов из инвентаря");
        assertNotNull(numbered);
        assertEquals("алмазов", numbered.itemName);
        assertEquals(5, numbered.count);
        assertFalse(numbered.wholeStack);

        GameAgent.ParsedDropRequest stack = GameAgent.parseDirectDropRequest(
                "Скинь весь стак камня");
        assertNotNull(stack);
        assertEquals("камня", stack.itemName);
        assertTrue(stack.wholeStack);

        GameAgent.ParsedDropRequest wordCount = GameAgent.parseDirectDropRequest(
                "Выброси три золотых яблока");
        assertNotNull(wordCount);
        assertEquals(3, wordCount.count);
        assertEquals("золотых яблока", wordCount.itemName);

        assertNull(GameAgent.parseDirectDropRequest("Скинь ссылку на сервер"));
    }

    @Test
    void recognizesExplicitPositiveAndNegativeDropReplies() {
        assertTrue(GameAgent.isDropConfirmationReply("да"));
        assertTrue(GameAgent.isDropConfirmationReply("подтверждаю"));
        assertTrue(GameAgent.isDropConfirmationReply("нет"));
        assertTrue(GameAgent.isDropConfirmationReply("не надо"));
    }

    @Test
    void doesNotTreatAnUnrelatedMessageAsDropConfirmation() {
        assertFalse(GameAgent.isDropConfirmationReply("как дела?"));
        assertFalse(GameAgent.isDropConfirmationReply("помнишь мою просьбу?"));
    }

    @Test
    void routesSupportedPhoneInventorySettingsAndPlayerRequestsToTheExecutor() {
        GameAgent.onSessionEnded();
        assertTrue(GameAgent.shouldRouteFromPhone("Выкинь 5 алмазов"));
        assertTrue(GameAgent.shouldRouteFromPhone("Скинь весь стак камня"));
        assertTrue(GameAgent.shouldRouteFromPhone("Выброси предмет из инвентаря"));
        assertTrue(GameAgent.shouldRouteFromPhone("Поменяй графику на быструю"));
        assertTrue(GameAgent.shouldRouteFromPhone("Включи автопоедание"));
        assertTrue(GameAgent.shouldRouteFromPhone("Сколько у меня здоровья?"));
        assertFalse(GameAgent.shouldRouteFromPhone("Напоминай мне, когда здоровье будет низким"));
        assertFalse(GameAgent.shouldRouteFromPhone("Расскажи про скин персонажа"));
        assertFalse(GameAgent.shouldRouteFromPhone("Привет, как дела?"));
        assertEquals("", VectorPlayerAssist.classifyRequest(
                "Помнишь, я просил оповещать меня, когда здоровье станет низким?"));
        assertEquals("health", VectorPlayerAssist.classifyRequest("Сколько у меня здоровья?"));
    }
}
