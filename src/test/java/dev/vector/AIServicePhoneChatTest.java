package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AIServicePhoneChatTest {
    @Test
    void phonePromptKeepsChatHistoryAndCurrentQuestionSeparate() {
        String prompt = AIService.buildPhoneChatPrompt(
                "Пользователь: Привет\nVECTOR: На связи.",
                "Продолжим тему?");

        assertTrue(prompt.contains("ПРЕДЫДУЩИЕ СООБЩЕНИЯ ЭТОГО ТЕЛЕФОННОГО ЧАТА"));
        assertTrue(prompt.indexOf("Привет") < prompt.indexOf("Продолжим тему?"));
        assertTrue(prompt.contains("ТЕКУЩЕЕ СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ"));
    }

    @Test
    void phonePromptWorksWithoutHistoryAndBoundsUserText() {
        String prompt = AIService.buildPhoneChatPrompt("", "Привет");
        assertTrue(prompt.startsWith("ТЕКУЩЕЕ СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ"));
        assertTrue(prompt.endsWith("Привет"));

        String oversized = "x".repeat(5000);
        String bounded = AIService.buildPhoneChatPrompt("", oversized);
        assertTrue(bounded.length() < 4100);
    }

    @Test
    void phoneSystemPromptIsPlainChatAndExplicitlyForbidsGameActions() {
        String system = AIService.buildPhoneChatSystemPrompt();
        assertTrue(system.contains("обычный текст"));
        assertTrue(system.contains("не JSON"));
        assertTrue(system.contains("не выполняй игровые"));
        assertTrue(system.contains("не отправляй сообщения в Minecraft-чат"));
        assertTrue(system.contains("не управляй"));
    }
}
