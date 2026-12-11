package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LocalQwenInstallerTest {
    private static final String RUNTIME_SHA256 =
            "8ee63af57810d28f7368638889567e5b46a9f255d32b14759a9811da2381e07a";

    @TempDir
    Path tempDir;

    @Test
    void runtimeIsNotVerifiedWithoutMarkerOrExecutable() throws Exception {
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));

        Files.writeString(tempDir.resolve(".vector-runtime.sha256"), RUNTIME_SHA256);
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));
    }

    @Test
    void runtimeRequiresExpectedMarkerAndPlausibleExecutableSize() throws Exception {
        Files.writeString(tempDir.resolve(".vector-runtime.sha256"), RUNTIME_SHA256);
        Path executable = tempDir.resolve("llama-server.exe");

        Files.write(executable, new byte[99_999]);
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));

        Files.write(executable, new byte[100_000]);
        assertTrue(LocalQwenInstaller.isRuntimeVerified(tempDir));

        Files.writeString(tempDir.resolve(".vector-runtime.sha256"), "wrong");
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));
    }
}
