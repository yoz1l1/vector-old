package dev.vector;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.vosk.Model;
import org.vosk.Recognizer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.TargetDataLine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Push-to-talk microphone capture and local Vosk transcription.
 * Audio is processed locally and is never uploaded by this class.
 */
public final class VoiceInput implements AutoCloseable {
    private static final float SAMPLE_RATE = 16_000.0f;
    private static final AtomicBoolean MICROPHONE_IN_USE = new AtomicBoolean(false);
    private final Path modelPath;
    private final Consumer<String> onText;
    private final Consumer<String> onError;
    private volatile boolean recording;
    private volatile boolean closed;
    private volatile TargetDataLine line;
    private Thread worker;
    private final AtomicReference<Model> model = new AtomicReference<>();

    public VoiceInput(Path modelPath, Consumer<String> onText, Consumer<String> onError) {
        this.modelPath = modelPath;
        this.onText = onText;
        this.onError = onError;
    }

    public synchronized boolean start() {
        if (closed) {
            onError.accept("Голосовой ввод уже закрыт.");
            return false;
        }
        if (recording) return true;
        if (worker != null && worker.isAlive()) {
            onError.accept("Предыдущая запись ещё завершается. Отпусти клавишу и попробуй снова.");
            return false;
        }
        if (!tryAcquireMicrophone()) {
            onError.accept("Микрофон уже используется другим голосовым вводом VECTOR.");
            return false;
        }
        recording = true;
        worker = new Thread(this::capture, "VECTOR-VoiceInput");
        worker.setDaemon(true);
        try {
            worker.start();
            return true;
        } catch (RuntimeException startFailure) {
            recording = false;
            worker = null;
            releaseMicrophone();
            throw startFailure;
        }
    }

    static boolean tryAcquireMicrophone() {
        return MICROPHONE_IN_USE.compareAndSet(false, true);
    }

    static void releaseMicrophone() {
        MICROPHONE_IN_USE.set(false);
    }

    public synchronized void stop() {
        recording = false;
        TargetDataLine activeLine = line;
        // Closing the capture line unblocks a pending read() immediately.
        if (activeLine != null && activeLine.isOpen()) activeLine.close();
    }

    private void capture() {
        try {
            if (!Files.isDirectory(modelPath)) {
                throw new IllegalStateException("Не найдена модель Vosk: " + modelPath
                        + ". Распакуйте русскую модель в эту папку.");
            }
            Model activeModel = model.get();
            if (activeModel == null) {
                Model loadedModel = new Model(modelPath.toAbsolutePath().toString());
                if (!model.compareAndSet(null, loadedModel)) {
                    loadedModel.close();
                }
                activeModel = model.get();
            }
            if (!recording) return;

            AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            TargetDataLine microphone = (TargetDataLine) AudioSystem.getLine(info);
            line = microphone;
            microphone.open(format);
            if (!recording) {
                microphone.close();
                line = null;
                return;
            }
            microphone.start();

            try (Recognizer recognizer = new Recognizer(activeModel, SAMPLE_RATE)) {
                byte[] buffer = new byte[4096];
                StringBuilder transcript = new StringBuilder();
                while (recording) {
                    int count;
                    try {
                        count = microphone.read(buffer, 0, buffer.length);
                    } catch (IllegalStateException closedByStop) {
                        if (!recording) break;
                        throw closedByStop;
                    }
                    if (count > 0 && recognizer.acceptWaveForm(buffer, count)) {
                        appendTranscript(transcript, extractText(recognizer.getResult()));
                    }
                }
                appendTranscript(transcript, extractText(recognizer.getFinalResult()));
                String text = transcript.toString().trim();
                if (!text.isBlank()) onText.accept(text);
            } finally {
                if (microphone.isOpen()) {
                    try { microphone.stop(); } catch (Exception ignored) {}
                    microphone.close();
                }
                line = null;
            }
        } catch (Exception exception) {
            if (recording) onError.accept(exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
        } finally {
            recording = false;
            line = null;
            releaseMicrophone();
            if (closed) closeModel();
        }
    }

    private static void appendTranscript(StringBuilder transcript, String part) {
        if (part == null || part.isBlank()) return;
        if (transcript.length() > 0) transcript.append(' ');
        transcript.append(part.trim());
    }

    static String extractText(String json) {
        if (json == null || json.isBlank()) return "";
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) return "";
            JsonElement text = root.getAsJsonObject().get("text");
            if (text == null || !text.isJsonPrimitive() || !text.getAsJsonPrimitive().isString()) {
                return "";
            }
            return repairCyrillicMojibake(text.getAsString().trim());
        } catch (RuntimeException malformedJson) {
            return "";
        }
    }

    /**
     * Repairs UTF-8 text that was mistakenly decoded as Windows-1251.
     * This is only applied when the input has the characteristic Cyrillic
     * mojibake markers and the conversion produces readable Cyrillic text.
     */
    private static String repairCyrillicMojibake(String text) {
        if (text.isEmpty() || !(text.contains("Р") || text.contains("С"))) {
            return text;
        }

        try {
            byte[] windows1251Bytes = text.getBytes(java.nio.charset.Charset.forName("windows-1251"));
            String repaired = new String(windows1251Bytes, java.nio.charset.StandardCharsets.UTF_8);

            long originalMarkers = text.chars().filter(c -> c == 'Р' || c == 'С').count();
            long repairedCyrillic = repaired.chars()
                    .filter(c -> c >= '\u0400' && c <= '\u04FF')
                    .count();

            return repairedCyrillic >= originalMarkers ? repaired : text;
        } catch (Exception ignored) {
            return text;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        stop();
        Thread activeWorker = worker;
        if (activeWorker != null && activeWorker != Thread.currentThread()) {
            try { activeWorker.join(1500L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }
        // Do not race native Vosk calls. If the worker did not exit in time,
        // leave cleanup to process shutdown rather than closing its model in use.
        if (activeWorker == null || !activeWorker.isAlive()) closeModel();
    }

    private void closeModel() {
        Model loaded = model.getAndSet(null);
        if (loaded != null) loaded.close();
    }
}
