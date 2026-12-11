package dev.vector;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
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
    void readsStreamLinesWithinBound() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("data: hello\\nnext\\n"))) {
            assertEquals("data: hello", LocalQwenRuntime.readBoundedLine(reader, 16));
            assertEquals("next", LocalQwenRuntime.readBoundedLine(reader, 16));
            assertNull(LocalQwenRuntime.readBoundedLine(reader, 16));
        }
    }

    @Test
    void acceptsExactLimitAndFinalLineWithoutNewline() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("1234\\r\\nlast"))) {
            assertEquals("1234", LocalQwenRuntime.readBoundedLine(reader, 4));
            assertEquals("last", LocalQwenRuntime.readBoundedLine(reader, 4));
            assertNull(LocalQwenRuntime.readBoundedLine(reader, 4));
        }
    }

    @Test
    void rejectsOversizedSingleStreamLine() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("x".repeat(33)))) {
            assertThrows(IOException.class, () -> LocalQwenRuntime.readBoundedLine(reader, 32));
        }
    }

    @Test
    void rejectsInvalidResponseBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> LocalQwenRuntime.readBounded(new ByteArrayInputStream(new byte[0]), -1));
    }
}
