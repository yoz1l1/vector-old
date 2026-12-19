package dev.vector;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.BlockingQueue;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Local Piper TTS. The legacy standalone Windows build is used so no Python
 * interpreter, cloud account, API key, or usage quota is required.
 */
public final class VoiceOutput {
    private static final String PIPER_ARCHIVE =
            "https://github.com/rhasspy/piper/releases/download/2023.11.14-2/piper_windows_amd64.zip";
    private static final String IRINA = "ru_RU-irina-medium";
    private static final String DMITRI = "ru_RU-dmitri-medium";
    private static final String IRINA_BASE =
            "https://huggingface.co/rhasspy/piper-voices/resolve/2f8dbe0/ru/ru_RU/irina/medium/";
    private static final String DMITRI_BASE =
            "https://huggingface.co/rhasspy/piper-voices/resolve/a31bce3ed50c05399b2a830efd1c607df03cf4b5/ru/ru_RU/dmitri/medium/";
    private static final String IRINA_SHA256 =
            "8ff38212d23da300bbe3705c645e6e5b9475f0bfde01558eb17813e22acaaaaa";
    private static final String DMITRI_SHA256 =
            "f073356ebc4bd0f80c5af58df2953a5988bd5bdab1eb38635ce960b071fbefcb";
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final Object INSTALL_LOCK = new Object();
    private static final Object PLAYBACK_LOCK = new Object();
    private static final Object PROCESS_LOCK = new Object();
    private static final java.util.concurrent.ConcurrentMap<String, Path> PREPARED_RUNTIME = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> VERIFIED_VOICES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile String lastError = "Piper будет установлен при первом запуске озвучки.";
    private static volatile SourceDataLine activeLine;
    private static volatile Process activeProcess;
    private static volatile Thread activeStreamWorker;
    private static volatile Thread activeSynthesisWorker;
    private static volatile boolean installing;

    private VoiceOutput() {}

    public static List<String> getVoices() { return List.of(IRINA, DMITRI); }
    public static String getLastError() { return lastError; }

    public static String getVoiceLabel(String voice) {
        return DMITRI.equals(voice) ? "ДМИТРИЙ · РУССКИЙ" : "ИРИНА · РУССКИЙ";
    }

    private static String selectedVoice(String voice) {
        return DMITRI.equals(voice) ? DMITRI : IRINA;
    }

    private static String modelFile(String voice) { return selectedVoice(voice) + ".onnx"; }
    private static String configFile(String voice) { return modelFile(voice) + ".json"; }
    private static String voiceBase(String voice) { return DMITRI.equals(voice) ? DMITRI_BASE : IRINA_BASE; }
    private static String modelHash(String voice) { return DMITRI.equals(voice) ? DMITRI_SHA256 : IRINA_SHA256; }
    private static Path modelPath(String voice) { return baseDir().resolve("voices").resolve(modelFile(voice)); }
    private static Path configPath(String voice) { return baseDir().resolve("voices").resolve(configFile(voice)); }
    private static Path modelPath() { return modelPath(selectedVoice(VectorConfig.ttsVoice)); }
    private static Path configPath() { return configPath(selectedVoice(VectorConfig.ttsVoice)); }

