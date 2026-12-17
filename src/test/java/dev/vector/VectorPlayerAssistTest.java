package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VectorPlayerAssistTest {
    @Test
    void classifiesTenReadOnlyMinecraftAssistanceRequests() {
        assertEquals("position", VectorPlayerAssist.classifyRequest("Покажи мои координаты"));
        assertEquals("biome", VectorPlayerAssist.classifyRequest("В каком я сейчас биоме?"));
        assertEquals("weather", VectorPlayerAssist.classifyRequest("Какая сейчас погода?"));
        assertEquals("time", VectorPlayerAssist.classifyRequest("Сколько сейчас времени в мире?"));
        assertEquals("health", VectorPlayerAssist.classifyRequest("Сколько у меня здоровья?"));
        assertEquals("hunger", VectorPlayerAssist.classifyRequest("Проверь мой голод"));
        assertEquals("experience", VectorPlayerAssist.classifyRequest("Какой у меня уровень опыта?"));
        assertEquals("effects", VectorPlayerAssist.classifyRequest("Какие эффекты на мне висят?"));
        assertEquals("durability", VectorPlayerAssist.classifyRequest("Сколько осталось прочности у кирки?"));
        assertEquals("ground", VectorPlayerAssist.classifyRequest("Какой блок прямо под ногами?"));
    }

    @Test
    void ignoresUnrecognizedAndEmptyRequests() {
        assertEquals("", VectorPlayerAssist.classifyRequest(""));
        assertEquals("", VectorPlayerAssist.classifyRequest("Просто поговори со мной"));
        assertEquals("", VectorPlayerAssist.classifyRequest(null));
    }
}
