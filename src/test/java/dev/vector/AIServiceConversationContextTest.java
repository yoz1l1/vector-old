package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AIServiceConversationContextTest {
    @Test
    void voicePromptUsesOnlyTheCapturedSelectedConversation() {
        String selected = "ТЕМА ДИАЛОГА: Настройки\\n"
                + "Пользователь: Как поменять громкость?\\n"
                + "VECTOR: Открой настройки звука.\\n";
        String current = "ЗАПРОС ИГРОКА: А где именно?";
        String prompt = AIService.buildConversationContext(current, selected);

        assertTrue(prompt.indexOf("Как поменять громкость?")
                < prompt.indexOf("Открой настройки звука."));
        assertTrue(prompt.indexOf("Открой настройки звука.")
                < prompt.indexOf("А где именно?"));
        assertTrue(prompt.contains("продолжай только выбранный диалог"));
        assertFalse(prompt.contains("другая тема"));
    }

    @Test
    void voicePromptWorksForAnEmptySelectedConversation() {
        String prompt = AIService.buildConversationContext("ЗАПРОС ИГРОКА: Привет.", "");
        assertTrue(prompt.contains("ЗАПРОС ИГРОКА: Привет."));
        assertTrue(prompt.contains("выбранный диалог"));
    }
}
