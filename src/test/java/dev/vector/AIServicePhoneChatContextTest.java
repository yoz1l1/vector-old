package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AIServicePhoneChatContextTest {
    @Test
    void phonePromptKeepsPreviousQuestionAndExplicitlyMarksTheNewestRequest() {
        String history = "Пользователь: Как мне быстро спустить голод?\n"
                + "VECTOR: Вот несколько способов.\n";
        String prompt = AIService.buildPhoneChatPrompt(history, "Я задал вопрос, ответь на него.");

        assertTrue(prompt.indexOf("Как мне быстро спустить голод?")
                < prompt.indexOf("Вот несколько способов."));
        assertTrue(prompt.indexOf("Вот несколько способов.")
                < prompt.indexOf("Я задал вопрос, ответь на него."));
        assertTrue(prompt.contains("ОТВЕТЬ ИМЕННО НА НЕГО"));
    }

    @Test
    void phonePromptWorksWhenThereIsNoEarlierDialogue() {
        String prompt = AIService.buildPhoneChatPrompt("", "Привет, VECTOR.");

        assertTrue(prompt.contains("ТЕКУЩЕЕ СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ"));
        assertTrue(prompt.contains("Привет, VECTOR."));
        assertFalse(prompt.contains("ПРЕДЫДУЩИЕ СООБЩЕНИЯ"));
    }

    @Test
    void emptyPhoneMessageIsNotTreatedAsAQuestion() {
        assertEquals("", AIService.buildPhoneChatPrompt("", "   ")
                .substring("ТЕКУЩЕЕ СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ:\n".length()));
    }
}
