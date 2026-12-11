package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.*;

class LocalQwenInstallerTest {
    private static final String RUNTIME_SHA256 =
            "8ee63af57810d28f7368638889567e5b46a9f255d32b14759a9811da2381e07a";

    @TempDir
    Path tempDir;

    @Test
    void modelVerificationRequiresMatchingSha256() throws Exception {
        Path model = tempDir.resolve("model.gguf");
        byte[] content = "valid test model".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(model, content);
        String expected = java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content));

        assertTrue(LocalQwenInstaller.hasSha256(model, expected));
        Files.writeString(model, "tampered");
        assertFalse(LocalQwenInstaller.hasSha256(model, expected));
        assertFalse(LocalQwenInstaller.hasSha256(tempDir.resolve("missing.gguf"), expected));
    }

    @Test
    void recoveryRestoresVerifiedBackupWhenLiveRuntimeIsCorrupt() throws Exception {
        Path dataDir = tempDir.resolve("data");
        Path runtime = dataDir.resolve("runtime");
        Path backup = dataDir.resolve("runtime.previous");
        Files.createDirectories(runtime);
        Files.write(runtime.resolve("llama-server.exe"), new byte[16]);
        writeVerifiedRuntime(backup);

        LocalQwenInstaller.recoverRuntime(dataDir, runtime);

        assertTrue(LocalQwenInstaller.isRuntimeVerified(runtime));
        assertFalse(Files.exists(backup));
    }

    @Test
    void recoveryKeepsVerifiedLiveRuntimeAndRemovesOldBackup() throws Exception {
        Path dataDir = tempDir.resolve("data");
        Path runtime = dataDir.resolve("runtime");
        Path backup = dataDir.resolve("runtime.previous");
        writeVerifiedRuntime(runtime);
        writeVerifiedRuntime(backup);

        LocalQwenInstaller.recoverRuntime(dataDir, runtime);

        assertTrue(LocalQwenInstaller.isRuntimeVerified(runtime));
        assertFalse(Files.exists(backup));
    }

    @Test
    void recoveryDoesNotDeleteUnverifiedBackup() throws Exception {
        Path dataDir = tempDir.resolve("data");
        Path runtime = dataDir.resolve("runtime");
        Path backup = dataDir.resolve("runtime.previous");
        Files.createDirectories(runtime);
        Files.write(runtime.resolve("llama-server.exe"), new byte[16]);
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("partial.txt"), "preserve for inspection");

        LocalQwenInstaller.recoverRuntime(dataDir, runtime);

        assertTrue(Files.exists(backup.resolve("partial.txt")));
        assertFalse(LocalQwenInstaller.isRuntimeVerified(runtime));
    }

    private static void writeVerifiedRuntime(Path directory) throws Exception {
        Files.createDirectories(directory);
        byte[] executable = new byte[100_000];
        Files.write(directory.resolve("llama-server.exe"), executable);
        String executableSha = java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(executable));
        Files.writeString(directory.resolve(".vector-runtime.sha256"),
                RUNTIME_SHA256 + "\\n" + executableSha);
    }

    @Test
    void runtimeIsNotVerifiedWithoutMarkerOrExecutable() throws Exception {
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));

        Files.writeString(tempDir.resolve(".vector-runtime.sha256"), RUNTIME_SHA256);
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));
    }

    @Test
    void runtimeRequiresArchiveAndExecutableChecksums() throws Exception {
        Path executable = tempDir.resolve("llama-server.exe");
        Files.write(executable, new byte[99_999]);
        Files.writeString(tempDir.resolve(".vector-runtime.sha256"), RUNTIME_SHA256);
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));

        byte[] executableBytes = new byte[100_000];
        Files.write(executable, executableBytes);
        String executableSha = java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(executableBytes));
        Path marker = tempDir.resolve(".vector-runtime.sha256");
        Files.writeString(marker, RUNTIME_SHA256 + "\n" + executableSha);
        assertTrue(LocalQwenInstaller.isRuntimeVerified(tempDir));

        Files.write(executable, "tampered".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));
        Files.write(executable, executableBytes);
        Files.writeString(marker, "wrong\\n" + executableSha);
        assertFalse(LocalQwenInstaller.isRuntimeVerified(tempDir));
    }
}
