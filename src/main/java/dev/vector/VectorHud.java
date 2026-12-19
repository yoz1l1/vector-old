package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.random.Random;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/** Private client HUD messages; nothing is sent to the server chat. */
public final class VectorHud {
    private static volatile String request = "";
    private static volatile String response = "";
    private static volatile String currentMessage = "";
    private static volatile long visibleUntil;
    private static volatile long shownAt;
    private static volatile String providerNotice = "";
    private static volatile long responseToken;
    private static volatile boolean speechStartedForRequest;
    private static volatile boolean phoneOutputMode;
    private static volatile long lastStreamingUpdateAt;
    private static float scrollPosition;

    private VectorHud() {}

    /** Redirects the shared game-agent response channel into the phone transcript only. */
    public static boolean isPhoneOutputMode() { return phoneOutputMode; }

    public static void setPhoneOutputMode(boolean enabled) {
        phoneOutputMode = enabled;
        if (enabled) {
            responseToken++;
            request = "";
            response = "";
            currentMessage = "";
            providerNotice = "";
            visibleUntil = 0L;
            shownAt = 0L;
            lastStreamingUpdateAt = 0L;
            speechStartedForRequest = false;
        } else {
            clear();
        }
    }

    public static void setRequest(String value) {
        responseToken++;
        if (phoneOutputMode) {
            request = "";
            response = "";
            currentMessage = "";
            visibleUntil = 0L;
            return;
        }
        speechStartedForRequest = false;
        scrollPosition = 0f;
        request = value == null ? "" : value;
        response = "";
        currentMessage = "";
        providerNotice = "";
        shownAt = System.currentTimeMillis();
        visibleUntil = shownAt + 5000L;
    }

    /** Prevents finalization from starting a second TTS pass after streamed speech began. */
    public static void markSpeechStarted() {
        if (phoneOutputMode) return;
        speechStartedForRequest = true;
    }

    /** Called after the streamed audio queue has fully drained. */
    public static void markSpeechFinished() {
        if (phoneOutputMode) return;
        // Always end the live panel, including text-only streams and cancelled TTS.
        visibleUntil = System.currentTimeMillis() + 4_000L;
        lastStreamingUpdateAt = 0L;
    }

    public static String getCurrentMessage() {
        return currentMessage;
    }

    public static void setStreamingResponse(String value) {
        currentMessage = value == null ? "" : value;
        if (phoneOutputMode) return;
        response = value == null ? "" : value;
        lastStreamingUpdateAt = System.currentTimeMillis();
        visibleUntil = Long.MAX_VALUE;
    }

    public static void setResponse(String value) {
        currentMessage = value == null ? "" : value;
        if (phoneOutputMode) return;
        boolean errorReply = value != null && (value.startsWith("Ошибка")
                || value.startsWith("Не удалось") || value.startsWith("Нейросеть"));
        // The streamed text is already visible. Finalization must not replace it
        // with a second unprefixed variant or start speech more than once.
        // Once streamed speech has begun, its playback-synchronised text is the
        // only HUD source. Never flash the final LLM string over it before audio
        // progress catches up.
        // When TTS is enabled, never publish the completed model answer before
        // Piper playback starts. The playback progress callback is the sole source
        // of visible reply text, so the HUD cannot flash a full answer and then
        // rewind to the spoken prefix. Errors remain visible immediately.
        if (value != null && !value.isBlank() && (!VectorConfig.ttsEnabled || errorReply))
            response = value;
        if (shownAt == 0L) shownAt = System.currentTimeMillis();
        long token = ++responseToken;
        boolean processing = value != null && value.startsWith("Анализирую");
        visibleUntil = (VectorConfig.ttsEnabled || processing)
                ? Long.MAX_VALUE : System.currentTimeMillis() + 4000L;
        if (value != null && !value.isBlank() && !processing) {
            if (VectorConfig.voiceSounds && !speechStartedForRequest) playVoiceSound();
            if (VectorConfig.ttsEnabled && !speechStartedForRequest) {
                speechStartedForRequest = true;
                VoiceOutput.speak(value, () -> {
                    if (responseToken == token) {
                        // Keep the finished dialogue visible briefly, then let
                        // render() fade it out over the final 650 ms.
                        visibleUntil = System.currentTimeMillis() + 4000L;
                    }
                });
            }
        }
    }

