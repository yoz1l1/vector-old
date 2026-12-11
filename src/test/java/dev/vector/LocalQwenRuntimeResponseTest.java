package dev.vector;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class LocalQwenRuntimeResponseTest {
    @Test
    void readsLocalResponsesWithinBound() throws Exception {
        byte[] source = new byte[]{1, 2, 3, 4};

        assertArrayEquals(source, LocalQwenRuntime.readBounded(new ByteArrayInputStream(source), 4));
    }

    @Test
    void rejectsOversizedLocalResponses() {
        byte[] source = new byte[4097];

        assertThrows(IOException.class,
                () -> LocalQwenRuntime.readBounded(new ByteArrayInputStream(source), 4096));
    }

    @Test
    void rejectsInvalidResponseBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> LocalQwenRuntime.readBounded(new ByteArrayInputStream(new byte[0]), -1));
    }
}
