package dev.vector;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Explicit, background installer for the pinned CPU-only llama.cpp runtime and Qwen GGUF.
 * Downloads are verified before activation; the server itself is never started by this class.
 */
public final class LocalQwenInstaller {
    private static final String MODEL_FILE = "Qwen3-4B-Q4_K_M.gguf";
    private static final String MODEL_URL =
            "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/" + MODEL_FILE;
    private static final String MODEL_SHA256 =
            "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5";
    private static final String RUNTIME_URL =
            "https://github.com/ggml-org/llama.cpp/releases/download/b13105/llama-b13105-bin-win-cpu-x64.zip";
    private static final String RUNTIME_SHA256 =
            "8ee63af57810d28f7368638889567e5b46a9f255d32b14759a9811da2381e07a";
    private static final long MODEL_MAX_BYTES = 3L * 1024L * 1024L * 1024L;
    private static final long INSTALL_STORAGE_CAP = 5L * 1024L * 1024L * 1024L;
    private static final long RUNTIME_MAX_BYTES = 100L * 1024L * 1024L;
    private static final long EXTRACTED_RUNTIME_MAX_BYTES = 250L * 1024L * 1024L;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile String status = "Установка не запускалась";

    private LocalQwenInstaller() {}

    public static String getStatus() { return status; }
    public static boolean isRunning() { return RUNNING.get(); }
    public static boolean isInstalled() {
        Path dataDir = FabricLoader.getInstance().getGameDir().resolve("vector-data");
        Path model = dataDir.resolve("models").resolve(MODEL_FILE);
        Path marker = dataDir.resolve(".qwen-installed");
        try {
            if (!Files.isRegularFile(marker) || !isVerifiedModel(model)) return false;
            String expected = MODEL_SHA256 + "\n" + RUNTIME_SHA256;
            if (!Files.readString(marker).equals(expected)) return false;
            return isRuntimeVerified(dataDir.resolve("runtime"));
        } catch (IOException ignored) {
            return false;
        }
    }

    public static boolean startInstall() {
        if (!FabricLoader.getInstance().isModLoaded("vector")) {
            status = "VECTOR не загружен";
            return false;
        }
        if (!RUNNING.compareAndSet(false, true)) return false;
        Thread worker = new Thread(() -> {
            try {
                install();
                status = "ГОТОВО: runtime и модель проверены";
            } catch (Exception exception) {
                status = "ОШИБКА: " + shortMessage(exception.getMessage());
                System.err.println("[VECTOR] Local Qwen install failed: " + exception);
            } finally {
                RUNNING.set(false);
            }
        }, "VECTOR-Qwen-Installer");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    private static void install() throws Exception {
        if (!FabricLoader.getInstance().isModLoaded("vector")) {
            throw new IOException("Установка Гвена доступна только при загруженном моде VECTOR");
        }
        Path dataDir = FabricLoader.getInstance().getGameDir().resolve("vector-data");
        Path runtimeDir = dataDir.resolve("runtime");
        Path modelsDir = dataDir.resolve("models");
        Path model = modelsDir.resolve(MODEL_FILE);
        Files.createDirectories(dataDir);
        Files.createDirectories(modelsDir);
        Path installMarker = dataDir.resolve(".qwen-installed");
        // Keep the previous install marker until every replacement component
        // has been downloaded, verified, and activated successfully.

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win") || !(arch.equals("amd64") || arch.equals("x86_64"))) {
            throw new IOException("Автоустановка сейчас поддерживает только Windows x64 CPU");
        }

        recoverRuntime(dataDir, runtimeDir);
        if (!isRuntimeVerified(runtimeDir)) {
            installRuntime(dataDir, runtimeDir);
        } else {
            status = "Runtime уже проверен";
        }

        if (!isVerifiedModel(model)) {
            Path temp = modelsDir.resolve(MODEL_FILE + ".part");
            Files.deleteIfExists(temp);
            // Keep the previous model until the replacement has downloaded and
            // passed its SHA-256 check. Account for the file being replaced when
            // enforcing the storage budget, without deleting the working copy.
            long existingModelBytes = Files.isRegularFile(model) ? Files.size(model) : 0L;
            long baseline = Math.max(0L, directorySize(dataDir) - existingModelBytes);
            status = "Загрузка Qwen: 0%";
            try {
                download(MODEL_URL, temp, MODEL_MAX_BYTES, baseline, dataDir,
                        "Загрузка Qwen", MODEL_SHA256);
                moveAtomic(temp, model);
            } catch (Exception exception) {
                Files.deleteIfExists(temp);
                throw exception;
            }
        } else {
            status = "Модель Qwen уже проверена";
        }

        if (!isVerifiedModel(model)) throw new IOException("SHA-256 модели не совпал");
        Path markerTemp = dataDir.resolve(".qwen-installed.part");
        Files.writeString(markerTemp, MODEL_SHA256 + "\n" + RUNTIME_SHA256);
        moveAtomic(markerTemp, installMarker);
        VectorConfig.localModelFile = MODEL_FILE;
        VectorConfig.aiProvider = "local";
        VectorConfig.localAiEnabled = true;
        VectorConfig.aiEnabled = true;
        VectorConfig.save();
    }

