package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerProcessLauncherTest {
    @TempDir Path gameDirectory;


    @Test
    void rejectsWorkersDirectorySymlinkEvenWhenTargetIsInsideGameDirectory() throws Exception {
        Path vectorData = Files.createDirectories(gameDirectory.resolve("vector-data"));
        Path unrelatedDirectory = Files.createDirectories(gameDirectory.resolve("unrelated"));
        try {
            Files.createSymbolicLink(vectorData.resolve("workers"), unrelatedDirectory);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false, "Symlink creation is unavailable on this CI host.");
        }

        var launcher = new VectorExtensionWorkerProcessLauncher(gameDirectory);
        assertThrows(IOException.class, () -> launcher.launch("worker_test"));
    }

    @Test
    void stderrCopyNeverExceedsDiskBudgetAndStillDrainsThePipe() throws Exception {
        byte[] source = "x".repeat(16_384).getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream input = new ByteArrayInputStream(source);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        assertTrue(VectorExtensionWorkerProcessLauncher.copyBounded(input, output, 128));

        assertEquals(128, output.size());
        assertEquals(-1, input.read(), "The remainder must be drained so the child cannot block on stderr.");
    }

    @Test
    void stderrCopyPreservesSmallLogsWithoutMarkingThemTruncated() throws Exception {
        byte[] source = "worker diagnostic".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        assertFalse(VectorExtensionWorkerProcessLauncher.copyBounded(
                new ByteArrayInputStream(source), output, 1024));

        assertArrayEquals(source, output.toByteArray());
    }

    @Test
    void zeroByteBudgetStillConsumesTheEntireStderrStream() throws Exception {
        ByteArrayInputStream input = new ByteArrayInputStream(new byte[4096]);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        assertTrue(VectorExtensionWorkerProcessLauncher.copyBounded(input, output, 0));

        assertEquals(0, output.size());
        assertEquals(-1, input.read());
    }
}
