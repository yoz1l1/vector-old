package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameAgentDropConfirmationTest {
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
