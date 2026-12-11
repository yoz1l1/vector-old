package dev.vector;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class AIServiceResponseTest {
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
    void rejectsInvalidBoundedReadArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> AIService.readBounded(new ByteArrayInputStream(new byte[0]), 0));
    }
}
