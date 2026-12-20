package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorPlayerAssistTest {
    @Test
    void classifiesTenReadOnlyMinecraftAssistanceRequests() {
        assertEquals("position", VectorPlayerAssist.classifyRequest("Покажи мои координаты"));
        assertEquals("biome", VectorPlayerAssist.classifyRequest("В каком я сейчас биоме?"));
        assertEquals("weather", VectorPlayerAssist.classifyRequest("Какая сейчас погода?"));
        assertEquals("time", VectorPlayerAssist.classifyRequest("Сколько сейчас времени в мире?"));
        assertEquals("health", VectorPlayerAssist.classifyRequest("Сколько у меня здоровья?"));
        assertEquals("hunger", VectorPlayerAssist.classifyRequest("Проверь мой голод"));
        assertEquals("hunger", VectorPlayerAssist.classifyRequest("Сколько у меня голода сейчас?"));
        assertEquals("experience", VectorPlayerAssist.classifyRequest("Какой у меня уровень опыта?"));
        assertEquals("effects", VectorPlayerAssist.classifyRequest("Какие эффекты на мне висят?"));
        assertEquals("durability", VectorPlayerAssist.classifyRequest("Сколько осталось прочности у кирки?"));
        assertEquals("ground", VectorPlayerAssist.classifyRequest("Какой блок прямо под ногами?"));
    }

    @Test
    void hungerAdviceAndAutomationAreNotMisclassifiedAsStatusLookups() {
        assertEquals("", VectorPlayerAssist.classifyRequest("Как мне быстро спустить мой голод?"));
        assertEquals("", VectorPlayerAssist.classifyRequest("Что делать, чтобы снизить голод?"));
        assertEquals("", VectorPlayerAssist.classifyRequest("Сколько голода нужно, чтобы пройти этот уровень?"));
        assertEquals("", VectorPlayerAssist.classifyRequest("Следи за моим голодом ниже 10 единиц."));
        assertEquals("", VectorPlayerAssist.classifyRequest(
                "Не давай голоду опускаться ниже 10 и съешь еду до полного."));
    }

    @Test
    void hungerSnapshotRequiresAnExplicitStatusIntent() {
        assertTrue(VectorPlayerAssist.isHungerStatusQuestion("Проверь мой голод"));
        assertTrue(VectorPlayerAssist.isHungerStatusQuestion("Сколько единиц голода осталось?"));
        assertFalse(VectorPlayerAssist.isHungerStatusQuestion("Как быстро спустить голод?"));
        assertFalse(VectorPlayerAssist.isHungerStatusQuestion("Следи за голодом"));
    }

    @Test
    void classifiesVisiblePlayerLookupWithoutTreatingItAsAStatusQuestion() {
        assertEquals("nearby_player", VectorPlayerAssist.classifyRequest("Кто передо мной?"));
        assertEquals("nearby_player", VectorPlayerAssist.classifyRequest("Кто рядом с курсором?"));
        assertEquals("nearby_player", VectorPlayerAssist.classifyRequest("Какой ник у игрока передо мной?"));
    }

    @Test
    void ignoresUnrecognizedAndEmptyRequests() {
        assertEquals("", VectorPlayerAssist.classifyRequest(""));
        assertEquals("", VectorPlayerAssist.classifyRequest("Просто поговори со мной"));
        assertEquals("", VectorPlayerAssist.classifyRequest(null));
    }
}