    private static Path baseDir() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                .resolve("vector").resolve("piper");
    }

    public static void refreshVoices() {
        if (!IRINA.equals(VectorConfig.ttsVoice) && !DMITRI.equals(VectorConfig.ttsVoice)) {
            VectorConfig.ttsVoice = IRINA;
            VectorConfig.save();
        }
        if (Files.isRegularFile(findExecutable()) && Files.isRegularFile(modelPath())
                && Files.isRegularFile(configPath())) {
            lastError = "PIPER ГОТОВ · ЛОКАЛЬНО";
        } else {
            lastError = "Piper установится автоматически (около 85 МБ).";
        }
    }

    /** Starts installation without blocking the Minecraft client thread. */
    public static void install() {
        synchronized (INSTALL_LOCK) {
            if (installing) return;
            installing = true;
        }
        Thread worker = new Thread(() -> {
            try {
                ensureInstalled(selectedVoice(VectorConfig.ttsVoice));
                lastError = "PIPER ГОТОВ · ЛОКАЛЬНО";
            } catch (Exception e) {
                lastError = "Piper: " + safeMessage(e);
            } finally {
                synchronized (INSTALL_LOCK) { installing = false; }
            }
        }, "VECTOR-Piper-Setup");
        worker.setDaemon(true);
        worker.start();
    }

    /** A bounded sentence queue lets Piper synthesize while Qwen is still generating. */
    public static StreamingSession startStreaming() {
        stop();
        long generation = GENERATION.incrementAndGet();
        StreamingSession session = new StreamingSession(generation, selectedVoice(VectorConfig.ttsVoice));
        session.start();
        return session;
    }

    public static final class StreamingSession {
        private static final String END = new String("VECTOR_STREAM_END");
        private static final AudioChunk AUDIO_END = new AudioChunk(null, null, true);
        private record AudioChunk(byte[] bytes, String phrase, boolean end) {}
        private final long generation;
        private final String voice;
        private final java.util.concurrent.BlockingQueue<String> queue =
                new java.util.concurrent.ArrayBlockingQueue<>(8);
        private final java.util.concurrent.BlockingQueue<AudioChunk> audioQueue =
                new java.util.concurrent.ArrayBlockingQueue<>(3);
        private final StringBuilder pending = new StringBuilder();
        private String previous = "";
        private volatile boolean finished;
        private volatile boolean synthesisFailed;
        private volatile boolean playbackFinished;
        private volatile boolean playbackFailed;
        private volatile Thread synthesizerWorker;
        private boolean firstPhraseQueued;

        private StreamingSession(long generation, String voice) {
            this.generation = generation;
            this.voice = voice;
        }

        private void start() {
            Thread synthesizer = new Thread(() -> {
                try {
                    ensureInstalled(voice);
                    // Stage the executable and selected voice while Qwen is still
                    // generating its first phrase, rather than delaying first playback.
                    prepareAsciiRuntime(voice);
                    while (generation == GENERATION.get() && !playbackFailed && !playbackFinished) {
                        String phrase = queue.poll(150, TimeUnit.MILLISECONDS);
                        if (phrase == null) continue;
                        if (phrase == END) break;
                        byte[] audio = synthesize(phrase, generation, voice);
                        if (generation != GENERATION.get() || playbackFailed) break;
                        boolean queued = offerWhileActive(audioQueue, new AudioChunk(audio, phrase, false),
                                () -> generation == GENERATION.get() && !playbackFailed && !playbackFinished);
                        if (!queued) break;
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } catch (Exception | LinkageError e) {
                    synthesisFailed = true;
                    if (generation == GENERATION.get()) lastError = "Piper: " + safeMessage(e);
                } finally {
                    if (generation == GENERATION.get() && !playbackFinished && !playbackFailed) {
                        try {
                            while (generation == GENERATION.get() && !playbackFinished
                                    && !audioQueue.offer(AUDIO_END, 150, TimeUnit.MILLISECONDS)) {
                                // Stop waiting if playback has already failed and exited.
                            }
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    if (activeSynthesisWorker == Thread.currentThread()) activeSynthesisWorker = null;
                }
            }, "VECTOR-Piper-Synth");
            synthesizer.setDaemon(true);
            synthesizerWorker = synthesizer;
            activeSynthesisWorker = synthesizer;
            synthesizer.start();

            Thread playback = new Thread(() -> {
                boolean completed = false;
                try {
                    StringBuilder spoken = new StringBuilder();
                    while (generation == GENERATION.get()) {
                        AudioChunk chunk = audioQueue.take();
                        if (chunk.end()) {
                            completed = true;
                            break;
                        }
                        String prefix = spoken.toString();
                        playAudio(chunk.bytes(), Math.max(0f, Math.min(1f, VectorConfig.ttsVolume)),
                                generation, chunk.phrase(),
                                progress -> VectorHud.setStreamingResponse(prefix + progress));
                        spoken.append(chunk.phrase()).append(" ");
                    }
                    if (generation == GENERATION.get()) {
                        if (!synthesisFailed) {
                            lastError = "PIPER ГОТОВ · ЛОКАЛЬНО";
                        } else {
                            lastError = "Piper не смог синтезировать речь; показываю текстовый ответ.";
                            String fallback;
                            synchronized (StreamingSession.this) { fallback = previous; }
                            net.minecraft.client.MinecraftClient.getInstance().execute(() -> {
                                VectorHud.setStreamingResponse(fallback);
                                VectorHud.markSpeechFinished();
                            });
                        }
                        if (completed && !synthesisFailed) net.minecraft.client.MinecraftClient.getInstance()
                                .execute(VectorHud::markSpeechFinished);
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } catch (Exception | LinkageError e) {
                    if (generation == GENERATION.get()) {
                        playbackFailed = true;
                        synthesisFailed = true;
                        abortSynthesis();
                        lastError = "Piper: " + safeMessage(e);
                        String fallback;
                        synchronized (StreamingSession.this) { fallback = previous; }
                        net.minecraft.client.MinecraftClient.getInstance().execute(() -> {
                            VectorHud.setStreamingResponse(fallback);
                            VectorHud.markSpeechFinished();
                        });
                    }
                } finally {
                    playbackFinished = true;
                    if (activeStreamWorker == Thread.currentThread()) activeStreamWorker = null;
                }
            }, "VECTOR-Piper-Playback");
            playback.setDaemon(true);
            activeStreamWorker = playback;
            playback.start();
        }

        /** Interrupts this session's producer and any Piper process currently synthesizing it. */
        private void abortSynthesis() {
            // Interrupt only this session's producer. Its synthesize() finally block
            // terminates its own process; touching the global process reference here
            // could accidentally kill a newer TTS session during a rapid replacement.
            Thread worker = synthesizerWorker;
            if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        }

        /** Accepts cumulative Qwen text, queues only newly completed phrases. */
        public synchronized void append(String cumulativeText) {
            if (finished || generation != GENERATION.get() || cumulativeText == null) return;
            String value = cumulativeText;
            if (value.startsWith(previous)) {
                pending.append(value.substring(previous.length()));
            } else if (previous.isEmpty()) {
                pending.append(value);
            } else {
                // A model correction must not cause the already-spoken prefix to repeat.
                int common = 0;
                while (common < previous.length() && common < value.length()
                        && previous.charAt(common) == value.charAt(common)) common++;
                if (common < previous.length()) return;
                pending.append(value.substring(common));
            }
            previous = value;
            enqueueCompleted(false);
        }

        public void finish() {
            Thread finisher = new Thread(() -> {
                synchronized (this) {
                    if (finished) return;
                    finished = true;
                    enqueueCompleted(true);
                    put(END);
                }
            }, "VECTOR-Piper-Stream-Finish");
            finisher.setDaemon(true);
            finisher.start();
        }

        public synchronized void cancel() {
            finished = true;
            pending.setLength(0);
            queue.clear();
            queue.offer(END);
            if (generation == GENERATION.get()) VoiceOutput.stop();
        }

        private void enqueueCompleted(boolean all) {
            while (pending.length() > 0) {
                int boundary = -1;
                for (int i = 0; i < pending.length(); i++) {
                    char ch = pending.charAt(i);
                    // Prefer a natural pause. A comma is useful for speech only
                    // after a complete opening clause, not after a few words.
                    if (ch == ',' && i >= (firstPhraseQueued ? 54 : 30)) {
                        boundary = i + 1;
                        break;
                    }
                    if (ch == '.' || ch == '!' || ch == '?' || ch == '\n' || ch == ';' || ch == ':') {
                        boundary = i + 1;
                        break;
                    }
                }
                // Avoid chopping the first sentence into an unnatural fragment.
                // Start on a word boundary once a meaningful clause has arrived;
                // subsequent chunks are larger to preserve conversational rhythm.
                int targetLength = firstPhraseQueued ? 112 : 42;
                int minimumLength = firstPhraseQueued ? 68 : 26;
                if (boundary < 0 && pending.length() >= targetLength) {
                    int space = pending.lastIndexOf(" ", targetLength);
                    if (space >= minimumLength) boundary = space;
                    else if (pending.length() >= targetLength + 24) {
                        int nextSpace = pending.indexOf(" ", targetLength);
                        boundary = nextSpace >= 0 ? nextSpace : targetLength;
                    }
                }
                if (boundary < 0 && all) boundary = pending.length();
                if (boundary < 0) return;
                String phrase = pending.substring(0, boundary).trim();
                if (!phrase.isBlank()) {
                    // Never block the model's streaming callback on Piper. If synthesis
                    // falls behind, retain the text here and drain it from the next delta
                    // or from finish(), instead of applying TCP back-pressure to Qwen.
                    if (all) {
                        try {
                            while (generation == GENERATION.get() && !synthesisFailed
                                    && !queue.offer(phrase, 150, TimeUnit.MILLISECONDS)) {
                                // The synthesizer drains the bounded queue; stop if it has failed.
                            }
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                        if (generation != GENERATION.get() || synthesisFailed) return;
                    } else if (!queue.offer(phrase)) {
                        return;
                    }
                    firstPhraseQueued = true;
                }
                pending.delete(0, boundary);
                while (pending.length() > 0 && Character.isWhitespace(pending.charAt(0))) pending.deleteCharAt(0);
            }
        }

        private void put(String phrase) {
            try {
                while (generation == GENERATION.get() && !synthesisFailed
                        && !queue.offer(phrase, 150, TimeUnit.MILLISECONDS)) {
                    // Back-pressure is bounded to three phrases; Qwen can continue as soon as Piper catches up.
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static void speak(String text) { speak(text, null); }

    public static void speak(String text, Runnable onFinished) {
        if (VectorConfig.ttsEnabled) speakWithVoice(text, VectorConfig.ttsVoice, onFinished, true);
        else if (onFinished != null) onFinished.run();
    }

    /** Speaks a phone-chat reply with the voice currently selected in VECTOR settings, without touching the HUD. */
    public static void speakPhoneMessage(String text) {
        if (text == null || text.isBlank()) return;
        speakWithVoice(text, VectorConfig.ttsVoice, null, false);
    }

    /** Speaks without rendering transcript text or an error fallback on the HUD. */
    public static void speakVoiceOnly(String text) {
        speakVoiceOnly(text, null);
    }

    /** Voice-only output may report failure, but never publishes the announcement text. */
    public static void speakVoiceOnly(String text, java.util.function.Consumer<String> onError) {
        if (!VectorConfig.ttsEnabled) {
            dispatchVoiceOnlyError(onError, "Голосовой вывод отключён в настройках.");
            return;
        }
        speakWithVoice(text, VectorConfig.ttsVoice, null, false, onError);
    }

    private static void dispatchVoiceOnlyError(java.util.function.Consumer<String> onError, String error) {
        if (onError == null) return;
        net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
        if (client == null) onError.accept(error);
        else client.execute(() -> onError.accept(error));
    }

    public static void speakPreview(String text, String voice) {
        speakWithVoice(text, voice, null, true);
    }

    private static void speakWithVoice(String text, String voice, Runnable onFinished) {
        speakWithVoice(text, voice, onFinished, true);
    }

    private static void speakWithVoice(String text, String voice, Runnable onFinished,
                                       boolean showTextFeedback) {
        speakWithVoice(text, voice, onFinished, showTextFeedback, null);
    }

    private static void speakWithVoice(String text, String voice, Runnable onFinished,
                                       boolean showTextFeedback,
                                       java.util.function.Consumer<String> onError) {
        if (text == null || text.isBlank()) return;
        // A new reply replaces the previous one instead of leaving multiple
        // Piper processes competing for the audio device.
        stop();
        long generation = GENERATION.incrementAndGet();
        String voiceId = selectedVoice(voice);
        Thread worker = new Thread(() -> synthesizeAndPlay(
                text, generation, voiceId, onFinished, showTextFeedback, onError), "VECTOR-Piper-TTS");
        worker.setDaemon(true);
        worker.start();
    }

    private static void synthesizeAndPlay(String text, long generation, String voice,
                                          Runnable onFinished, boolean showTextFeedback,
                                          java.util.function.Consumer<String> onError) {
        try {
            ensureInstalled(voice);
            StringBuilder spoken = new StringBuilder();
            for (String part : splitText(text, 700)) {
                if (generation != GENERATION.get()) return;
                byte[] audio = synthesize(part, generation, voice);
                if (generation != GENERATION.get()) return;
                String prefix = spoken.toString();
                java.util.function.Consumer<String> progressCallback = showTextFeedback
                        ? progress -> VectorHud.setStreamingResponse(prefix + progress)
                        : ignored -> {};
                playAudio(audio, Math.max(0f, Math.min(1f, VectorConfig.ttsVolume)), generation,
                        part, progressCallback);
                spoken.append(part).append(" ");
            }
            if (generation == GENERATION.get()) lastError = "PIPER ГОТОВ · ЛОКАЛЬНО";
        } catch (Exception | LinkageError e) {
            if (generation == GENERATION.get()) {
                lastError = "Piper: " + safeMessage(e);
                if (showTextFeedback) VectorHud.setStreamingResponse(text);
                if (onError != null) {
                    String failure = lastError;
                    dispatchVoiceOnlyError(onError, failure);
                }
            }
        } finally {
            if (generation == GENERATION.get() && showTextFeedback) {
                net.minecraft.client.MinecraftClient.getInstance().execute(VectorHud::markSpeechFinished);
            }
            if (generation == GENERATION.get() && onFinished != null) {
                net.minecraft.client.MinecraftClient.getInstance().execute(onFinished);
            }
        }
    }

    private static void ensureInstalled(String voice) throws Exception {
        synchronized (INSTALL_LOCK) {
            voice = selectedVoice(voice);
            Path exe = findExecutable();
            Path selectedModel = modelPath(voice);
            Path selectedConfig = configPath(voice);
            boolean modelValid = Files.isRegularFile(selectedModel)
                    && (VERIFIED_VOICES.contains(voice) || modelHash(voice).equalsIgnoreCase(sha256(selectedModel)));
            boolean configValid = isVoiceConfigUsable(selectedConfig, voice);
            boolean executableValid = isUsableExecutable(exe);
            if (executableValid && modelValid && configValid) {
                VERIFIED_VOICES.add(voice);
                return;
            }

            String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            String arch = System.getProperty("os.arch", "").toLowerCase(java.util.Locale.ROOT);
            if (!os.contains("win") || !(arch.contains("amd64") || arch.contains("x86_64"))) {
                throw new IllegalStateException("Автоустановка Piper сейчас настроена для Windows x64.");
            }

            Files.createDirectories(baseDir());
            if (!executableValid) {
                lastError = "Загружаю движок Piper...";
                Path archive = baseDir().resolve("piper-windows.zip.part");
                try {
                    download(PIPER_ARCHIVE, archive, 40L * 1024L * 1024L);
                    // The upstream GitHub release currently exposes no verified
                    // asset digest in its release metadata. Do not compare against an
                    // unverified hard-coded hash: that would reject the legitimate archive.
                    // HTTPS protects transport; model files still have pinned SHA-256 checks.
                    installRuntimeArchive(archive, baseDir().resolve("runtime"));
                } finally {
                    Files.deleteIfExists(archive);
                }
                exe = findExecutable();
                if (!Files.isRegularFile(exe)) throw new IllegalStateException("В архиве Piper не найден piper.exe.");
            }

            Path voices = baseDir().resolve("voices");
            Files.createDirectories(voices);
            Path model = modelPath(voice);
            Path config = configPath(voice);
            String modelName = modelFile(voice);
            String configName = configFile(voice);
            if (!Files.isRegularFile(model) || !modelHash(voice).equalsIgnoreCase(sha256(model))) {
                lastError = "Загружаю голосовую модель " + getVoiceLabel(voice) + " (около 63 МБ)...";
                Path temp = model.resolveSibling(modelName + ".part");
                download(voiceBase(voice) + modelName, temp, 100L * 1024L * 1024L);
                String digest = sha256(temp);
                if (!modelHash(voice).equalsIgnoreCase(digest)) {
                    Files.deleteIfExists(temp);
                    throw new IllegalStateException("Контрольная сумма голосовой модели не совпала.");
                }
                Files.move(temp, model, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!isVoiceConfigUsable(config, voice)) {
                lastError = "Загружаю конфигурацию " + getVoiceLabel(voice) + "...";
                Path temp = config.resolveSibling(configName + ".part");
                download(voiceBase(voice) + configName, temp, 1024L * 1024L);
                if (Files.size(temp) < 1000L || !isValidVoiceConfig(temp)
                        || (DMITRI.equals(voice) && !configCompatibleWithLegacyPiper(temp))) {
                    Files.deleteIfExists(temp);
                    throw new IllegalStateException("Файл конфигурации голоса повреждён или имеет неверный формат.");
                }
                Files.move(temp, config, StandardCopyOption.REPLACE_EXISTING);
            }
            VERIFIED_VOICES.add(voice);
            lastError = "PIPER ГОТОВ · ЛОКАЛЬНО";
        }
    }

    static boolean isUsableExecutable(Path executable) {
        try {
            return Files.isRegularFile(executable) && Files.size(executable) >= 100_000L;
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean isVoiceConfigUsable(Path config, String voice) {
        if (!Files.isRegularFile(config) || !isValidVoiceConfig(config)) return false;
        return !DMITRI.equals(selectedVoice(voice)) || configCompatibleWithLegacyPiper(config);
    }

    static boolean isValidVoiceConfig(Path config) {
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(config, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return false;
            JsonObject root = parsed.getAsJsonObject();
            if (!root.has("audio") || !root.get("audio").isJsonObject()) return false;
            JsonObject audio = root.getAsJsonObject("audio");
            if (!audio.has("sample_rate") || !audio.get("sample_rate").isJsonPrimitive()
                    || !audio.get("sample_rate").getAsJsonPrimitive().isNumber()
                    || audio.get("sample_rate").getAsBigDecimal().intValueExact() <= 0) return false;
            if (!root.has("phoneme_id_map") || !root.get("phoneme_id_map").isJsonObject()
                    || root.getAsJsonObject("phoneme_id_map").size() == 0) return false;
            for (var mapping : root.getAsJsonObject("phoneme_id_map").entrySet()) {
                if (!mapping.getValue().isJsonArray() || mapping.getValue().getAsJsonArray().isEmpty()) return false;
                for (JsonElement phonemeId : mapping.getValue().getAsJsonArray()) {
                    if (!phonemeId.isJsonPrimitive() || !phonemeId.getAsJsonPrimitive().isNumber()) return false;
                    phonemeId.getAsBigDecimal().intValueExact();
                }
            }
            // Older pinned Piper voice configs legitimately omit phoneme_type;
            // the populated phoneme_id_map is sufficient for those releases.
            return !root.has("phoneme_type") || (root.get("phoneme_type").isJsonPrimitive()
                    && root.get("phoneme_type").getAsJsonPrimitive().isString());
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean configCompatibleWithLegacyPiper(Path config) {
        try {
            String content = Files.readString(config, StandardCharsets.UTF_8);
            return content.contains("piper_version") && content.contains("1.0.0")
                    && !content.contains("vowel_clusters");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static Path findExecutable() {
        Path runtime = baseDir().resolve("runtime");
        if (!Files.isDirectory(runtime)) return runtime.resolve("piper.exe");
        try (var files = Files.walk(runtime, 6)) {
            return files.filter(Files::isRegularFile)
                    .filter(p -> "piper.exe".equalsIgnoreCase(p.getFileName().toString()))
                    .findFirst().orElse(runtime.resolve("piper.exe"));
        } catch (Exception ignored) {
            return runtime.resolve("piper.exe");
        }
    }

    private static void download(String address, Path destination, long maxBytes) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("User-Agent", "VECTOR-Minecraft-Mod/0.1");
        boolean complete = false;
        try {
            int status = connection.getResponseCode();
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IllegalStateException("Загрузка компонентов Piper разрешена только по HTTPS.");
            }
            if (status < 200 || status >= 300) throw new IllegalStateException("HTTP " + status + " при загрузке компонентов Piper.");
            long declared = connection.getContentLengthLong();
            if (declared > maxBytes) throw new IllegalStateException("Файл Piper превышает допустимый размер.");
            try (var in = connection.getInputStream();
                 var out = Files.newOutputStream(destination)) {
                byte[] buffer = new byte[65536];
                long total = 0;
                int count;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > maxBytes) throw new IllegalStateException("Загрузка Piper превысила допустимый размер.");
                    out.write(buffer, 0, count);
                }
                if (declared >= 0 && total != declared) {
                    throw new IllegalStateException("Загрузка Piper оборвалась: размер файла не совпадает с HTTP-заголовком.");
                }
                if (total < 1000) throw new IllegalStateException("Сервер вернул неполный файл Piper.");
            }
            complete = true;
        } finally {
            connection.disconnect();
            if (!complete) {
                try { Files.deleteIfExists(destination); }
                catch (Exception cleanupFailure) {
                    System.err.println("[VECTOR] Не удалось удалить неполную загрузку Piper "
                            + destination + ": " + cleanupFailure.getMessage());
                }
            }
        }
    }

    private static void moveDirectory(Path source, Path target) throws Exception {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(source, target);
        }
    }

    private static void deleteDirectory(Path directory) throws Exception {
        if (!Files.exists(directory)) return;
        try (var paths = Files.walk(directory)) {
            for (Path pathToDelete : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(pathToDelete);
            }
        }
    }

    static void recoverRuntimeArchive(Path runtime) throws Exception {
        Path backup = runtime.resolveSibling(runtime.getFileName() + ".previous");
        boolean liveUsable = isUsableRuntimeDirectory(runtime);
        boolean backupUsable = isUsableRuntimeDirectory(backup);
        if (!liveUsable && backupUsable) {
            if (Files.exists(runtime)) deleteDirectory(runtime);
            moveDirectory(backup, runtime);
        }
        // Keep an unverified backup for inspection; never discard it merely
        // because a directory with the live runtime name happens to exist.
    }

    private static boolean isUsableRuntimeDirectory(Path directory) {
        if (!Files.isDirectory(directory)) return false;
        try (var files = Files.walk(directory, 6)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> "piper.exe".equalsIgnoreCase(path.getFileName().toString()))
                    .anyMatch(VoiceOutput::isUsableExecutable);
        } catch (Exception ignored) {
            return false;
        }
    }

    static void installRuntimeArchive(Path archive, Path runtime) throws Exception {
        Path staging = runtime.resolveSibling(runtime.getFileName() + ".staging");
        Path backup = runtime.resolveSibling(runtime.getFileName() + ".previous");

        recoverRuntimeArchive(runtime);
        deleteDirectory(staging);

        try {
            extractZip(archive, staging);
            Path stagedExecutable;
            try (var files = Files.walk(staging, 6)) {
                stagedExecutable = files.filter(Files::isRegularFile)
                        .filter(p -> "piper.exe".equalsIgnoreCase(p.getFileName().toString()))
                        .findFirst().orElseThrow(() ->
                                new IllegalStateException("В архиве Piper не найден piper.exe."));
            }
            if (Files.size(stagedExecutable) < 100_000L) {
                throw new IllegalStateException("Исполняемый файл Piper выглядит повреждённым.");
            }

            // Only a runtime with a usable executable is eligible for rollback.
            // Keep the old copy until the replacement archive has been validated.
            boolean backedUp = false;
            if (isUsableRuntimeDirectory(runtime)) {
                deleteDirectory(backup);
                moveDirectory(runtime, backup);
                backedUp = true;
            } else {
                deleteDirectory(runtime);
                deleteDirectory(backup);
            }
            try {
                moveDirectory(staging, runtime);
            } catch (Exception activationFailure) {
                if (backedUp && Files.exists(backup)) {
                    try {
                        if (Files.exists(runtime)) deleteDirectory(runtime);
                        moveDirectory(backup, runtime);
                    } catch (Exception restoreFailure) {
                        activationFailure.addSuppressed(restoreFailure);
                    }
                }
                throw activationFailure;
            }

            // Cleanup failure must not turn a successful activation into a reported
            // installation failure. The backup can be removed on the next install.
            try { deleteDirectory(backup); } catch (Exception ignored) {}
        } catch (Exception installFailure) {
            try { deleteDirectory(staging); }
            catch (Exception cleanupFailure) { installFailure.addSuppressed(cleanupFailure); }
            throw installFailure;
        }
    }

    static void extractZip(Path archive, Path destination) throws Exception {
        Files.createDirectories(destination);
        Path root = destination.toAbsolutePath().normalize();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            int entryCount = 0;
            long extractedBytes = 0L;
            byte[] buffer = new byte[65536];
            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > 2048) throw new IllegalStateException("В архиве Piper слишком много файлов.");
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root)) throw new IllegalStateException("Недопустимый путь в архиве Piper.");
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    try (var out = Files.newOutputStream(target)) {
                        int count;
                        while ((count = zip.read(buffer)) != -1) {
                            if (count > 160L * 1024L * 1024L - extractedBytes) {
                                throw new IllegalStateException("Распакованный архив Piper превышает допустимый размер.");
                            }
                            extractedBytes += count;
                            out.write(buffer, 0, count);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Piper's bundled native eSpeak build can fail when its executable or data
     * paths contain non-ASCII characters on Windows. Keep a reusable ASCII-only
     * working copy of the runtime and voice files in a writable ASCII-only directory.
     */
    private static Path prepareAsciiRuntime(String voice) throws Exception {
        String selected = selectedVoice(voice);
        Path cached = PREPARED_RUNTIME.get(selected);
        if (cached != null && isPreparedVoiceCurrent(cached, selected)) return cached;
        Path sourceExe = findExecutable();
        if (!Files.isRegularFile(sourceExe)) {
            throw new IllegalStateException("Не найден piper.exe. Переустанови компоненты Piper.");
        }

        Path destination = chooseAsciiRuntimeDirectory();

        Path sourceDirectory = sourceExe.getParent();
        try (var paths = Files.walk(sourceDirectory)) {
            for (Path source : (Iterable<Path>) paths::iterator) {
                Path target = destination.resolve(sourceDirectory.relativize(source).toString()).normalize();
                if (!target.startsWith(destination)) {
                    throw new IllegalStateException("Недопустимый путь в runtime Piper.");
                }
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else if (Files.isRegularFile(source)
                        && (!Files.isRegularFile(target) || Files.size(source) != Files.size(target)
                        || !sha256(source).equals(sha256(target)))) {
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }

        Path voices = destination.resolve("voices");
        Files.createDirectories(voices);
        copyIfNeeded(modelPath(voice), voices.resolve(modelFile(voice)));
        copyIfNeeded(configPath(voice), voices.resolve(configFile(voice)));

        Path executable = destination.resolve(sourceExe.getFileName());
        if (!Files.isRegularFile(executable)) {
            throw new IllegalStateException("Не удалось подготовить Piper в ASCII-папке.");
        }
        PREPARED_RUNTIME.put(selected, executable);
        return executable;
    }

    private static boolean isPreparedVoiceCurrent(Path executable, String voice) {
        try {
            if (!isUsableExecutable(executable)) return false;
            Path cachedVoices = executable.getParent().resolve("voices");
            Path cachedModel = cachedVoices.resolve(modelFile(voice));
            Path cachedConfig = cachedVoices.resolve(configFile(voice));
            return Files.isRegularFile(cachedModel) && Files.isRegularFile(cachedConfig)
                    && Files.size(cachedModel) == Files.size(modelPath(voice))
                    && Files.size(cachedConfig) == Files.size(configPath(voice))
                    && sha256(cachedModel).equals(sha256(modelPath(voice)))
                    && sha256(cachedConfig).equals(sha256(configPath(voice)));
        } catch (Exception ignored) {
            return false;
        }
    }

    private static Path chooseAsciiRuntimeDirectory() throws Exception {
        String systemDrive = System.getenv("SystemDrive");
        if (systemDrive == null || systemDrive.isBlank()) systemDrive = "C:";
        String publicDirectory = System.getenv("PUBLIC");
        List<Path> candidates = new ArrayList<>();
        if (publicDirectory != null && !publicDirectory.isBlank()) {
            candidates.add(Path.of(publicDirectory, "vector-piper-runtime"));
        }
        candidates.add(Path.of(systemDrive + "\\vector-piper-runtime"));
        String temp = System.getenv("TEMP");
        if (temp != null && !temp.isBlank()) candidates.add(Path.of(temp, "vector-piper-runtime"));

        Exception lastFailure = null;
        for (Path candidate : candidates) {
            Path normalized = candidate.toAbsolutePath().normalize();
            if (!normalized.toString().chars().allMatch(ch -> ch < 128)) continue;
            try {
                Files.createDirectories(normalized);
                if (Files.isDirectory(normalized) && Files.isWritable(normalized)) return normalized;
            } catch (Exception exception) {
                lastFailure = exception;
            }
        }
        throw new IllegalStateException(
                "Не удалось создать доступную папку Piper с ASCII-путём. Проверь права на C:\\Users\\Public или TEMP.",
                lastFailure);
    }

    private static void copyIfNeeded(Path source, Path target) throws Exception {
        if (!Files.isRegularFile(source)) {
            throw new IllegalStateException("Не найден файл голоса Piper: " + source.getFileName());
        }
        if (!Files.isRegularFile(target) || Files.size(source) != Files.size(target)
                || !sha256(source).equals(sha256(target))) {
            Files.createDirectories(target.getParent());
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(source) != Files.size(target) || !sha256(source).equals(sha256(target))) {
                Files.deleteIfExists(target);
                throw new IllegalStateException("Не удалось проверить копию файла голоса Piper.");
            }
        }
    }

    private static byte[] synthesize(String text, long generation, String voice) throws Exception {
        Path exe = prepareAsciiRuntime(voice);
        Path voices = exe.getParent().resolve("voices");
        Path wav = Files.createTempFile(exe.getParent(), "vector-piper-", ".wav");
        Path log = Files.createTempFile(exe.getParent(), "vector-piper-", ".log");
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(
                    exe.toString(), "--model", voices.resolve(modelFile(voice)).toString(),
                    "--config", voices.resolve(configFile(voice)).toString(),
                    "--length_scale", "0.82", "--sentence_silence", "0.10",
                    "--output_file", wav.toString());
            builder.directory(exe.getParent().toFile());
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.redirectError(log.toFile());
            process = builder.start();
            synchronized (PROCESS_LOCK) {
                if (generation != GENERATION.get()) {
                    process.destroyForcibly();
                    throw new InterruptedException("Озвучка остановлена.");
                }
                activeProcess = process;
            }
            try (OutputStreamWriter writer = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(text);
                writer.write("\n");
            }
            if (!process.waitFor(90, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("Piper не успел синтезировать ответ за 90 секунд.");
            }
            if (generation != GENERATION.get()) throw new InterruptedException("Озвучка остановлена.");
            if (process.exitValue() != 0 || !Files.isRegularFile(wav) || Files.size(wav) < 44) {
                String details = Files.exists(log) ? Files.readString(log, StandardCharsets.UTF_8).trim() : "";
                throw new IllegalStateException(details.isBlank()
                        ? "Piper завершился с кодом " + process.exitValue()
                        : details.substring(0, Math.min(240, details.length())));
            }
            return Files.readAllBytes(wav);
        } finally {
            synchronized (PROCESS_LOCK) {
                if (activeProcess == process) activeProcess = null;
            }
            terminateSynthesisProcess(process);
            Files.deleteIfExists(wav);
            Files.deleteIfExists(log);
        }
    }


    static void terminateSynthesisProcess(Process process) {
        if (process == null || !process.isAlive()) return;
        process.destroy();
        if (!waitForProcessExit(process, 500, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            waitForProcessExit(process, 2, TimeUnit.SECONDS);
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



    static <T> boolean offerWhileActive(BlockingQueue<T> queue, T value,
                                         BooleanSupplier keepRunning) throws InterruptedException {
        while (keepRunning.getAsBoolean()) {
            if (queue.offer(value, 150, TimeUnit.MILLISECONDS)) return true;
        }
        return false;
    }

    static List<String> splitText(String text, int maxChars) {
        if (maxChars < 1) throw new IllegalArgumentException("maxChars must be positive.");
        List<String> parts = new ArrayList<>();
        String remaining = text.trim();
        while (remaining.length() > maxChars) {
            // Search only inside the allowed chunk; including a delimiter at
            // index maxChars would otherwise produce a chunk of maxChars + 1.
            int lastAllowedIndex = maxChars - 1;
            int split = Math.max(remaining.lastIndexOf(". ", lastAllowedIndex),
                    Math.max(remaining.lastIndexOf("! ", lastAllowedIndex),
                            Math.max(remaining.lastIndexOf("? ", lastAllowedIndex),
                                    remaining.lastIndexOf(' ', lastAllowedIndex))));
            if (split < maxChars / 2) split = maxChars;
            else split++;
            String part = remaining.substring(0, split).trim();
            if (!part.isEmpty()) parts.add(part);
            remaining = remaining.substring(split).trim();
        }
        if (!remaining.isEmpty()) parts.add(remaining);
        return parts;
    }

    private static void playAudio(byte[] bytes, float volume, long generation, String spokenText,
                                  java.util.function.Consumer<String> onProgress) throws Exception {
        try (AudioInputStream audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(bytes))) {
            javax.sound.sampled.AudioFormat format = audio.getFormat();
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
            SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info);
            try {
                synchronized (PLAYBACK_LOCK) {
                    if (generation != GENERATION.get()) return;
                    stopLineLocked();
                    try {
                        line.open(format);
                        applyVolume(line, volume);
                        activeLine = line;
                        line.start();
                    } catch (Exception failure) {
                        try { line.close(); } catch (Exception ignored) {}
                        throw failure;
                    }
                }
                long totalFrames = audio.getFrameLength();
                int lastShownChar = -1;
                byte[] buffer = new byte[8192];
                int read;
                while ((read = audio.read(buffer, 0, buffer.length)) != -1) {
                    synchronized (PLAYBACK_LOCK) {
                        if (generation != GENERATION.get() || activeLine != line || !line.isOpen()) break;
                    }
                    line.write(buffer, 0, read);
                    lastShownChar = updateSpokenProgress(line, totalFrames, spokenText, lastShownChar, generation, onProgress);
                }
                boolean drain;
                synchronized (PLAYBACK_LOCK) {
                    drain = generation == GENERATION.get() && activeLine == line;
                }
                if (drain) {
                    if (totalFrames > 0 && onProgress != null) {
                        while (generation == GENERATION.get() && line.isOpen()) {
                            lastShownChar = updateSpokenProgress(line, totalFrames, spokenText,
                                    lastShownChar, generation, onProgress);
                            if (line.getLongFramePosition() >= totalFrames) break;
                            Thread.sleep(15L);
                        }
                    }
                    try { line.drain(); }
                    catch (IllegalStateException stoppedConcurrently) {
                        if (generation == GENERATION.get()) throw stoppedConcurrently;
                    }
                }
                if (onProgress != null && generation == GENERATION.get()) onProgress.accept(spokenText);
            } finally {
                synchronized (PLAYBACK_LOCK) {
                    if (activeLine == line) activeLine = null;
                    try { line.stop(); } catch (Exception ignored) {}
                    try { line.flush(); } catch (Exception ignored) {}
                    try { line.close(); } catch (Exception ignored) {}
                }
            }
        }
    }

    private static int updateSpokenProgress(SourceDataLine line, long totalFrames, String spokenText,
                                             int lastShownChar, long generation,
                                             java.util.function.Consumer<String> onProgress) {
        if (totalFrames <= 0 || onProgress == null || generation != GENERATION.get()) return lastShownChar;
        long playedFrames = Math.min(totalFrames, line.getLongFramePosition());
        int targetChar = Math.min(spokenText.length(),
                (int)(playedFrames / (double) totalFrames * spokenText.length()));
        if (targetChar > lastShownChar) {
            onProgress.accept(spokenText.substring(0, targetChar));
            return targetChar;
        }
        return lastShownChar;
    }

    private static void applyVolume(SourceDataLine line, float volume) {
        if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            FloatControl gain = (FloatControl) line.getControl(FloatControl.Type.MASTER_GAIN);
            float min = gain.getMinimum(), max = gain.getMaximum();
            float db = volume <= 0.001f ? min : (float) (20.0 * Math.log10(volume));
            gain.setValue(Math.max(min, Math.min(max, db)));
        }
    }

    private static String safeMessage(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    public static void stop() {
        GENERATION.incrementAndGet();
        Thread streamWorker = activeStreamWorker;
        Thread synthesisWorker = activeSynthesisWorker;
        activeStreamWorker = null;
        activeSynthesisWorker = null;
        if (streamWorker != null) streamWorker.interrupt();
        if (synthesisWorker != null) synthesisWorker.interrupt();
        Process process;
        synchronized (PROCESS_LOCK) {
            process = activeProcess;
            activeProcess = null;
        }
        if (process != null) process.destroyForcibly();
        synchronized (PLAYBACK_LOCK) { stopLineLocked(); }
    }

    private static void stopLineLocked() {
        SourceDataLine line = activeLine;
        activeLine = null;
        if (line != null) {
            try { line.stop(); } catch (Exception ignored) {}
            try { line.flush(); } catch (Exception ignored) {}
            try { line.close(); } catch (Exception ignored) {}
        }
    }
}
