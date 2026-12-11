package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class VoiceOutputArchiveTest {
    @TempDir
    Path tempDir;

    @Test
    void installsNewRuntimeWithoutTouchingTheOldOneUntilArchiveIsValidated() throws Exception {
        Path runtime = tempDir.resolve("runtime");
        Files.createDirectories(runtime);
        Files.writeString(runtime.resolve("old.txt"), "old runtime");
        Path archive = createArchive("piper/piper.exe", new byte[100_000]);

        VoiceOutput.installRuntimeArchive(archive, runtime);

        assertFalse(Files.exists(runtime.resolve("old.txt")));
        assertEquals(100_000L, Files.size(runtime.resolve("piper/piper.exe")));
        assertFalse(Files.exists(runtime.resolveSibling("runtime.staging")));
        assertFalse(Files.exists(runtime.resolveSibling("runtime.previous")));
    }

    @Test
    void invalidArchiveLeavesExistingRuntimeUntouched() throws Exception {
        Path runtime = tempDir.resolve("runtime");
        Files.createDirectories(runtime);
        Files.writeString(runtime.resolve("old.txt"), "keep this");
        Path archive = createArchive("readme.txt", "not a runtime".getBytes());

        assertThrows(IllegalStateException.class,
                () -> VoiceOutput.installRuntimeArchive(archive, runtime));

        assertEquals("keep this", Files.readString(runtime.resolve("old.txt")));
        assertFalse(Files.exists(runtime.resolveSibling("runtime.previous")));
    }

    @Test
    void recoversBackupLeftByInterruptedPreviousInstall() throws Exception {
        Path runtime = tempDir.resolve("runtime");
        Path backup = tempDir.resolve("runtime.previous");
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("known-good.txt"), "recover me");
        Path archive = createArchive("readme.txt", "invalid".getBytes());

        assertThrows(IllegalStateException.class,
                () -> VoiceOutput.installRuntimeArchive(archive, runtime));

        assertEquals("recover me", Files.readString(runtime.resolve("known-good.txt")));
        assertFalse(Files.exists(backup));
    }

    @Test
    void rejectsZipSlipEntriesBeforeWritingOutsideDestination() throws Exception {
        Path archive = createArchive("../escaped.txt", "not outside".getBytes());
        Path destination = tempDir.resolve("staging");

        assertThrows(IllegalStateException.class,
                () -> VoiceOutput.extractZip(archive, destination));

        assertFalse(Files.exists(tempDir.resolve("escaped.txt")));
    }

    private Path createArchive(String name, byte[] bytes) throws Exception {
        Path archive = tempDir.resolve("test-" + System.nanoTime() + ".zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(bytes);
            zip.closeEntry();
        }
        return archive;
    }
}
