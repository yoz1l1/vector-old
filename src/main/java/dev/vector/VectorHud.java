package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.random.Random;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Private client HUD messages; nothing is sent to the server chat. */
public final class VectorHud {
    private static volatile String request = "";
    private static volatile String response = "";
    private static volatile long visibleUntil;
    private static volatile long shownAt;
    private static volatile String providerNotice = "";
    private static volatile long responseToken;
    private static volatile boolean showResponseText = true;
    private static final long HUD_DISPLAY_DURATION_MS = 5500L;
    private static float scrollPosition;

    private VectorHud() {}

    public static void setRequest(String value) {
        request = value == null ? "" : value;
        response = "";
        providerNotice = "";
        shownAt = System.currentTimeMillis();
        visibleUntil = shownAt + HUD_DISPLAY_DURATION_MS;
    }

    public static void setStreamingResponse(String value) {
        // Keep the complete response stable; never print one word at a time
        // while speech synthesis is playing.
        if (showResponseText) response = value == null ? "" : value;
        visibleUntil = Long.MAX_VALUE;
    }

    public static void setResponse(String value) {
        setResponse(value, VectorConfig.ttsEnabled, true);
    }

    public static void setResponse(String value, boolean speak, boolean showText) {
        String message = value == null ? "" : value;
        showResponseText = showText;
        if (!showText) {
            request = "";
            response = "";
        } else {
            response = message;
        }
        if (shownAt == 0L) shownAt = System.currentTimeMillis();
        long token = ++responseToken;
        boolean shouldSpeak = speak && VectorConfig.ttsEnabled
                && !message.isBlank() && !message.startsWith("Анализирую");
        boolean processing = message.startsWith("Анализирую");
        visibleUntil = (shouldSpeak || processing) ? Long.MAX_VALUE : System.currentTimeMillis() + HUD_DISPLAY_DURATION_MS;
        if (shouldSpeak) {
            if (VectorConfig.voiceSounds) playVoiceSound();
            VoiceOutput.speak(message, () -> {
                if (responseToken == token) {
                    request = "";
                    response = "";
                    visibleUntil = 0L;
                    shownAt = 0L;
                    showResponseText = true;
                }
            });
        }
    }

    public static void playVoiceStart() {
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
            case "sonar" -> "block.note_block.pling";
            case "bloom" -> "block.conduit.activate";
            case "ripple" -> "block.respawn_anchor.charge";
            default -> "block.note_block.hat";
        });
    }

    private static float soundPitch(String name) {
        return switch (name) {
            case "glass" -> 1.12f;
            case "pulse" -> 0.82f;
            case "sonar" -> 1.28f;
            case "bloom" -> 0.94f;
            case "ripple" -> 0.72f;
            default -> 1.0f;
        };
    }

    public static void setProviderNotice(String value) { providerNotice = value == null ? "" : value; }

    public static void clear() {
        responseToken++;
        request = "";
        response = "";
        shownAt = 0L;
        visibleUntil = 0L;
    }

    public static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden) return;

        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        if (VectorConfig.showHud) renderPhoneShortcut(context, client, sw, sh);

        long now = System.currentTimeMillis();
        if (now >= visibleUntil || (request.isBlank() && response.isBlank())) {
            clear();
            return;
        }
        int panelWidth = Math.min(310, sw - 18);
        if (panelWidth < 150) return;
        int textWidth = panelWidth - 28;
        List<net.minecraft.text.OrderedText> req = request.isBlank()
                ? new ArrayList<>() : client.textRenderer.wrapLines(Text.literal(request), textWidth);
        List<net.minecraft.text.OrderedText> res = response.isBlank()
                ? new ArrayList<>() : client.textRenderer.wrapLines(Text.literal(response), textWidth);

        int maxLines = 5;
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

    private static void renderPhoneShortcut(DrawContext context, MinecraftClient client, int sw, int sh) {
        // Compact phone-shaped marker placed immediately to the left of the hotbar.
        int x = sw / 2 - 121;
        int y = sh - 35;
        rounded(context, x - 1, y - 1, 24, 36, 7, 0xFF02070B);
        rounded(context, x, y, 22, 34, 6, 0xFF263746);
        rounded(context, x + 2, y + 3, 18, 27, 4, 0xFF102432);
        context.fill(x + 8, y + 1, x + 14, y + 2, 0xFF8DA8B7);
        context.fill(x + 9, y + 31, x + 13, y + 32, 0xFF8DA8B7);

        // Key cap: a thin black outline keeps the shortcut legible over the world.
        rounded(context, x + 4, y + 11, 14, 13, 4, 0xFF03070A);
        rounded(context, x + 5, y + 12, 12, 11, 3, 0xFF31566C);
        String key = GLFW.glfwGetKeyName(VectorConfig.menuKey, 0);
        if (key == null || key.isBlank()) key = "J";
        key = key.toUpperCase(java.util.Locale.ROOT);
        if (key.length() > 2) key = key.substring(0, 2);
        int keyWidth = client.textRenderer.getWidth(key);
        context.drawText(client.textRenderer, Text.literal(key), x + 11 - keyWidth / 2,
                y + 15, 0xFFFFFFFF, true);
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
