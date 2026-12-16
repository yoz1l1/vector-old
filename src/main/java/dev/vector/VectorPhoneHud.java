package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Compact phone shortcut hint positioned just left of the vanilla hotbar. */
public final class VectorPhoneHud {
    private VectorPhoneHud() {}

    public static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden
                || client.currentScreen != null || !VectorConfig.showHud) return;

        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        int x = sw / 2 - 91 - 34;
        int y = sh - 48;
        long now = System.currentTimeMillis();
        int edge = 0xAA4C91AE;
        int face = 0xD90C1721;
        rounded(context, x - 1, y - 1, 29, 42, 8, 0x553BD5F4);
        rounded(context, x, y, 27, 40, 8, face);
        rounded(context, x + 1, y + 1, 25, 38, 7, edge);
        rounded(context, x + 2, y + 2, 23, 36, 6, 0xF20B141E);
        context.fill(x + 5, y + 2, x + 22, y + 3, 0x447DEBFF);

        // Detailed 0.9-slot phone glyph: metal rail, glass, island, camera and home bar.
        rounded(context, x + 6, y + 3, 15, 21, 4, 0xFFB7C7D1);
        rounded(context, x + 7, y + 4, 13, 19, 3, 0xFF263B4B);
        rounded(context, x + 8, y + 5, 11, 16, 2, 0xFF0D2738);
        context.fill(x + 9, y + 6, x + 18, y + 7, 0xFF24546C);
        context.fill(x + 10, y + 8, x + 17, y + 9, 0xFF163D54);
        rounded(context, x + 11, y + 6, 5, 2, 1, 0xFF02070B);
        context.fill(x + 12, y + 11, x + 14, y + 13, 0xFF6DDBF4);
        context.fill(x + 15, y + 11, x + 17, y + 13, 0xFF3B8EAC);
        context.fill(x + 11, y + 15, x + 17, y + 16, 0xFF9EEBFA);
        context.fill(x + 11, y + 18, x + 16, y + 19, 0xFF3F91AF);
        rounded(context, x + 12, y + 21, 3, 1, 1, 0xFFE0EDF3);
        context.fill(x + 7, y + 8, x + 8, y + 16, 0xFFDAE8EF);
        context.fill(x + 19, y + 9, x + 20, y + 14, 0xFF8DA8B8);

        String key = keyName(VectorConfig.phoneKey);
        int keyWidth = client.textRenderer.getWidth(key);
        context.drawText(client.textRenderer, Text.literal(key),
                x + (27 - keyWidth) / 2, y + 27, 0xFFF2F8FC, true);
        int pulse = 70 + (int)(38 * (0.5 + 0.5 * Math.sin(now / 420.0)));
        context.fill(x + 7, y + 37, x + 20, y + 38, (pulse << 24) | 0x0076DFFF);
    }

    private static String keyName(int code) {
        String name = GLFW.glfwGetKeyName(code, 0);
        if (name != null && !name.isBlank()) return name.toUpperCase(java.util.Locale.ROOT);
        return switch (code) {
            case GLFW.GLFW_KEY_SPACE -> "SPC";
            case GLFW.GLFW_KEY_ESCAPE -> "ESC";
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> "ENT";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> "SH";
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> "CTRL";
            case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> "ALT";
            case GLFW.GLFW_KEY_UP -> "↑";
            case GLFW.GLFW_KEY_DOWN -> "↓";
            case GLFW.GLFW_KEY_LEFT -> "←";
            case GLFW.GLFW_KEY_RIGHT -> "→";
            default -> code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F12
                    ? "F" + (code - GLFW.GLFW_KEY_F1 + 1) : "K";
        };
    }

    private static void rounded(DrawContext context, int x, int y, int width, int height,
                                int color) {
        rounded(context, x, y, width, height, Math.min(7, height / 2), color);
    }

    private static void rounded(DrawContext context, int x, int y, int width, int height,
                                int radius, int color) {
        int r = Math.min(radius, Math.min(width, height) / 2);
        for (int row = 0; row < height; row++) {
            int inset = 0;
            if (row < r) inset = r - 1 - (int)Math.floor(Math.sqrt(r * r - (r - row - 0.5) * (r - row - 0.5)));
            else if (row >= height - r) {
                int d = row - (height - r);
                inset = r - 1 - (int)Math.floor(Math.sqrt(r * r - (d + 0.5) * (d + 0.5)));
            }
            context.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
        }
    }
}
