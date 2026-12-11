package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoiceInputTest {
    @Test
    void extractsPlainRussianTranscript() {
        assertEquals("привет мир", VoiceInput.extractText("{\\"text\\":\\"привет мир\\"}"));
    }

    @Test
    void decodesJsonEscapesInTranscript() {
        assertEquals("кавычка: \\"да\\" и перенос строки",
                VoiceInput.extractText("{\\"text\\":\\"кавычка: \\\\"да\\\\" и перенос\\\\nстроки\\"}"));
    }

    @Test
    void decodesUnicodeEscapes() {
        assertEquals("кот", VoiceInput.extractText("{\\"text\\":\\"\\\\u043a\\\\u043e\\\\u0442\\"}"));
    }

    @Test
    void ignoresMalformedOrUnexpectedJson() {
        assertEquals("", VoiceInput.extractText("{broken"));
        assertEquals("", VoiceInput.extractText("{\\"partial\\":\\"text\\"}"));
        assertEquals("", VoiceInput.extractText(null));
    }
}