    private static void installRuntime(Path dataDir, Path runtimeDir) throws Exception {
        Path archive = dataDir.resolve("llama-runtime.zip.part");
        Path staging = dataDir.resolve("runtime.installing");
        deleteTree(staging);
        Files.deleteIfExists(archive);
        long baseline = directorySize(dataDir);
        status = "Загрузка llama.cpp: 0%";
        try {
            download(RUNTIME_URL, archive, RUNTIME_MAX_BYTES, baseline, dataDir,
                    "Загрузка llama.cpp", RUNTIME_SHA256);
            status = "Распаковка llama.cpp...";
            Files.createDirectories(staging);
            long expanded = extractZipSafely(archive, staging, baseline + Files.size(archive), dataDir);
            if (expanded <= 0 || expanded > EXTRACTED_RUNTIME_MAX_BYTES) {
                throw new IOException("Неожиданный размер runtime");
            }
            Path executable = findExecutable(staging, "llama-server.exe");
            if (executable == null) throw new IOException("В архиве не найден llama-server.exe");
            String executableSha256 = sha256(executable);

            // A stale invalid backup may remain after a previous failed recovery.
            // A verified backup has already been restored by recoverRuntime().
            Path backup = dataDir.resolve("runtime.previous");
            if (Files.exists(backup)) deleteTree(backup);

            // Stage the replacement beside the live runtime. Keep the current
            // runtime until the new copy has been activated and checked.
            boolean backedUp = false;
            try {
                if (Files.exists(runtimeDir)) {
                    moveAtomic(runtimeDir, backup);
                    backedUp = true;
                }
                moveAtomic(staging, runtimeDir);
                Files.writeString(runtimeDir.resolve(".vector-runtime.sha256"),
                        RUNTIME_SHA256 + "\n" + executableSha256);
                if (!isRuntimeVerified(runtimeDir)) {
                    throw new IOException("Новая копия runtime не прошла проверку");
                }
            } catch (Exception activationFailure) {
                try {
                    if (Files.exists(runtimeDir)) deleteTree(runtimeDir);
                } catch (Exception cleanupFailure) {
                    activationFailure.addSuppressed(cleanupFailure);
                }
                if (backedUp && Files.exists(backup)) {
                    try {
                        moveAtomic(backup, runtimeDir);
                    } catch (Exception restoreFailure) {
                        activationFailure.addSuppressed(restoreFailure);
                    }
                }
                throw activationFailure;
            }

            // Backup cleanup is post-commit housekeeping: failure here must not
            // roll back a verified runtime or report a failed installation.
            if (backedUp) {
                try {
                    deleteTree(backup);
                } catch (IOException cleanupFailure) {
                    System.err.println("[VECTOR] Runtime installed; old backup remains at "
                            + backup + ": " + cleanupFailure.getMessage());
                }
            }
            Files.deleteIfExists(archive);
        } catch (Exception exception) {
            Files.deleteIfExists(archive);
            deleteTree(staging);
            throw exception;
        }
    }

    static void recoverRuntime(Path dataDir, Path runtimeDir) throws IOException {
        Path backup = dataDir.resolve("runtime.previous");
        boolean liveVerified = isRuntimeVerified(runtimeDir);
        boolean backupVerified = isRuntimeVerified(backup);

        if (liveVerified) {
            if (Files.exists(backup)) deleteTree(backup);
            return;
        }
        if (backupVerified) {
            if (Files.exists(runtimeDir)) deleteTree(runtimeDir);
            moveAtomic(backup, runtimeDir);
        }
        // Never discard an unverified backup automatically. It may be the only
        // remaining copy worth inspecting after an interrupted filesystem operation.
    }

