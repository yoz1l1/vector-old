package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorSessionContextTest {
    @BeforeEach
    void clearSession() {
        VectorSessionContext.beginSession();
    }

    @Test
    void remembersOrderedTurnsDuringTheActiveSession() {
        VectorSessionContext.recordTurn("Первый вопрос", "Первый ответ");
        VectorSessionContext.recordTurn("Второй вопрос", "Второй ответ");

        String context = VectorSessionContext.buildRecentContext(8, 2000);

        assertTrue(context.indexOf("Первый вопрос") < context.indexOf("Первый ответ"));
        assertTrue(context.indexOf("Первый ответ") < context.indexOf("Второй вопрос"));
        assertTrue(context.contains("Второй ответ"));
    }

    @Test
    void onlyTheNewestThirtyTwoTurnsRemainInTheTransientContext() {
        for (int i = 0; i < 40; i++) {
            VectorSessionContext.recordTurn("Вопрос " + i, "Ответ " + i);
        }

        var turns = VectorSessionContext.recentTurns(100);
        assertEquals(32, turns.size());
        assertEquals("Вопрос 8", turns.get(0).user());
        assertEquals("Вопрос 39", turns.get(31).user());
    }

    @Test
    void aNewSessionDoesNotExposeThePreviousSession() {
        VectorSessionContext.recordTurn("Старый запрос", "Старый ответ");
        VectorSessionContext.beginSession();

        assertTrue(VectorSessionContext.recentTurns(10).isEmpty());
        assertEquals("", VectorSessionContext.buildRecentContext(10, 1000));
    }

    @Test
    void ignoresEmptyTurnsAndDuplicateAdjacentTurn() {
        VectorSessionContext.recordTurn("", "Ответ без вопроса");
        VectorSessionContext.recordTurn("Вопрос", "");
        VectorSessionContext.recordTurn("Вопрос", "Ответ");
        VectorSessionContext.recordTurn("Вопрос", "Ответ");

        assertEquals(1, VectorSessionContext.recentTurns(10).size());
    }
}
