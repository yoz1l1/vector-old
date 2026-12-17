package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Owns the local llama.cpp server process. The server is bound to loopback only;
 * no LAN listener or external tool access is enabled.
 */
public final class LocalQwenRuntime {
    private static final String HOST = "127.0.0.1";
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_STREAM_CHARS = 1_048_576;
    private static final Object LOCK = new Object();
    private static final Object PROCESS_STATE_LOCK = new Object();
    private static final AtomicBoolean WARMUP_RUNNING = new AtomicBoolean();
    private static final Set<HttpURLConnection> ACTIVE_CONNECTIONS = ConcurrentHashMap.newKeySet();
    private static final ScheduledExecutorService IDLE_MONITOR =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "VECTOR-Qwen-IdleMonitor");
                thread.setDaemon(true);
                return thread;
            });

    private static volatile Process process;
    private static volatile int port;
    private static volatile String expectedModelAlias = "";
    private static volatile long lastActivityMillis;
    private static volatile int activeRequests;
    private static volatile boolean shutdownRequested;
    private static volatile String status = "Qwen не загружена";

    static {
        IDLE_MONITOR.scheduleAtFixedRate(LocalQwenRuntime::unloadIfIdle, 5, 5, TimeUnit.SECONDS);
        // Fallback for abnormal Minecraft shutdowns where CLIENT_STOPPING is not delivered.
        Runtime.getRuntime().addShutdownHook(new Thread(LocalQwenRuntime::shutdown, "VECTOR-Qwen-Shutdown"));
    }

    private LocalQwenRuntime() {}

    public static String getStatus() { return status; }

    public static String getMemoryModeStatus() {
        return process != null && process.isAlive()
                ? "Сервер использует режим загрузки по умолчанию; mlock не включён" : "Режим загрузки по умолчанию";
    }
    public static String getMappedMemoryInfo() {
        return "Используются стандартные параметры загрузки llama.cpp; фактическое потребление RAM зависит от системы и модели.";
    }
    public static String getModelFileStatus() {
        try {
            Path model = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir()
                    .resolve("vector-data").resolve("models")
                    .resolve(Path.of(VectorConfig.localModelFile).getFileName());
            if (!Files.isRegularFile(model)) return "Файл GGUF: не найден";
            double gb = Files.size(model) / (1024.0 * 1024.0 * 1024.0);
            return String.format(java.util.Locale.ROOT, "%.2f ГБ на диске (не равно RAM)", gb);
        } catch (Exception ignored) { return "Размер GGUF: недоступен"; }
    }
    public static long getUnloadAfterMinutes() {
        return VectorConfig.localAdaptiveMemory
                ? Math.max(1L, Math.min(60L, VectorConfig.localIdleUnloadMinutes)) : 0L;
    }
    public static String getIdleStatus() {
        Process current = process;
        if (current == null || !current.isAlive()) return "Сервер остановлен";
        if (activeRequests > 0) return "Выполняется запрос";
        if (!VectorConfig.localAdaptiveMemory) return "Автовыгрузка отключена";
        long elapsed = Math.max(0L, System.currentTimeMillis() - lastActivityMillis);
        long remaining = Math.max(0L, TimeUnit.MINUTES.toMillis(getUnloadAfterMinutes()) - elapsed);
        return String.format(java.util.Locale.ROOT, "До полной выгрузки: %02d:%02d",
                TimeUnit.MILLISECONDS.toMinutes(remaining), TimeUnit.MILLISECONDS.toSeconds(remaining) % 60L);
    }

    /**
     * Starts the local model in the background when the user has selected it.
     * This moves disk loading out of the first voice request; it does not block
     * Minecraft's client thread.
     */
    public static void warmupAsync() {
        if (!VectorConfig.aiEnabled || !VectorConfig.localAiEnabled
                || !"local".equalsIgnoreCase(VectorConfig.aiProvider)
                || !tryAcquireWarmup(WARMUP_RUNNING)) return;
        try {
            Thread warmup = new Thread(() -> {
                try {
                    synchronized (LOCK) {
                        ensureStarted();
                        lastActivityMillis = System.currentTimeMillis();
                    }
                } catch (Exception exception) {
                    if (shutdownRequested) return;
                    status = "Не удалось заранее загрузить Qwen: "
                            + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage());
                } finally {
                    WARMUP_RUNNING.set(false);
                }
            }, "VECTOR-Qwen-Warmup");
            warmup.setDaemon(true);
            warmup.start();
        } catch (RuntimeException | Error startFailure) {
            WARMUP_RUNNING.set(false);
            throw startFailure;
        }
    }

    static boolean tryAcquireWarmup(AtomicBoolean warmupGate) {
        return warmupGate != null && warmupGate.compareAndSet(false, true);
    }

    public static JsonObject chatCompletion(JsonObject request) throws Exception {
        return chatCompletion(request, ignored -> {});
    }

    /**
     * Sends a chat request and forwards streamed content deltas as they arrive.
     * The returned object is normalized to the non-streaming OpenAI response shape
     * so the existing action validator remains the only execution path.
     */
    public static JsonObject chatCompletion(JsonObject request, Consumer<String> onToken) throws Exception {
        return chatCompletion(request, onToken, null);
    }

    static JsonObject chatCompletion(JsonObject request, Consumer<String> onToken,
                                     AIService.PhoneChatRequest cancellation) throws Exception {
        if (cancellation != null) cancellation.checkCancelled();
        synchronized (LOCK) {
            ensureStarted();
            activeRequests++;
            lastActivityMillis = System.currentTimeMillis();
            status = "Qwen генерирует ответ";
        }
        HttpURLConnection connection = null;
        boolean requestSucceeded = false;
        try {
            byte[] data = request.toString().getBytes(StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(baseUrl() + "/v1/chat/completions").openConnection();
            ACTIVE_CONNECTIONS.add(connection);
            if (cancellation != null) cancellation.registerConnection(connection);
            if (shutdownRequested) {
                connection.disconnect();
                throw new IOException("Запрос Qwen отменён: клиент Minecraft завершает работу.");
            }
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(600000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setFixedLengthStreamingMode(data.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(data); }

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                InputStream errorStream = connection.getErrorStream();
                String raw = "";
                if (errorStream != null) {
                    try (InputStream input = errorStream) {
                        raw = new String(readBounded(input, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
                    }
                }
                throw new IOException("Локальная Qwen вернула HTTP " + code + ": "
                        + raw.substring(0, Math.min(raw.length(), 500)));
            }

            boolean streaming = request.has("stream") && request.get("stream").getAsBoolean();
            if (!streaming) {
                byte[] responseBytes;
                try (InputStream input = connection.getInputStream()) {
                    responseBytes = readBounded(input, MAX_RESPONSE_BYTES);
                }
                String raw = new String(responseBytes, StandardCharsets.UTF_8);
                JsonObject parsed = JsonParser.parseString(raw).getAsJsonObject();
                if (!hasValidChatCompletionShape(parsed)) {
                    throw new IOException("Qwen вернула некорректный формат Chat Completions.");
                }
                requestSucceeded = true;
                return parsed;
            }

            StringBuilder generated = new StringBuilder();
            String finishReason = null;
            long[] streamedCharacters = {0L};
            boolean receivedDone = false;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String payload;
                while ((payload = readSseEvent(reader, MAX_STREAM_CHARS, streamedCharacters)) != null) {
                    if (payload.isEmpty()) continue;
                    if ("[DONE]".equals(payload)) {
                        receivedDone = true;
                        break;
                    }
                    JsonObject chunk;
                    try {
                        chunk = JsonParser.parseString(payload).getAsJsonObject();
                    } catch (Exception malformedChunk) {
                        throw new IOException("Qwen прислала некорректный SSE-фрагмент.", malformedChunk);
                    }
                    if (!chunk.has("choices") || !chunk.get("choices").isJsonArray()
                            || chunk.getAsJsonArray("choices").isEmpty()
                            || !chunk.getAsJsonArray("choices").get(0).isJsonObject()) {
                        throw new IOException("Qwen прислала SSE-фрагмент без choices.");
                    }
                    JsonObject streamedChoice = chunk.getAsJsonArray("choices").get(0).getAsJsonObject();
                    if (streamedChoice.has("delta") && streamedChoice.get("delta").isJsonObject()) {
                        JsonObject delta = streamedChoice.getAsJsonObject("delta");
                        if (delta.has("content") && delta.get("content").isJsonPrimitive()
                                && delta.getAsJsonPrimitive("content").isString()) {
                            String token = delta.get("content").getAsString();
                            if (!token.isEmpty()) {
                                generated.append(token);
                                if (onToken != null) onToken.accept(token);
                            }
                        }
                    }
                    if (streamedChoice.has("finish_reason")
                            && !streamedChoice.get("finish_reason").isJsonNull()) {
                        if (!streamedChoice.get("finish_reason").isJsonPrimitive()
                                || !streamedChoice.getAsJsonPrimitive("finish_reason").isString()) {
                            throw new IOException("Qwen прислала некорректный finish_reason.");
                        }
                        finishReason = streamedChoice.get("finish_reason").getAsString();
                    }
                }
            }
            if (!receivedDone) {
                throw new IOException("Потоковый ответ Qwen оборвался до маркера завершения.");
            }
            if (finishReason == null || finishReason.isBlank()) {
                throw new IOException("Qwen завершила SSE-поток без finish_reason; полнота ответа не подтверждена.");
            }
            if (isIncompleteFinishReason(finishReason)) {
                throw new IOException("Qwen остановила генерацию по лимиту токенов; получен неполный JSON-ответ.");
            }
            if (!isSuccessfulFinishReason(finishReason)) {
                throw new IOException("Qwen завершила генерацию с неподдерживаемой причиной: " + finishReason);
            }

            JsonObject message = new JsonObject();
            message.addProperty("content", generated.toString());
            JsonObject choice = new JsonObject();
            choice.add("message", message);
            choice.addProperty("finish_reason", finishReason);
            JsonArray choices = new JsonArray();
            choices.add(choice);
            JsonObject normalized = new JsonObject();
            normalized.add("choices", choices);
            requestSucceeded = true;
            return normalized;
        } finally {
            if (connection != null) {
                ACTIVE_CONNECTIONS.remove(connection);
                connection.disconnect();
                if (cancellation != null) cancellation.clearConnection(connection);
            }
            synchronized (LOCK) {
                activeRequests = Math.max(0, activeRequests - 1);
                lastActivityMillis = System.currentTimeMillis();
                if (process == null) {
                    status = "Qwen остановлена";
                } else if (!process.isAlive()) {
                    int exitCode;
                    try { exitCode = process.exitValue(); }
                    catch (IllegalThreadStateException stillRunning) { exitCode = Integer.MIN_VALUE; }
                    if (exitCode != Integer.MIN_VALUE) {
                        clearProcessIfSame(process);
                        status = "llama.cpp завершился с кодом " + exitCode;
                    }
                } else if (activeRequests == 0) {
                    status = requestCompletionStatus(requestSucceeded);
                }
            }
        }
    }

    static boolean hasValidChatCompletionShape(JsonObject response) {
        if (response == null || !response.has("choices") || !response.get("choices").isJsonArray()) {
            return false;
        }
        JsonArray choices = response.getAsJsonArray("choices");
        if (choices.isEmpty() || !choices.get(0).isJsonObject()) return false;
        JsonObject firstChoice = choices.get(0).getAsJsonObject();
        return firstChoice.has("message") && firstChoice.get("message").isJsonObject();
    }

    static String requestCompletionStatus(boolean requestSucceeded) {
        return requestSucceeded ? "Qwen готова" : "Ошибка запроса Qwen; сервер доступен";
    }

    static boolean shouldStopUnhealthyServer(int activeRequestCount) {
        return activeRequestCount <= 0;
    }

    static boolean isSuccessfulFinishReason(String finishReason) {
        return "stop".equalsIgnoreCase(finishReason);
    }

    static boolean isIncompleteFinishReason(String finishReason) {
        return "length".equalsIgnoreCase(finishReason) || "max_tokens".equalsIgnoreCase(finishReason);
    }

    /** Reads one SSE line, accepting LF, CRLF and CR without unbounded allocation. */
    static String readBoundedLine(BufferedReader reader, int maximumCharacters) throws IOException {
        if (reader == null || maximumCharacters < 1) {
            throw new IllegalArgumentException("Invalid bounded-line arguments.");
        }
        StringBuilder line = new StringBuilder(Math.min(maximumCharacters, 256));
        int value;
        while ((value = reader.read()) != -1) {
            if (value == '\n') return line.toString();
            if (value == '\r') {
                reader.mark(1);
                int next = reader.read();
                if (next != '\n' && next != -1) reader.reset();
                return line.toString();
            }
            if (line.length() >= maximumCharacters) {
                throw new IOException("Строка потокового ответа Qwen превышает допустимый размер.");
            }
            line.append((char) value);
        }
        return line.length() == 0 ? null : line.toString();
    }

    /**
     * Reads one complete Server-Sent Event. Multiple data fields are joined as
     * required by SSE; comments and non-data fields are ignored. All wire text,
     * including comments and metadata, remains subject to the total size limit.
     */
    static String readSseEvent(BufferedReader reader, int maximumCharacters,
                               long[] consumedCharacters) throws IOException {
        if (reader == null || maximumCharacters < 1 || consumedCharacters == null
                || consumedCharacters.length == 0) {
            throw new IllegalArgumentException("Invalid SSE event arguments.");
        }
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        String line;
        while ((line = readBoundedLine(reader, maximumCharacters)) != null) {
            // Count two terminator characters conservatively so CRLF cannot exceed the wire budget.
            consumedCharacters[0] += line.length() + 2L;
            if (consumedCharacters[0] > maximumCharacters) {
                throw new IOException("Потоковый ответ Qwen превысил допустимый размер 1 МиБ.");
            }
            if (line.isEmpty()) return hasData ? data.toString() : "";
            if (line.startsWith(":")) continue;
            int separator = line.indexOf(':');
            String field = separator < 0 ? line : line.substring(0, separator);
            if (!"data".equals(field)) continue;
            String value = separator < 0 ? "" : line.substring(separator + 1);
            if (value.startsWith(" ")) value = value.substring(1);
            if (hasData) data.append('\n');
            data.append(value);
            hasData = true;
            if (data.length() > maximumCharacters) {
                throw new IOException("SSE-событие Qwen превышает допустимый размер.");
            }
        }
        if (hasData) {
            throw new IOException("SSE-событие Qwen оборвалось до разделителя завершения.");
        }
        return null;
    }

    /** Reads a local inference response without allowing unbounded heap growth. */
    static byte[] readBounded(InputStream input, int maximumBytes) throws IOException {
        if (input == null || maximumBytes < 1) throw new IllegalArgumentException("Invalid bounded-read arguments.");
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(maximumBytes, 8192));
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > maximumBytes - total) {
                throw new IOException("Ответ локальной Qwen превышает допустимый размер 4 МиБ.");
            }
            output.write(buffer, 0, count);
            total += count;
        }
        return output.toByteArray();
    }

    static Path resolveModelPath(Path modelsDirectory, String configuredFile) throws IOException {
        if (configuredFile == null || configuredFile.isBlank()) {
            throw new IOException("Имя файла локальной модели не задано.");
        }
        try {
            Path configured = Path.of(configuredFile);
            Path fileName = configured.getFileName();
            if (configured.isAbsolute() || configured.getNameCount() != 1
                    || configuredFile.indexOf('/') >= 0 || configuredFile.indexOf('\\') >= 0
                    || fileName == null
                    || !fileName.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".gguf")) {
                throw new IOException("Укажи только имя GGUF-файла без пути к каталогам.");
            }
            Path root = modelsDirectory.toAbsolutePath().normalize();
            Path resolved = root.resolve(fileName).normalize();
            if (!resolved.getParent().equals(root)) {
                throw new IOException("Недопустимый путь к файлу локальной модели.");
            }
            return resolved;
        } catch (java.nio.file.InvalidPathException invalid) {
            throw new IOException("Недопустимое имя файла локальной модели.", invalid);
        }
    }

    private static void ensureStarted() throws Exception {
        synchronized (LOCK) {
            if (shutdownRequested) {
                throw new IOException("Локальная Qwen не запускается: клиент Minecraft завершает работу.");
            }
            if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("vector")) {
                throw new IOException("VECTOR не загружен; локальный ИИ запускать нельзя");
            }
            if (!VectorConfig.aiEnabled || !VectorConfig.localAiEnabled
                    || !"local".equalsIgnoreCase(VectorConfig.aiProvider)) {
                throw new IOException("Локальный ИИ VECTOR отключён в настройках");
            }
            if (process != null && process.isAlive()) {
                if (isHealthy()) {
                    status = activeRequests > 0 ? "Qwen генерирует ответ" : "Qwen готова";
                    return;
                }
                // A transient health-probe failure must not kill a server that
                // is still serving an in-flight completion request.
                if (!shouldStopUnhealthyServer(activeRequests)) {
                    status = "Qwen временно не отвечает; активный запрос не прерывается";
                    throw new IOException("Локальная Qwen временно не прошла проверку готовности; "
                            + "повторный запуск отложен до завершения активного запроса.");
                }
                stopProcess();
            }

            Path gameDir = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
            Path dataDir = gameDir.resolve("vector-data");
            Path runtimeDir = dataDir.resolve("runtime");
            Path modelsDir = dataDir.resolve("models");
            Path model = resolveModelPath(modelsDir, VectorConfig.localModelFile);
            // Do not launch an executable or load a GGUF merely because it exists
            // and has a plausible size. Re-check the pinned runtime and model hashes
            // at the trust boundary immediately before starting the local server.
            if (!LocalQwenInstaller.isRuntimeVerified(runtimeDir)) {
                status = "Runtime llama.cpp не прошёл проверку целостности";
                throw new IOException("Локальный runtime отсутствует или изменён. Переустанови llama.cpp.");
            }
            if (!LocalQwenInstaller.isVerifiedModel(model)) {
                status = "Модель Qwen не прошла проверку SHA-256";
                throw new IOException("Файл GGUF отсутствует или не совпадает с проверенной моделью.");
            }
            String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            String executableName = os.contains("win") ? "llama-server.exe" : "llama-server";
            Path executable = runtimeDir.resolve(executableName);
            if (!Files.isRegularFile(executable) && Files.isDirectory(runtimeDir)) {
                Path fallbackExecutable = executable;
                try (var paths = Files.walk(runtimeDir)) {
                    executable = paths.filter(path -> Files.isRegularFile(path)
                            && path.getFileName().toString().equalsIgnoreCase(executableName))
                            .findFirst().orElse(fallbackExecutable);
                }
            }

            if (!Files.isRegularFile(executable) || Files.size(executable) < 100_000L) {
                status = "Не найден или повреждён " + executableName;
                throw new IOException("Не найден или повреждён локальный движок: " + executable
                        + ". Переустанови runtime llama.cpp.");
            }
            if (!Files.isRegularFile(model) || Files.size(model) < 1_000_000L) {
                status = "Модель Qwen не установлена или повреждена";
                throw new IOException("Не найдена или слишком мала модель: " + model
                        + ". Проверь GGUF-файл в vector-data/models.");
            }

            Files.createDirectories(dataDir.resolve("logs"));
            Path log = dataDir.resolve("logs").resolve("llama-server.log");
            // Leave CPU capacity for Minecraft, audio, and the operating system.
            // Cap inference threads to avoid saturating high-core-count machines.
            int cpuThreads = Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() - 1));
            String modelAlias = "vector-" + UUID.randomUUID();
            expectedModelAlias = modelAlias;
            ProcessBuilder builder = new ProcessBuilder(
                    executable.toAbsolutePath().toString(),
                    "--alias", modelAlias,
                    "--model", model.toAbsolutePath().toString(),
                    "--ctx-size", Integer.toString(Math.max(2048, Math.min(8192, VectorConfig.localContextTokens))),
                    "--host", HOST,
                    "--port", Integer.toString(port = findAvailablePort()),
                    "--parallel", "1",
                    "--threads", Integer.toString(cpuThreads),
                    "--threads-batch", Integer.toString(cpuThreads),
                    "--batch-size", "256",
                    "--ubatch-size", "128",
                    "--n-gpu-layers", "0"
            );
            builder.directory(dataDir.toFile());
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
            if (shutdownRequested) {
                port = 0;
                throw new IOException("Запуск Qwen отменён: клиент Minecraft завершает работу.");
            }
            status = "Запуск Qwen...";
            Process started;
            try {
                started = builder.start();
            } catch (IOException launchFailure) {
                port = 0;
                expectedModelAlias = "";
                status = "Не удалось запустить llama.cpp";
                throw new IOException("Не удалось запустить локальный движок llama.cpp: "
                        + launchFailure.getMessage(), launchFailure);
            }
            registerProcess(started);
            lastActivityMillis = System.currentTimeMillis();
            if (shutdownRequested) {
                stopProcess(started);
                throw new IOException("Запуск Qwen отменён: клиент Minecraft завершает работу.");
            }

            long deadline = System.currentTimeMillis() + 120000L;
            try {
                while (System.currentTimeMillis() < deadline) {
                    if (shutdownRequested) {
                        stopProcess();
                        throw new IOException("Запуск Qwen отменён: клиент Minecraft завершает работу.");
                    }
                    if (!started.isAlive()) {
                        int exit = started.exitValue();
                        clearProcessIfSame(started);
                        status = "llama.cpp завершился с кодом " + exit;
                        throw new IOException("llama.cpp завершился с кодом " + exit
                                + ". Подробности: " + log);
                    }
                    if (isHealthy() && !shutdownRequested && process == started) {
                        status = "Qwen готова";
                        return;
                    }
                    Thread.sleep(500L);
                }
            } catch (InterruptedException interrupted) {
                stopProcess(started);
                status = "Запуск Qwen прерван";
                Thread.currentThread().interrupt();
                throw interrupted;
            }
            stopProcess(started);
            status = "Тайм-аут запуска Qwen";
            throw new IOException("Qwen не запустилась за 120 секунд. Проверь лог: " + log);
        }
    }

    private static String baseUrl() {
        int currentPort = port;
        if (currentPort < 1 || currentPort > 65535) return "http://" + HOST + ":1";
        return "http://" + HOST + ":" + currentPort;
    }

    static int findAvailablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(HOST))) {
            socket.setReuseAddress(false);
            return socket.getLocalPort();
        }
    }

    private static boolean isHealthy() {
        if (port < 1 || expectedModelAlias.isBlank()) return false;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(baseUrl() + "/v1/models").openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(700);
            connection.setReadTimeout(700);
            if (connection.getResponseCode() != 200) return false;
            String response;
            try (InputStream input = connection.getInputStream()) {
                response = new String(readBounded(input, 64 * 1024), StandardCharsets.UTF_8);
            }
            return isExpectedModelResponse(response, expectedModelAlias);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static boolean isExpectedModelResponse(String response, String expectedAlias) {
        if (response == null || expectedAlias == null || expectedAlias.isBlank()) return false;
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonArray()) return false;
            JsonArray models = root.getAsJsonArray("data");
            for (int i = 0; i < models.size(); i++) {
                if (!models.get(i).isJsonObject()) continue;
                JsonObject model = models.get(i).getAsJsonObject();
                if (model.has("id") && model.get("id").isJsonPrimitive()
                        && model.getAsJsonPrimitive("id").isString()
                        && expectedAlias.equals(model.get("id").getAsString())) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException malformed) {
            return false;
        }
    }

    private static void unloadIfIdle() {
        synchronized (LOCK) {
            if (process == null) return;
            if (!process.isAlive()) {
                int exitCode;
                try { exitCode = process.exitValue(); }
                catch (IllegalThreadStateException ignored) { return; }
                clearProcessIfSame(process);
                status = "llama.cpp завершился с кодом " + exitCode;
                return;
            }
            if (activeRequests > 0) return;
            if (!VectorConfig.aiEnabled || !VectorConfig.localAiEnabled
                    || !"local".equalsIgnoreCase(VectorConfig.aiProvider)) {
                stopProcess();
                status = "Qwen остановлена: локальный ИИ отключён";
                return;
            }
            if (!VectorConfig.localAdaptiveMemory) return;
            long idleMillis = TimeUnit.MINUTES.toMillis(getUnloadAfterMinutes());
            if (System.currentTimeMillis() - lastActivityMillis >= idleMillis) {
                stopProcess();
                status = "Qwen выгружена после длительного бездействия";
            }
        }
    }

    private static void registerProcess(Process started) {
        synchronized (PROCESS_STATE_LOCK) {
            process = started;
        }
    }

    private static void clearProcessIfSame(Process expected) {
        synchronized (PROCESS_STATE_LOCK) {
            if (process != expected) return;
            process = null;
            port = 0;
            expectedModelAlias = "";
        }
    }

    private static void stopProcess() {
        Process current;
        synchronized (PROCESS_STATE_LOCK) {
            current = process;
            process = null;
            port = 0;
            expectedModelAlias = "";
        }
        terminateServerProcess(current);
    }

    private static void stopProcess(Process expected) {
        if (expected == null) return;
        clearProcessIfSame(expected);
        terminateServerProcess(expected);
    }

    /**
     * Reap llama.cpp after requesting shutdown. Waiting after force-kill avoids
     * starting a replacement while the previous native process still owns its
     * model files or listening socket.
     */
    static void terminateServerProcess(Process current) {
        if (current == null || !current.isAlive()) return;
        current.destroy();
        if (!waitForProcessExit(current, 2, TimeUnit.SECONDS)) {
            current.destroyForcibly();
            waitForProcessExit(current, 2, TimeUnit.SECONDS);
        }
    }

    private static boolean waitForProcessExit(Process process, long timeout, TimeUnit unit) {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        boolean interrupted = false;
        try {
            while (process.isAlive()) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) break;
                try {
                    if (process.waitFor(remaining, TimeUnit.NANOSECONDS)) break;
                } catch (InterruptedException exception) {
                    interrupted = true;
                }
            }
            return !process.isAlive();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }



    public static void shutdown() {
        // Do not wait for LOCK: startup may be waiting for llama.cpp readiness
        // for up to 120 seconds while holding it. Signal cancellation first,
        // then terminate the child process immediately.
        shutdownRequested = true;
        for (HttpURLConnection connection : ACTIVE_CONNECTIONS) {
            try { connection.disconnect(); } catch (Exception ignored) {}
        }
        stopProcess();
        status = "Qwen остановлена";
    }
}
