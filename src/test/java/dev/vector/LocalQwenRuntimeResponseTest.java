package dev.vector;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.io.IOException;
import java.nio.file.Path;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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
        try (BufferedReader reader = new BufferedReader(new StringReader("data: hello\nnext\n"))) {
            assertEquals("data: hello", LocalQwenRuntime.readBoundedLine(reader, 16));
            assertEquals("next", LocalQwenRuntime.readBoundedLine(reader, 16));
            assertNull(LocalQwenRuntime.readBoundedLine(reader, 16));
        }
    }

    @Test
    void acceptsExactLimitAndFinalLineWithoutNewline() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("1234\r\nlast"))) {
            assertEquals("1234", LocalQwenRuntime.readBoundedLine(reader, 4));
            assertEquals("last", LocalQwenRuntime.readBoundedLine(reader, 4));
            assertNull(LocalQwenRuntime.readBoundedLine(reader, 4));
        }
    }

    @Test
    void readsSseEventsWithCommentsMetadataAndMultipleDataLines() throws Exception {
        String source = ": keepalive\r\nevent: message\r\ndata: {\"choices\":[\r\ndata: {\"delta\":{\"content\":\"ok\"}}]}\r\n\r\ndata: [DONE]\r\n\r\n";
        try (BufferedReader reader = new BufferedReader(new StringReader(source))) {
            long[] consumed = {0L};
            assertEquals("{\"choices\":[\n{\"delta\":{\"content\":\"ok\"}}]}",
                    LocalQwenRuntime.readSseEvent(reader, 1024, consumed));
            assertEquals("[DONE]", LocalQwenRuntime.readSseEvent(reader, 1024, consumed));
            assertNull(LocalQwenRuntime.readSseEvent(reader, 1024, consumed));
            assertTrue(consumed[0] > 0);
        }
    }

    @Test
    void readsCarriageReturnOnlySseLineEndings() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("data: first\r\rdata: second\r\r"))) {
            long[] consumed = {0L};
            assertEquals("first", LocalQwenRuntime.readSseEvent(reader, 128, consumed));
            assertEquals("second", LocalQwenRuntime.readSseEvent(reader, 128, consumed));
            assertNull(LocalQwenRuntime.readSseEvent(reader, 128, consumed));
        }
    }

    @Test
    void rejectsSseEventTruncatedBeforeBlankLineTerminator() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("data: [DONE]\\n"))) {
            assertThrows(IOException.class,
                    () -> LocalQwenRuntime.readSseEvent(reader, 128, new long[]{0L}));
        }
    }

    @Test
    void boundsSseCommentsAndMetadataNotOnlyPayload() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader(": " + "x".repeat(40) + "\n\n"))) {
            assertThrows(IOException.class,
                    () -> LocalQwenRuntime.readSseEvent(reader, 32, new long[]{0L}));
        }
    }

    @Test
    void rejectsOversizedSingleStreamLine() throws Exception {
        try (BufferedReader reader = new BufferedReader(new StringReader("x".repeat(33)))) {
            assertThrows(IOException.class, () -> LocalQwenRuntime.readBoundedLine(reader, 32));
        }
    }

    @Test
    void resolvesOnlyGgufBasenamesInsideModelDirectory() throws Exception {
        Path root = Path.of("build", "test-models").toAbsolutePath().normalize();

        assertEquals(root.resolve("model.gguf"),
                LocalQwenRuntime.resolveModelPath(root, "model.gguf"));
        assertThrows(IOException.class,
                () -> LocalQwenRuntime.resolveModelPath(root, "../outside/model.gguf"));
        assertThrows(IOException.class,
                () -> LocalQwenRuntime.resolveModelPath(root, "nested/model.gguf"));
        assertThrows(IOException.class,
                () -> LocalQwenRuntime.resolveModelPath(root, "C:\\outside\\model.gguf"));
    }

    @Test
    void rejectsMissingOrNonGgufModelNames() {
        Path root = Path.of("build", "test-models").toAbsolutePath().normalize();

        assertThrows(IOException.class, () -> LocalQwenRuntime.resolveModelPath(root, ""));
        assertThrows(IOException.class, () -> LocalQwenRuntime.resolveModelPath(root, "model.bin"));
    }

    @Test
    void rejectsInvalidResponseBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> LocalQwenRuntime.readBounded(new ByteArrayInputStream(new byte[0]), -1));
    }
    @Test
    void selectsAnAvailableLoopbackPort() throws Exception {
        int selected = LocalQwenRuntime.findAvailablePort();
        assertTrue(selected >= 1 && selected <= 65535);
        try (java.net.ServerSocket socket =
                     new java.net.ServerSocket(selected, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            assertTrue(socket.isBound());
        }
    }

    @Test
    void doesNotReplaceAnUnhealthyServerWhileRequestsAreActive() {
        assertFalse(LocalQwenRuntime.shouldStopUnhealthyServer(1));
        assertFalse(LocalQwenRuntime.shouldStopUnhealthyServer(2));
        assertTrue(LocalQwenRuntime.shouldStopUnhealthyServer(0));
        assertTrue(LocalQwenRuntime.shouldStopUnhealthyServer(-1));
    }

    @Test
    void acceptsOnlyAnExplicitSuccessfulStopReason() {
        assertTrue(LocalQwenRuntime.isSuccessfulFinishReason("stop"));
        assertTrue(LocalQwenRuntime.isSuccessfulFinishReason("STOP"));
        assertFalse(LocalQwenRuntime.isSuccessfulFinishReason(null));
        assertFalse(LocalQwenRuntime.isSuccessfulFinishReason(""));
        assertFalse(LocalQwenRuntime.isSuccessfulFinishReason("tool_calls"));
        assertFalse(LocalQwenRuntime.isSuccessfulFinishReason("content_filter"));
        assertFalse(LocalQwenRuntime.isSuccessfulFinishReason("length"));
    }

    @Test
    void identifiesTokenLimitFinishReasonsAsIncomplete() {
        assertTrue(LocalQwenRuntime.isIncompleteFinishReason("length"));
        assertTrue(LocalQwenRuntime.isIncompleteFinishReason("MAX_TOKENS"));
        assertFalse(LocalQwenRuntime.isIncompleteFinishReason("stop"));
        assertFalse(LocalQwenRuntime.isIncompleteFinishReason(null));
    }

    @Test
    void validatesNonStreamingChatCompletionResponseShape() {
        assertTrue(LocalQwenRuntime.hasValidChatCompletionShape(
                com.google.gson.JsonParser.parseString(
                        "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}")
                        .getAsJsonObject()));
        assertFalse(LocalQwenRuntime.hasValidChatCompletionShape(
                com.google.gson.JsonParser.parseString("{\"error\":\"bad request\"}")
                        .getAsJsonObject()));
        assertFalse(LocalQwenRuntime.hasValidChatCompletionShape(
                com.google.gson.JsonParser.parseString("{\"choices\":[]}")
                        .getAsJsonObject()));
        assertFalse(LocalQwenRuntime.hasValidChatCompletionShape(
                com.google.gson.JsonParser.parseString("{\"choices\":[{\"text\":\"legacy\"}]}")
                        .getAsJsonObject()));
    }

    @Test
    void failedRequestsDoNotReportTheServerAsReady() {
        assertEquals("Qwen готова", LocalQwenRuntime.requestCompletionStatus(true));
        assertEquals("Ошибка запроса Qwen; сервер доступен",
                LocalQwenRuntime.requestCompletionStatus(false));
    }

    @Test
    void acceptsOnlyTheExpectedLocalModelAlias() {
        String response = "{\"data\":[{\"id\":\"vector-expected-session\"}]}";

        assertTrue(LocalQwenRuntime.isExpectedModelResponse(response, "vector-expected-session"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse(response, "vector-another-session"));
    }

    @Test
    void rejectsMalformedOrEmptyModelListsDuringReadinessCheck() {
        assertFalse(LocalQwenRuntime.isExpectedModelResponse("{broken", "vector-session"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse("{\"data\":[]}", "vector-session"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse("{\"data\":[{}]}", "vector-session"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse(null, "vector-session"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse("{\"data\":[{\"id\":\"vector-session\"}]}", ""));
    }

    @Test
    void findsExpectedAliasAmongMultipleModelEntriesWithoutAcceptingNonStringIds() {
        String response = "{\"data\":[null,{\"id\":17},{\"id\":\"other-model\"},"
                + "{\"id\":\"vector-target\"}]}";

        assertTrue(LocalQwenRuntime.isExpectedModelResponse(response, "vector-target"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse(response, "vector-target-extra"));
        assertFalse(LocalQwenRuntime.isExpectedModelResponse(
                "{\"data\":[{\"id\":17}]}", "17"));
    }

    @Test
    void warmupGateAllowsOnlyOneConcurrentStartup() {
        AtomicBoolean gate = new AtomicBoolean();

        assertTrue(LocalQwenRuntime.tryAcquireWarmup(gate));
        assertFalse(LocalQwenRuntime.tryAcquireWarmup(gate));

        gate.set(false);
        assertTrue(LocalQwenRuntime.tryAcquireWarmup(gate));
    }

    @Test
    void warmupGateRejectsMissingGate() {
        assertFalse(LocalQwenRuntime.tryAcquireWarmup(null));
    }

    @Test
    void terminatesQwenProcessGracefullyWhenPossible() {
        FakeProcess process = new FakeProcess(false);
        LocalQwenRuntime.terminateServerProcess(process);
        assertFalse(process.isAlive());
        assertFalse(process.forceKilled);
    }

    @Test
    void forceTerminatesQwenProcessWhenGracefulShutdownIsIgnored() {
        FakeProcess process = new FakeProcess(true);
        LocalQwenRuntime.terminateServerProcess(process);
        assertFalse(process.isAlive());
        assertTrue(process.forceKilled);
    }

    private static final class FakeProcess extends Process {
        private boolean alive = true;
        private final boolean ignoresGracefulDestroy;
        private boolean forceKilled;

        private FakeProcess(boolean ignoresGracefulDestroy) {
            this.ignoresGracefulDestroy = ignoresGracefulDestroy;
        }

        @Override public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() { alive = false; return 0; }
        @Override public boolean waitFor(long timeout, TimeUnit unit) { return !alive; }
        @Override public int exitValue() {
            if (alive) throw new IllegalThreadStateException("still running");
            return 0;
        }
        @Override public void destroy() { if (!ignoresGracefulDestroy) alive = false; }
        @Override public Process destroyForcibly() { forceKilled = true; alive = false; return this; }
        @Override public boolean isAlive() { return alive; }
    }

}