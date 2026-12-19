package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Short-lived, private client-side notifications. Nothing is sent to server chat. */
public final class VectorToastHud {
    private static final int MAX_TOASTS = 4;
    private static final long LIFETIME_MS = 5_600L;
    private static final long ANIMATION_MS = 240L;
    private static final long FADE_MS = 650L;
    private static final ArrayDeque<Toast> TOASTS = new ArrayDeque<>();

    private record Toast(String title, String message, long createdAt, long expiresAt) {}

    private VectorToastHud() {}

    public static void show(String title, String message) {
        if (message == null || message.isBlank()) return;
        // A phone-originated request must never leak its reply or error into a side toast.
        if (VectorHud.isPhoneOutputMode() || VectorPhoneScreen.isOpen()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        if (!client.isOnThread()) {
            client.execute(() -> show(title, message));
            return;
        }

        long now = System.currentTimeMillis();
        String safeTitle = limit(title == null || title.isBlank() ? "VECTOR" : title.trim(), 40);
        String safeMessage = limit(message.trim(), 220);
        while (TOASTS.size() >= MAX_TOASTS) TOASTS.removeFirst();
        TOASTS.addLast(new Toast(safeTitle, safeMessage, now, now + LIFETIME_MS));
        playNotificationSound();
    }

    /** Used by buttons in secondary Vector screens that use vanilla widgets. */
    public static void playClick() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!VectorConfig.uiSounds || client == null || client.player == null) return;
        play(client, VectorConfig.clickSound, 1.0f);
    }

    private static void playNotificationSound() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!VectorConfig.uiSounds || client == null || client.player == null) return;
        play(client, "sonar", 1.12f);
    }

    private static void play(MinecraftClient client, String sound, float pitch) {
        Identifier event = Identifier.of("minecraft", switch (sound == null ? "" : sound) {
            case "ping" -> "entity.experience_orb.pickup";
            case "glass" -> "block.amethyst_block.hit";
            case "pulse" -> "block.beacon.activate";
            case "bloom" -> "block.conduit.activate";
            case "ripple" -> "block.respawn_anchor.charge";
            case "sonar" -> "block.note_block.pling";
            default -> "block.note_block.hat";
        });
        client.getSoundManager().play(new PositionedSoundInstance(event, SoundCategory.MASTER,
                MathHelper.clamp(VectorConfig.soundVolume, 0.0f, 1.0f), pitch,
                Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE,
                0, 0, 0, true));
    }

    public static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden) return;

        long now = System.currentTimeMillis();
        while (!TOASTS.isEmpty() && now >= TOASTS.peekFirst().expiresAt()) TOASTS.removeFirst();
        if (TOASTS.isEmpty()) return;

        int screenWidth = context.getScaledWindowWidth();
        int screenHeight = context.getScaledWindowHeight();
        int panelWidth = Math.min(310, screenWidth - 24);
        if (panelWidth < 150) return;

        List<Toast> visible = new ArrayList<>(TOASTS);
        int y = Math.max(10, screenHeight / 2 - (visible.size() * 50) / 2);
        for (int i = 0; i < visible.size(); i++) {
            Toast toast = visible.get(i);
            float enter = MathHelper.clamp((now - toast.createdAt()) / (float) ANIMATION_MS, 0.0f, 1.0f);
            float fade = MathHelper.clamp((toast.expiresAt() - now) / (float) FADE_MS, 0.0f, 1.0f);
            float alpha = ease(enter) * fade;
            if (alpha <= 0.01f) continue;

            int panelHeight = 44;
            int x = -panelWidth + Math.round((panelWidth + 12) * ease(enter));
            int a = MathHelper.clamp(Math.round(238 * alpha), 0, 238);
            int edge = MathHelper.clamp(Math.round(220 * alpha), 0, 220);
            int textAlpha = MathHelper.clamp(Math.round(255 * alpha), 0, 255);

            rounded(context, x, y, panelWidth, panelHeight, 8, (a << 24) | 0x000B1420);
            context.fill(x, y + 7, x + 3, y + panelHeight - 7, (edge << 24) | 0x004BD8F2);
            context.fill(x + 12, y + 1, x + panelWidth - 12, y + 2, (edge << 24) | 0x0065DFF5);

            context.drawText(client.textRenderer, Text.literal(toast.title()),
                    x + 12, y + 7, (textAlpha << 24) | 0x008BE7FA, true);
            List<OrderedText> lines = client.textRenderer.wrapLines(Text.literal(toast.message()), panelWidth - 26);
            int lineY = y + 21;
            for (int line = 0; line < Math.min(2, lines.size()); line++) {
                context.drawText(client.textRenderer, lines.get(line), x + 12, lineY,
                        (textAlpha << 24) | 0x00EDF5FA, false);
                lineY += 9;
            }
            y += 50;
        }
    }

    private static float ease(float value) {
        float t = MathHelper.clamp(value, 0.0f, 1.0f);
        return 1.0f - (1.0f - t) * (1.0f - t);
    }

    private static String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength - 1) + "…";
    }

    private static void rounded(DrawContext context, int x, int y, int width, int height, int radius, int color) {
        int r = Math.min(radius, Math.min(width, height) / 2);
        for (int row = 0; row < height; row++) {
            int inset = 0;
            if (row < r) inset = r - 1 - (int) Math.floor(Math.sqrt(r * r - (r - row - 0.5) * (r - row - 0.5)));
            else if (row >= height - r) {
                int d = row - (height - r);
                inset = r - 1 - (int) Math.floor(Math.sqrt(r * r - (d + 0.5) * (d + 0.5)));
            }
            context.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
        }
    }
}
