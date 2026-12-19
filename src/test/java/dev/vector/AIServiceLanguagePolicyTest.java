package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AIServiceLanguagePolicyTest {
    @Test
    void acceptsRussianWithTechnicalNamesAndNumbers() {
        assertTrue(AIService.isPredominantlyRussian("Здоровье: 0.7 сердец."));
        assertTrue(AIService.isPredominantlyRussian("Проверю настройки Minecraft, VECTOR и FPS."));
        assertTrue(AIService.isPredominantlyRussian("Проверю настройки Sodium и ModMenu."));
    }

    @Test
    void rejectsPredominantlyEnglishProse() {
        assertFalse(AIService.isPredominantlyRussian("Your health is low, please be careful."));
        assertFalse(AIService.isPredominantlyRussian("Hello world. Да."));
    }
}