    private static void download(String source, Path target, long maxBytes, long baseline,
                                 Path dataDir, String label, String expectedSha) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(source).openConnection();
        boolean verified = false;
        try {
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "VECTOR-Minecraft-Mod");
            connection.setRequestProperty("Accept-Encoding", "identity");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code + " при загрузке");
            long contentLength = connection.getContentLengthLong();
            if (contentLength > maxBytes) throw new IOException("Файл превышает допустимый размер");
            if (contentLength > 0 && baseline + contentLength > storageLimitBytes()) {
                throw new IOException("Недостаточно места в лимите VECTOR 5 ГБ");
            }

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            long lastUpdate = 0;
            try (InputStream input = connection.getInputStream();
                 OutputStream output = Files.newOutputStream(target)) {
                byte[] buffer = new byte[1024 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes || baseline + total > storageLimitBytes()) {
                        throw new IOException("Превышен лимит размера или хранилища");
                    }
                    output.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    if (total - lastUpdate >= 8L * 1024L * 1024L) {
                        lastUpdate = total;
                        String progress = contentLength > 0
                                ? Math.min(99, (int)(total * 100L / contentLength)) + "%"
                                : formatMb(total) + " МБ";
                        status = label + ": " + progress;
                    }
                }
            }
            if (contentLength > 0 && total != contentLength) {
                throw new IOException("Загрузка оборвалась: размер не совпал");
            }
            String actual = toHex(digest.digest());
            if (!actual.equalsIgnoreCase(expectedSha)) {
                throw new IOException("SHA-256 не совпал; файл удалён");
            }
            verified = true;
        } finally {
            connection.disconnect();
            if (!verified) {
                try {
                    Files.deleteIfExists(target);
                } catch (IOException cleanupFailure) {
                    System.err.println("[VECTOR] Не удалось удалить неполную загрузку "
                            + target + ": " + cleanupFailure.getMessage());
                }
            }
        }
    }

    private static long extractZipSafely(Path archive, Path target, long baseline, Path dataDir) throws IOException {
        long expanded = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > 4096) throw new IOException("Слишком много файлов в runtime-архиве");
                Path output = target.resolve(entry.getName()).normalize();
                if (!output.startsWith(target.normalize())) throw new IOException("Недопустимый путь в ZIP");
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                } else {
                    Files.createDirectories(output.getParent());
                    try (OutputStream stream = Files.newOutputStream(output)) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            expanded += read;
                            if (expanded > EXTRACTED_RUNTIME_MAX_BYTES
                                    || baseline + expanded > storageLimitBytes()) {
                                throw new IOException("Распакованный runtime превышает лимит хранилища");
                            }
                            stream.write(buffer, 0, read);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
        return expanded;
    }

    private static boolean isVerifiedModel(Path model) {
        return hasSha256(model, MODEL_SHA256);
    }

    static boolean hasSha256(Path file, String expectedSha256) {
        if (!Files.isRegularFile(file) || expectedSha256 == null
                || !expectedSha256.matches("(?i)[0-9a-f]{64}")) return false;
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1024 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            return toHex(digest.digest()).equalsIgnoreCase(expectedSha256);
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean isRuntimeVerified(Path runtimeDir) {
        Path marker = runtimeDir.resolve(".vector-runtime.sha256");
        try {
            Path executable = findExecutable(runtimeDir, "llama-server.exe");
            if (!Files.isRegularFile(marker) || executable == null
                    || Files.size(executable) < 100_000L) return false;
            String[] values = Files.readString(marker).split("\\R", -1);
            return values.length == 2 && RUNTIME_SHA256.equals(values[0])
                    && hasSha256(executable, values[1]);
        } catch (IOException ignored) {
            return false;
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return toHex(digest.digest());
    }

    private static Path findExecutable(Path root, String name) throws IOException {
        if (!Files.isDirectory(root)) return null;
        try (var paths = Files.walk(root)) {
            return paths.filter(path -> Files.isRegularFile(path)
                    && path.getFileName().toString().equalsIgnoreCase(name)).findFirst().orElse(null);
        }
    }

    private static long storageLimitBytes() {
        return Math.min(INSTALL_STORAGE_CAP, VectorConfig.localStorageLimitBytes);
    }

    private static long directorySize(Path root) throws IOException {
        if (!Files.exists(root)) return 0;
        try (var paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile).mapToLong(path -> {
                try { return Files.size(path); } catch (IOException ignored) { return 0; }
            }).sum();
        }
    }

    private static void moveAtomic(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }

    private static String formatMb(long bytes) { return Long.toString(bytes / (1024L * 1024L)); }

    private static String shortMessage(String message) {
        if (message == null || message.isBlank()) return "неизвестная ошибка";
        return message.length() > 110 ? message.substring(0, 107) + "..." : message;
    }
}
