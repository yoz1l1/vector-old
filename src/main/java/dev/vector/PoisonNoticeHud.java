package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.text.Text;

/**
 * Private client-side medical reminder for the vanilla poison status effect.
 * The five-minute timer is refreshed by matching magic-damage packets for this player.
 */
public final class PoisonNoticeHud {
    private static final PoisonNoticeState STATE = new PoisonNoticeState();
    private static final int PANEL_WIDTH = 254;
    private static final int PANEL_HEIGHT = 82;
    private static final int CLOSE_SIZE = 16;

    private static Object trackedPlayer;
    private static Object trackedWorld;

    private PoisonNoticeHud() {}

    /** Must be called from END_CLIENT_TICK. */
    public static void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            reset();
            return;
        }
        ensureTrackedPlayer(client);
        STATE.tick(client.player.hasStatusEffect(StatusEffects.POISON), System.nanoTime());
    }

    /**
     * Called by the packet mixin before Minecraft processes entity damage.
     * Vanilla poison uses MAGIC damage; requiring an active poison effect excludes
     * unrelated physical damage, such as attacks and falls.
     */
    public static void onEntityDamage(MinecraftClient client, EntityDamageS2CPacket packet) {
        if (client == null || client.player == null || client.world == null || packet == null) return;
        ensureTrackedPlayer(client);
        if (packet.entityId() != client.player.getId()
                || !client.player.hasStatusEffect(StatusEffects.POISON)) return;

        try {
            DamageSource source = packet.createDamageSource(client.world);
            if (source.isOf(DamageTypes.MAGIC)) {
                STATE.recordPoisonDamage(System.nanoTime());
            }
        } catch (RuntimeException ignored) {
            // An unavailable damage source must not interrupt normal packet handling.
        }
    }

    /** Draws the reminder on the left side without blocking gameplay input. */
    public static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden) return;

        long now = System.nanoTime();
        if (!STATE.isVisible(now)) return;

        int screenWidth = context.getScaledWindowWidth();
        int screenHeight = context.getScaledWindowHeight();
        int width = Math.min(PANEL_WIDTH, screenWidth - 20);
        if (width < 190 || screenHeight < PANEL_HEIGHT + 12) return;

        int x = 10;
        int y = Math.max(8, (screenHeight - PANEL_HEIGHT) / 2);
        int closeX = x + width - CLOSE_SIZE - 8;
        int closeY = y + 7;

        boolean closeHovered = false;
        if (client.currentScreen instanceof ChatScreen) {
            closeHovered = contains(closeX, closeY, CLOSE_SIZE, CLOSE_SIZE,
                    scaledMouseX(client), scaledMouseY(client));
        }

        rounded(context, x - 1, y - 1, width + 2, PANEL_HEIGHT + 2, 9, 0xC84FC6DC);
        rounded(context, x, y, width, PANEL_HEIGHT, 8, 0xF5101A25);
        rounded(context, x + 1, y + 1, width - 2, PANEL_HEIGHT - 2, 7, 0xF513202D);
        context.fill(x + 1, y + 8, x + 4, y + PANEL_HEIGHT - 8, 0xFFFF7777);
        context.fill(x + 12, y + 1, x + width - 12, y + 2, 0xE66ADDF1);

        context.drawText(client.textRenderer, Text.literal("VECTOR · МЕДКАРТА"),
                x + 12, y + 9, 0xFF82E7F7, true);

        rounded(context, closeX, closeY, CLOSE_SIZE, CLOSE_SIZE, 4,
                closeHovered ? 0xE85B3038 : 0xA82A3947);
        context.drawText(client.textRenderer, Text.literal("×"),
                closeX + 4, closeY + 2, closeHovered ? 0xFFFFB2B2 : 0xFFE6EEF4, true);

        context.drawText(client.textRenderer, Text.literal("Обнаружено отравление"),
                x + 12, y + 30, 0xFFFFD1D1, true);
        context.drawText(client.textRenderer, Text.literal("Не забудьте вылечить его."),
                x + 12, y + 43, 0xFFF0F4F8, false);

        long remaining = STATE.remainingNanos(now);
        long seconds = (remaining + 999_999_999L) / 1_000_000_000L;
        String timer = String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L);
        context.drawText(client.textRenderer, Text.literal("Скроется через " + timer + " без нового урона"),
                x + 12, y + 64, 0xFFFFC77A, false);
    }

    /**
     * Closes the notice only while the chat screen has released the cursor.
     * Returns true when the close button consumed the click.
     */
    public static boolean handleCloseClick(MinecraftClient client, double rawMouseX, double rawMouseY) {
        if (client == null || !(client.currentScreen instanceof ChatScreen)) return false;
        long now = System.nanoTime();
        if (!STATE.isVisible(now)) return false;

        int screenWidth = client.getWindow().getScaledWidth();
        int screenHeight = client.getWindow().getScaledHeight();
        int windowWidth = Math.max(1, client.getWindow().getWidth());
        int windowHeight = Math.max(1, client.getWindow().getHeight());
        int width = Math.min(PANEL_WIDTH, screenWidth - 20);
        if (width < 190 || screenHeight < PANEL_HEIGHT + 12) return false;

        int x = 10;
        int y = Math.max(8, (screenHeight - PANEL_HEIGHT) / 2);
        int closeX = x + width - CLOSE_SIZE - 8;
        int closeY = y + 7;
        double mouseX = rawMouseX * screenWidth / windowWidth;
        double mouseY = rawMouseY * screenHeight / windowHeight;

        if (!contains(closeX, closeY, CLOSE_SIZE, CLOSE_SIZE, mouseX, mouseY)) return false;
        STATE.dismiss();
        return true;
    }

    public static void reset() {
        STATE.reset();
        trackedPlayer = null;
        trackedWorld = null;
    }

    private static void ensureTrackedPlayer(MinecraftClient client) {
        if (trackedPlayer == client.player && trackedWorld == client.world) return;
        STATE.reset();
        trackedPlayer = client.player;
        trackedWorld = client.world;
    }

    private static double scaledMouseX(MinecraftClient client) {
        return client.mouse.getX() * client.getWindow().getScaledWidth()
                / Math.max(1.0, client.getWindow().getWidth());
    }

    private static double scaledMouseY(MinecraftClient client) {
        return client.mouse.getY() * client.getWindow().getScaledHeight()
                / Math.max(1.0, client.getWindow().getHeight());
    }

    private static boolean contains(int x, int y, int width, int height, double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    private static void rounded(DrawContext context, int x, int y, int width, int height,
                                int radius, int color) {
        int r = Math.min(radius, Math.min(width, height) / 2);
        for (int row = 0; row < height; row++) {
            int inset = 0;
            if (row < r) {
                inset = r - 1 - (int) Math.floor(Math.sqrt(r * r - (r - row - 0.5) * (r - row - 0.5)));
            } else if (row >= height - r) {
                int d = row - (height - r);
                inset = r - 1 - (int) Math.floor(Math.sqrt(r * r - (d + 0.5) * (d + 0.5)));
            }
            context.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
        }
    }
}
