package dev.vector;

import com.google.gson.Gson;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.Locale;

/**
 * Creates the fixed VECTOR worker command. No executable, arguments, classpath,
 * working directory, or environment value is read from an extension manifest.
 */
public final class VectorExtensionWorkerProcessLauncher
        implements VectorExtensionWorkerSupervisor.WorkerLauncher {
    static final long MAX_STDERR_LOG_BYTES = 1024L * 1024L;
    private final Path gameDirectory;

    public VectorExtensionWorkerProcessLauncher(Path gameDirectory) {
        this.gameDirectory = gameDirectory.toAbsolutePath().normalize();
    }

    @Override
    public VectorExtensionWorkerSupervisor.WorkerProcess launch(String trustedExtensionId) throws Exception {
        if (trustedExtensionId == null || !trustedExtensionId.matches("[a-z][a-z0-9_-]{2,47}")) {
            throw new IOException("Некорректный ID расширения.");
        }

        Path javaExecutable = Path.of(System.getProperty("java.home"), "bin",
                isWindows() ? "java.exe" : "java").toAbsolutePath().normalize();
        if (!Files.isRegularFile(javaExecutable)) {
            throw new IOException("Не найден исполняемый файл Java текущего runtime.");
        }

        String classpath = workerClasspath();
        Path realGameDirectory = gameDirectory.toRealPath();
        Path vectorDataRoot = gameDirectory.resolve("vector-data").normalize();
        if (Files.isSymbolicLink(vectorDataRoot)) {
            throw new IOException("Каталог vector-data не может быть символической ссылкой.");
        }
        Files.createDirectories(vectorDataRoot);
        Path realVectorDataRoot = vectorDataRoot.toRealPath();
        if (!realVectorDataRoot.startsWith(realGameDirectory)
                || !realVectorDataRoot.equals(realGameDirectory.resolve("vector-data"))) {
            throw new IOException("Каталог vector-data выходит за пределы хранилища игры.");
        }

        Path workersRoot = realVectorDataRoot.resolve("workers");
        if (Files.isSymbolicLink(workersRoot)) {
            throw new IOException("Каталог workers не может быть символической ссылкой.");
        }
        Files.createDirectories(workersRoot);
        Path realWorkersRoot = workersRoot.toRealPath();
        if (!realWorkersRoot.equals(realVectorDataRoot.resolve("workers"))) {
            throw new IOException("Каталог workers подменён или выходит за пределы vector-data.");
        }

        Path workingDirectory = realWorkersRoot.resolve(trustedExtensionId);
        if (Files.isSymbolicLink(workingDirectory)) {
            throw new IOException("Рабочий каталог расширения не может быть символической ссылкой.");
        }
        Files.createDirectories(workingDirectory);
        Path realWorkingDirectory = workingDirectory.toRealPath();
        if (!realWorkingDirectory.equals(realWorkersRoot.resolve(trustedExtensionId))) {
            throw new IOException("Рабочий каталог worker подменён.");
        }
        Path temporaryDirectory = realWorkingDirectory.resolve("tmp");
        Files.createDirectories(temporaryDirectory);
        Path realTemporaryDirectory = temporaryDirectory.toRealPath();
        if (!realTemporaryDirectory.startsWith(realWorkingDirectory)) {
            throw new IOException("Временный каталог worker выходит за пределы его рабочей папки.");
        }

        Path errorLog = realWorkingDirectory.resolve("worker-stderr.log");
        if (Files.isSymbolicLink(errorLog)) throw new IOException("Файл журнала worker не может быть символической ссылкой.");
        ProcessBuilder builder = new ProcessBuilder(
                javaExecutable.toString(),
                "-Xms16m", "-Xmx64m", "-XX:ActiveProcessorCount=1",
                "-Dfile.encoding=UTF-8", "-Djava.io.tmpdir=" + realTemporaryDirectory,
                "-cp", classpath,
                VectorExtensionWorkerMain.class.getName(),
                trustedExtensionId
        );
        builder.directory(realWorkingDirectory.toFile());
        // Preserve only variables required by the host OS/runtime. No model/API keys are inherited.
        Map<String, String> inherited = builder.environment();
        Map<String, String> safeEnvironment = new HashMap<>();
        Set<String> allowedEnvironment = Set.of("SYSTEMROOT", "WINDIR", "TEMP", "TMP", "HOME",
                "USERPROFILE", "APPDATA", "LOCALAPPDATA");
        for (Map.Entry<String, String> variable : inherited.entrySet()) {
            if (allowedEnvironment.contains(variable.getKey().toUpperCase(Locale.ROOT))) {
                safeEnvironment.put(variable.getKey(), variable.getValue());
            }
        }
        inherited.clear();
        inherited.putAll(safeEnvironment);

        Process process = builder.start();
        return new SystemWorkerProcess(process, errorLog);
    }

    private static String workerClasspath() throws IOException {
        try {
            Path modLocation = Path.of(VectorExtensionWorkerMain.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            Path gsonLocation = Path.of(Gson.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            return modLocation + File.pathSeparator + gsonLocation;
        } catch (URISyntaxException | NullPointerException exception) {
            throw new IOException("Не удалось определить classpath из доверенных классов VECTOR.", exception);
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    /**
     * Copies all stderr bytes out of the pipe so the worker can never block on a
     * full OS pipe, but persists no more than the configured disk budget.
     * Returns true when bytes had to be discarded.
     */
    static boolean copyBounded(InputStream input, OutputStream output, long maxBytes) throws IOException {
        if (input == null || output == null || maxBytes < 0) throw new IllegalArgumentException("Invalid bounded copy");
        byte[] buffer = new byte[4096];
        long written = 0;
        boolean truncated = false;
        int count;
        while ((count = input.read(buffer)) != -1) {
            int allowed = (int) Math.min(count, Math.max(0L, maxBytes - written));
            if (allowed > 0) {
                output.write(buffer, 0, allowed);
                written += allowed;
            }
            if (allowed < count) truncated = true;
        }
        output.flush();
        return truncated;
    }

    private static final class SystemWorkerProcess implements VectorExtensionWorkerSupervisor.WorkerProcess {
        private final Process process;

        private SystemWorkerProcess(Process process, Path errorLog) throws IOException {
            this.process = process;
            Thread stderrDrainer = new Thread(() -> {
                final OutputStream output;
                try {
                    output = Files.newOutputStream(errorLog,
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException unavailableLog) {
                    // Even when disk logging fails, keep draining stderr to avoid blocking the child.
                    try (InputStream input = process.getErrorStream()) {
                        input.transferTo(OutputStream.nullOutputStream());
                    } catch (IOException ignored) { }
                    return;
                }
                try (InputStream input = process.getErrorStream(); output) {
                    copyBounded(input, output, MAX_STDERR_LOG_BYTES);
                } catch (IOException ignored) {
                    // Stderr is diagnostic only; it must not affect process lifecycle.
                }
            }, "VECTOR-worker-stderr");
            stderrDrainer.setDaemon(true);
            stderrDrainer.start();
        }

        @Override public boolean isAlive() { return process.isAlive(); }
        @Override public int exitValue() { return process.exitValue(); }

        @Override public void destroy() {
            process.toHandle().descendants().forEach(handle -> {
                try { handle.destroy(); } catch (RuntimeException ignored) { }
            });
            process.destroy();
        }

        @Override public void destroyForcibly() {
            process.toHandle().descendants().forEach(handle -> {
                try { handle.destroyForcibly(); } catch (RuntimeException ignored) { }
            });
            process.destroyForcibly();
        }

        @Override public InputStream stdout() { return process.getInputStream(); }
        @Override public OutputStream stdin() { return process.getOutputStream(); }
    }
}
