package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Minimal transparent shortcut hint, positioned to the left of the vanilla hotbar. */
public final class VectorPhoneHud {
    private VectorPhoneHud() {}

    public static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden
                || client.currentScreen != null || !VectorConfig.showHud) return;

        int screenWidth = context.getScaledWindowWidth();
        int screenHeight = context.getScaledWindowHeight();
        int x = screenWidth / 2 - 91 - 20;
        int y = screenHeight - 39;

        // Only a small phone outline and screen: no tile, plate, glow, or backdrop.
        int line = 0xFF91CFE3;
        int glass = 0xCC163345;
        context.fill(x + 2, y, x + 9, y + 1, line);
        context.fill(x + 1, y + 1, x + 2, y + 14, line);
        context.fill(x + 9, y + 1, x + 10, y + 14, line);
        context.fill(x + 2, y + 14, x + 9, y + 15, line);
        context.fill(x + 3, y + 3, x + 8, y + 11, glass);
        context.fill(x + 4, y + 2, x + 7, y + 2, 0xFFB7EFFF);
        context.fill(x + 5, y + 12, x + 6, y + 12, 0xFFD8F4FF);

        String key = compactKey(VectorClient.getPhoneKeyLabel());
        int keyWidth = client.textRenderer.getWidth(key);
        context.drawText(client.textRenderer, Text.literal(key),
                x + 5 - keyWidth / 2, y + 17, 0xFFE2F2F8, false);
    }

    static String compactKey(String localizedName) {
        if (localizedName == null || localizedName.isBlank()) return "?";
        String value = localizedName.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (value) {
            case "SPACE" -> "SPC";
            case "LEFT SHIFT" -> "L-SH";
            case "RIGHT SHIFT" -> "R-SH";
            case "LEFT CONTROL" -> "L-CT";
            case "RIGHT CONTROL" -> "R-CT";
            case "LEFT ALT" -> "L-AL";
            case "RIGHT ALT" -> "R-AL";
            case "MOUSE 1" -> "M1";
            case "MOUSE 2" -> "M2";
            default -> value.length() > 5 ? value.substring(0, 5) : value;
        };
    }
}
