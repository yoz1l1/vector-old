package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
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
        Files.write(backup.resolve("piper.exe"), new byte[100_000]);
        Path archive = createArchive("readme.txt", "invalid".getBytes());

        assertThrows(IllegalStateException.class,
                () -> VoiceOutput.installRuntimeArchive(archive, runtime));

        assertEquals("recover me", Files.readString(runtime.resolve("known-good.txt")));
        assertFalse(Files.exists(backup));
    }

    @Test
    void recoveryPrefersUsableBackupOverCorruptLiveRuntime() throws Exception {
        Path runtime = tempDir.resolve("runtime");
        Path backup = tempDir.resolve("runtime.previous");
        Files.createDirectories(runtime);
        Files.write(runtime.resolve("piper.exe"), new byte[12]);
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("known-good.txt"), "recover me");
        Files.write(backup.resolve("piper.exe"), new byte[100_000]);

        VoiceOutput.recoverRuntimeArchive(runtime);

        assertTrue(VoiceOutput.isUsableExecutable(runtime.resolve("piper.exe")));
        assertEquals("recover me", Files.readString(runtime.resolve("known-good.txt")));
        assertFalse(Files.exists(backup));
    }

    @Test
    void recoveryDoesNotDiscardUnverifiedBackupBesideUsableRuntime() throws Exception {
        Path runtime = tempDir.resolve("runtime");
        Path backup = tempDir.resolve("runtime.previous");
        Files.createDirectories(runtime);
        Files.write(runtime.resolve("piper.exe"), new byte[100_000]);
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("partial.txt"), "inspect me");

        VoiceOutput.recoverRuntimeArchive(runtime);

        assertTrue(VoiceOutput.isUsableExecutable(runtime.resolve("piper.exe")));
        assertEquals("inspect me", Files.readString(backup.resolve("partial.txt")));
    }

    @Test
    void rejectsZipSlipEntriesBeforeWritingOutsideDestination() throws Exception {
        Path archive = createArchive("../escaped.txt", "not outside".getBytes());
        Path destination = tempDir.resolve("staging");

        assertThrows(IllegalStateException.class,
                () -> VoiceOutput.extractZip(archive, destination));

        assertFalse(Files.exists(tempDir.resolve("escaped.txt")));
    }

    @Test
    void rejectsArchivesWithTooManyEntries() throws Exception {
        Path archive = tempDir.resolve("too-many-entries.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (int i = 0; i < 2049; i++) {
                zip.putNextEntry(new ZipEntry("entry-" + i + ".txt"));
                zip.write(1);
                zip.closeEntry();
            }
        }

        assertThrows(IllegalStateException.class,
                () -> VoiceOutput.extractZip(archive, tempDir.resolve("many")));
    }

    @Test
    void acceptsStructurallyValidVoiceConfiguration() throws Exception {
        Path config = tempDir.resolve("voice.json");
        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050},"
                + "\"phoneme_id_map\":{\"a\":[1]}}");

        assertTrue(VoiceOutput.isValidVoiceConfig(config));
    }

    @Test
    void rejectsFractionalSampleRatesAndMalformedPhonemeMaps() throws Exception {
        Path config = tempDir.resolve("invalid-schema.json");
        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050.5},"
                + "\"phoneme_id_map\":{\"a\":[1]}}");
        assertFalse(VoiceOutput.isValidVoiceConfig(config));

        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050},"
                + "\"phoneme_id_map\":{\"a\":\"not-an-array\"}}");
        assertFalse(VoiceOutput.isValidVoiceConfig(config));
    }

    @Test
    void rejectsHtmlAndIncompleteVoiceConfiguration() throws Exception {
        Path config = tempDir.resolve("voice.json");
        Files.writeString(config, "<html>download error</html>");
        assertFalse(VoiceOutput.isValidVoiceConfig(config));

        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050}}");
        assertFalse(VoiceOutput.isValidVoiceConfig(config));
    }

    @Test
    void rejectsMalformedExistingConfigInsteadOfTreatingFilePresenceAsValid() throws Exception {
        Path config = tempDir.resolve("existing-voice.json");
        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050}}");

        assertFalse(VoiceOutput.isVoiceConfigUsable(config, "ru_RU-irina-medium"));
    }

    @Test
    void requiresLegacyPiperVersionForDmitriConfig() throws Exception {
        Path config = tempDir.resolve("dmitri.json");
        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050},"
                + "\"phoneme_id_map\":{\"a\":[1]}}");
        assertFalse(VoiceOutput.isVoiceConfigUsable(config, "ru_RU-dmitri-medium"));

        Files.writeString(config, "{\"audio\":{\"sample_rate\":22050},"
                + "\"phoneme_id_map\":{\"a\":[1]},\"piper_version\":\"1.0.0\"}");
        assertTrue(VoiceOutput.isVoiceConfigUsable(config, "ru_RU-dmitri-medium"));
    }

    @Test
    void rejectsMissingOrSuspiciouslySmallPiperExecutable() throws Exception {
        Path executable = tempDir.resolve("piper.exe");
        assertFalse(VoiceOutput.isUsableExecutable(executable));

        Files.write(executable, new byte[99_999]);
        assertFalse(VoiceOutput.isUsableExecutable(executable));

        Files.write(executable, new byte[100_000]);
        assertTrue(VoiceOutput.isUsableExecutable(executable));
    }

    @Test
    void splitsLongSpeechIntoBoundedChunksWithoutLosingText() {
        String source = ("Первая фраза. Вторая фраза! Третья фраза? ").repeat(40);

        var chunks = VoiceOutput.splitText(source, 64);

        assertFalse(chunks.isEmpty());
        assertTrue(chunks.stream().allMatch(chunk -> chunk.length() <= 64));
        assertEquals(source.trim().replaceAll("\\s+", " "),
                String.join(" ", chunks).replaceAll("\\s+", " "));
    }

    @Test
    void handlesEmptyAndShortSpeechWithoutCreatingEmptyChunks() {
        assertTrue(VoiceOutput.splitText("   ", 64).isEmpty());
        assertEquals(java.util.List.of("Короткий ответ."), VoiceOutput.splitText("Короткий ответ.", 64));
    }

    @Test
    void keepsChunksWithinLimitWhenSentenceDelimiterFallsAtBoundary() {
        String source = "a".repeat(64) + ". " + "b".repeat(20);

        var chunks = VoiceOutput.splitText(source, 64);

        assertTrue(chunks.stream().allMatch(chunk -> chunk.length() <= 64));
        assertEquals(source, String.join(" ", chunks).replaceAll("\\s+([.!?])", "$1"));
    }

    @Test
    void rejectsNonPositiveSpeechChunkLimit() {
        assertThrows(IllegalArgumentException.class, () -> VoiceOutput.splitText("text", 0));
        assertThrows(IllegalArgumentException.class, () -> VoiceOutput.splitText("text", -1));
    }

    @Test
    void terminatesPiperProcessGracefullyWhenPossible() {
        FakeProcess process = new FakeProcess(false);
        VoiceOutput.terminateSynthesisProcess(process);
        assertFalse(process.isAlive());
        assertFalse(process.forceKilled);
    }

    @Test
    void forceTerminatesPiperProcessWhenGracefulShutdownIsIgnored() {
        FakeProcess process = new FakeProcess(true);
        VoiceOutput.terminateSynthesisProcess(process);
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

    @Test
    void blockedAudioQueueProducerStopsWhenPlaybackHasFailed() throws Exception {
        ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(1);
        queue.add("already queued");
        AtomicBoolean playbackActive = new AtomicBoolean(true);
        Thread stopper = new Thread(() -> {
            try { Thread.sleep(30L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            playbackActive.set(false);
        });
        stopper.start();
        long started = System.nanoTime();

        boolean queued = VoiceOutput.offerWhileActive(queue, "next", playbackActive::get);

        stopper.join();
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertFalse(queued);
        assertTrue(elapsedMillis < 1_000L, "producer should not remain blocked after playback exits");
        assertEquals(1, queue.size());
    }

    @Test
    void audioQueueAcceptsDataWhilePlaybackIsActive() throws Exception {
        ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(1);

        assertTrue(VoiceOutput.offerWhileActive(queue, "audio", () -> true));
        assertEquals("audio", queue.poll());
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
