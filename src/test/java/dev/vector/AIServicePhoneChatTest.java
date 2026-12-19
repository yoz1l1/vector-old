package dev.vector;

import org.junit.jupiter.api.Test;

import java.net.HttpURLConnection;
import java.net.URL;

import static org.junit.jupiter.api.Assertions.*;

class AIServicePhoneChatTest {
    @Test
    void phonePromptKeepsChatHistoryAndCurrentQuestionSeparate() {
        String prompt = AIService.buildPhoneChatPrompt(
                "Пользователь: Привет\nVECTOR: На связи.",
                "Продолжим тему?");

        assertTrue(prompt.contains("ИСТОРИЯ ВЫБРАННОГО ДИАЛОГА"));
        assertTrue(prompt.indexOf("Привет") < prompt.indexOf("Продолжим тему?"));
        assertTrue(prompt.contains("ПОСЛЕДНЕЕ СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ — ОТВЕТЬ ИМЕННО НА НЕГО"));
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
    void phoneSystemPromptKeepsChatPlainAndDelegatesSupportedActionsToTheExecutor() {
        String system = AIService.buildPhoneChatSystemPrompt();
        assertTrue(system.contains("обычным текстом"));
        assertTrue(system.contains("не JSON"));
        assertTrue(system.contains("отдельному игровому исполнителю"));
        assertTrue(system.contains("не утверждай, что он выполнен"));
        assertTrue(system.contains("отправлять сообщения в Minecraft-чат"));
        assertTrue(system.contains("Нельзя управлять перемещением"));
        assertFalse(system.contains("этот телефонный чат предназначен для общения, а не для управления игрой"));
    }
    @Test
    void cancellingPhoneRequestDisconnectsItsActiveProviderConnection() throws Exception {
        AIService.PhoneChatRequest request = new AIService.PhoneChatRequest();
        TestConnection connection = new TestConnection();
        request.registerConnection(connection);

        request.cancel();

        assertTrue(request.isCancelled());
        assertTrue(connection.disconnected);
        assertThrows(InterruptedException.class, request::checkCancelled);
    }

    @Test
    void cancelledPhoneRequestRejectsLateConnectionRegistration() throws Exception {
        AIService.PhoneChatRequest request = new AIService.PhoneChatRequest();
        request.cancel();
        TestConnection connection = new TestConnection();

        assertThrows(InterruptedException.class, () -> request.registerConnection(connection));
        assertTrue(connection.disconnected);
    }

    private static final class TestConnection extends HttpURLConnection {
        private boolean disconnected;

        private TestConnection() throws Exception {
            super(new URL("http://127.0.0.1/"));
        }

        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() {}
    }

}
