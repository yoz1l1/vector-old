package dev.vector;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class AIServiceResponseTest {
    @Test
    void keepsConversationContextLocalUnlessCloudSharingIsExplicitlyEnabled() {
        assertTrue(AIService.shouldIncludeConversationContext(true, false));
        assertTrue(AIService.shouldIncludeConversationContext(true, true));
        assertFalse(AIService.shouldIncludeConversationContext(false, false));
        assertTrue(AIService.shouldIncludeConversationContext(false, true));
    }

    @Test
    void readsResponsesWithinConfiguredBound() throws Exception {
        byte[] source = "valid response".getBytes(StandardCharsets.UTF_8);

        assertArrayEquals(source, AIService.readBounded(new ByteArrayInputStream(source), source.length));
    }

    @Test
    void rejectsResponsesThatExceedConfiguredBound() {
        byte[] source = new byte[1025];

        assertThrows(IOException.class,
                () -> AIService.readBounded(new ByteArrayInputStream(source), 1024));
    }

    @Test
    void extractsGroqTextAndRejectsMissingChoices() {
        var valid = com.google.gson.JsonParser.parseString(
                "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}").getAsJsonObject();
        assertEquals("ok", AIService.extractGroqContent(valid));
        var invalid = com.google.gson.JsonParser.parseString("{}").getAsJsonObject();
        assertThrows(IllegalStateException.class, () -> AIService.extractGroqContent(invalid));
    }

    @Test
    void extractsGeminiTextAndRejectsMissingParts() {
        var valid = com.google.gson.JsonParser.parseString(
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]}}]}").getAsJsonObject();
        assertEquals("ok", AIService.extractGeminiContent(valid));
        var invalid = com.google.gson.JsonParser.parseString("{\"candidates\":[]}").getAsJsonObject();
        assertThrows(IllegalStateException.class, () -> AIService.extractGeminiContent(invalid));
    }

    @Test
    void validatesGeminiModelAsSinglePathSegment() {
        assertEquals("gemini-2.5-flash", AIService.normalizeGeminiModel(" "));
        assertEquals("gemini-2.5-pro-preview", AIService.normalizeGeminiModel("gemini-2.5-pro-preview"));
        assertThrows(IllegalArgumentException.class, () -> AIService.normalizeGeminiModel("../other/model"));
        assertThrows(IllegalArgumentException.class, () -> AIService.normalizeGeminiModel("gemini?key=value"));
    }

    @Test
    void fallsBackOnlyForTemporaryProviderFailures() {
        assertTrue(AIService.shouldFallbackForHttpStatus(408));
        assertTrue(AIService.shouldFallbackForHttpStatus(425));
        assertTrue(AIService.shouldFallbackForHttpStatus(429));
        assertTrue(AIService.shouldFallbackForHttpStatus(500));
        assertTrue(AIService.shouldFallbackForHttpStatus(503));
        assertFalse(AIService.shouldFallbackForHttpStatus(400));
        assertFalse(AIService.shouldFallbackForHttpStatus(401));
        assertFalse(AIService.shouldFallbackForHttpStatus(403));
        assertFalse(AIService.shouldFallbackForHttpStatus(404));
    }

    @Test
    void fallbackNoticeDistinguishesQuotaExhaustionFromTemporaryOutages() {
        assertEquals("Лимит GROQ исчерпан — переключено на GEMINI",
                AIService.fallbackNotice("groq", "gemini", true));
        assertEquals("Временный сбой GROQ — переключено на GEMINI",
                AIService.fallbackNotice("groq", "gemini", false));
    }

    @Test
    void fallsBackForTransientTransportFailuresButNotMalformedResponses() {
        assertTrue(AIService.shouldFallbackForFailure(new AIService.ProviderTransportException(
                "connection reset", new IOException("connection reset"))));
        assertFalse(AIService.shouldFallbackForFailure(new IllegalStateException("invalid JSON")));
        assertFalse(AIService.shouldFallbackForFailure(new IllegalArgumentException("bad request")));
    }

    @Test
    void extractsPartialMessageAcrossEscapedJsonCharacters() {
        assertEquals("строка \"тест\"\nвторая",
                AIService.extractPartialMessage("{\"message\":\"строка \\\"тест\\\"\\nвторая"));
        assertEquals("", AIService.extractPartialMessage("{\"message\":"));
        assertEquals("", AIService.extractPartialMessage("{\"message\": 17"));
    }

    @Test
    void rejectsInvalidBoundedReadArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> AIService.readBounded(new ByteArrayInputStream(new byte[0]), 0));
    }


    @Test
    void blocksLatinProseButAllowsTechnicalSnippets() {
        assertTrue(AIService.isRussianOnlyText("Привет! Сейчас проверю настройки."));
        assertFalse(AIService.isRussianOnlyText("Hello! I can help with that."));
        assertTrue(AIService.isRussianOnlyText("Проверю Minecraft, VECTOR и FPS."));
        assertFalse(AIService.isRussianOnlyText("Hello world. Да."));
        assertTrue(AIService.isRussianOnlyText("Команда /med card отправляет запрос."));
        assertTrue(AIService.isRussianOnlyText("Пример: `minecraft:diamond`"));
        assertTrue(AIService.isRussianOnlyText("Пример кода:\n```java\nString value = \"hello\";\n```"));
    }

    @Test
    void validatesStructuredUserFacingMessages() {
        assertTrue(AIService.isRussianModelResponse("{\"mode\":\"chat\",\"message\":\"Ответ готов.\"}"));
        assertFalse(AIService.isRussianModelResponse("{\"mode\":\"chat\",\"message\":\"The answer is ready.\"}"));
        assertTrue(AIService.isRussianModelResponse("{\"mode\":\"inventory\",\"message\":\"Переношу предмет.\",\"actions\":[]}"));
    }
}
