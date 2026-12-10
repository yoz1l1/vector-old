package dev.vector;

import com.google.gson.Gson;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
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
        Path workingDirectory = gameDirectory.resolve("vector-data").resolve("workers")
                .resolve(trustedExtensionId).normalize();
        Path workersRoot = gameDirectory.resolve("vector-data").resolve("workers").normalize();
        if (!workingDirectory.startsWith(workersRoot)) throw new IOException("Недопустимый каталог worker.");
        Files.createDirectories(workersRoot);
        Files.createDirectories(workingDirectory);
        Path realGameDirectory = gameDirectory.toRealPath();
        Path realWorkersRoot = workersRoot.toRealPath();
        Path realWorkingDirectory = workingDirectory.toRealPath();
        if (!realWorkersRoot.startsWith(realGameDirectory)
                || !realWorkingDirectory.startsWith(realWorkersRoot)) {
            throw new IOException("Каталог worker выходит за пределы хранилища VECTOR.");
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
        builder.redirectError(ProcessBuilder.Redirect.appendTo(errorLog.toFile()));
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
        return new SystemWorkerProcess(process);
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

    private static final class SystemWorkerProcess implements VectorExtensionWorkerSupervisor.WorkerProcess {
        private final Process process;

        private SystemWorkerProcess(Process process) { this.process = process; }
        @Override public boolean isAlive() { return process.isAlive(); }
        @Override public int exitValue() { return process.exitValue(); }
        @Override public void destroy() { process.destroy(); }
        @Override public void destroyForcibly() { process.destroyForcibly(); }
        @Override public java.io.InputStream stdout() { return process.getInputStream(); }
        @Override public java.io.OutputStream stdin() { return process.getOutputStream(); }
    }
}