    public static void playVoiceStart() {
        if (phoneOutputMode) return;
        if (!VectorConfig.voiceSounds || MinecraftClient.getInstance().player == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        Identifier startEvent = soundEvent(VectorConfig.voiceStartSound);
        client.getSoundManager().play(new PositionedSoundInstance(startEvent,
                SoundCategory.MASTER, VectorConfig.soundVolume, soundPitch(VectorConfig.voiceStartSound), Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }

    private static void playVoiceSound() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        Identifier event = soundEvent(VectorConfig.responseSound);
        client.getSoundManager().play(new PositionedSoundInstance(event, SoundCategory.MASTER,
                VectorConfig.soundVolume, soundPitch(VectorConfig.responseSound), Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }

    private static Identifier soundEvent(String name) {
        return Identifier.of("minecraft", switch (name) {
            case "ping" -> "entity.experience_orb.pickup";
            case "glass" -> "block.amethyst_block.hit";
            case "pulse" -> "block.beacon.activate";
            case "sonar", "bit" -> "block.note_block.pling";
            case "bloom" -> "block.conduit.activate";
            case "ripple" -> "block.respawn_anchor.charge";
            case "bell" -> "block.note_block.bell";
            case "chime" -> "block.note_block.chime";
            case "harp" -> "block.note_block.harp";
            case "xylophone" -> "block.note_block.xylophone";
            case "flute" -> "block.note_block.flute";
            case "cowbell" -> "block.note_block.cow_bell";
            case "guitar" -> "block.note_block.guitar";
            case "iron_xylophone" -> "block.note_block.iron_xylophone";
            case "banjo" -> "block.note_block.banjo";
            default -> "block.note_block.hat";
        });
    }

    private static float soundPitch(String name) {
        return switch (name) {
            case "glass" -> 1.12f;
            case "pulse" -> 0.82f;
            case "sonar", "flute" -> 1.28f;
            case "bloom" -> 0.94f;
            case "ripple" -> 0.72f;
            case "bell" -> 1.08f;
            case "chime" -> 1.22f;
            case "harp" -> 0.96f;
            case "xylophone" -> 1.10f;
            case "bit" -> 1.34f;
            case "cowbell" -> 0.88f;
            case "guitar" -> 0.92f;
            case "iron_xylophone" -> 1.14f;
            case "banjo" -> 0.98f;
            default -> 1.0f;
        };
    }

    public static void setProviderNotice(String value) { providerNotice = value == null ? "" : value; }

    public static void clear() {
        responseToken++;
        scrollPosition = 0f;
        request = "";
        response = "";
        shownAt = 0L;
        visibleUntil = 0L;
        lastStreamingUpdateAt = 0L;
    }

    public static void render(DrawContext context) {
        if (phoneOutputMode) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden) return;

        long now = System.currentTimeMillis();
        // A failed audio callback must never leave the live dialogue on screen forever.
        if (visibleUntil == Long.MAX_VALUE && lastStreamingUpdateAt > 0L
                && now - lastStreamingUpdateAt > 15_000L) {
            visibleUntil = now + 1_000L;
            lastStreamingUpdateAt = 0L;
        }
        if (now >= visibleUntil || (request.isBlank() && response.isBlank())) {
            clear();
            return;
        }

        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        int panelWidth = Math.min(380, sw - 18);
        if (panelWidth < 150) return;
        int textWidth = panelWidth - 28;
        List<net.minecraft.text.OrderedText> req = request.isBlank()
                ? new ArrayList<>() : client.textRenderer.wrapLines(Text.literal(request), textWidth);
        List<net.minecraft.text.OrderedText> res = response.isBlank()
                ? new ArrayList<>() : client.textRenderer.wrapLines(Text.literal(response), textWidth);

        int maxLines = 9;
        int total = req.size() + res.size();
        int shown = Math.min(total, maxLines);
        int lineHeight = 9;
        int panelHeight = 22 + shown * lineHeight;
        int x = sw - panelWidth - 10;
        int y = Math.max(8, sh - panelHeight - 52);
        float fade = MathHelper.clamp((visibleUntil - now) / 650.0f, 0.0f, 1.0f);
        float pulse = 0.5f + 0.5f * (float)Math.sin(now / 680.0);
        int alpha = MathHelper.clamp((int)(226 * fade), 0, 226);
        int edge = MathHelper.clamp((int)((145 + pulse * 55) * fade), 0, 200);
        int textAlpha = MathHelper.clamp((int)(255 * fade), 0, 255);

        rounded(context, x - 1, y - 1, panelWidth + 2, panelHeight + 2, 8, (edge << 24) | 0x0038BFE8);
        rounded(context, x, y, panelWidth, panelHeight, 7, (alpha << 24) | 0x00081119);
        context.fill(x + 8, y + 1, x + panelWidth - 8, y + 2, (edge << 24) | 0x0075E6FF);
        context.fill(x + 7, y + 7, x + 8, y + panelHeight - 7, (edge << 24) | 0x0038CFFF);

        context.drawText(client.textRenderer, Text.literal("VECTOR"), x + 13, y + 5,
                (textAlpha << 24) | 0x007DEBFF, true);
        context.drawText(client.textRenderer, Text.literal("● LIVE"), x + panelWidth - 43, y + 5,
                (Math.min(textAlpha, 190) << 24) | 0x008DA7B8, false);

        float targetScroll = Math.max(0, total - maxLines);
        scrollPosition = MathHelper.lerp(0.28f, scrollPosition, targetScroll);
        int skip = Math.min(total, (int) scrollPosition);
        float fractionalScroll = scrollPosition - skip;
        context.enableScissor(x + 8, y + 13, x + panelWidth - 8, y + panelHeight - 4);
        context.getMatrices().push();
        context.getMatrices().translate(0.0, -fractionalScroll * lineHeight, 0.0);
        int lineY = y + 15;
        int reqSkip = Math.min(skip, req.size());
        for (int i = reqSkip; i < req.size() && lineY < y + panelHeight + lineHeight; i++) {
            context.drawText(client.textRenderer, req.get(i), x + 13, lineY,
                    (Math.min(textAlpha, 150) << 24) | 0x00AFC2D1, false);
            lineY += lineHeight;
        }
        int resSkip = Math.max(0, skip - req.size());
        for (int i = resSkip; i < res.size() && lineY < y + panelHeight + lineHeight; i++) {
            context.drawText(client.textRenderer, res.get(i), x + 13, lineY,
                    (textAlpha << 24) | 0x00F2FAFF, false);
            lineY += lineHeight;
        }
        context.getMatrices().pop();
        context.disableScissor();
    }

    private static void rounded(DrawContext c, int x, int y, int w, int h, int radius, int color) {
        int r = Math.min(radius, Math.min(w, h) / 2);
        for (int row = 0; row < h; row++) {
            int inset = 0;
            if (row < r) inset = r - 1 - (int)Math.floor(Math.sqrt(r*r - (r-row-0.5)*(r-row-0.5)));
            else if (row >= h-r) {
                int d = row-(h-r);
                inset = r - 1 - (int)Math.floor(Math.sqrt(r*r - (d+0.5)*(d+0.5)));
            }
            c.fill(x + inset, y + row, x + w - inset, y + row + 1, color);
        }
    }
}
