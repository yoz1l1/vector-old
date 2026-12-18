package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

/** Small handset shortcut placed beside the vanilla hotbar. */
public final class VectorPhoneHud {
    private VectorPhoneHud() {}

    public static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options == null || client.options.hudHidden
                || (client.currentScreen != null && !(client.currentScreen instanceof VectorPhoneScreen))
                || !VectorConfig.showHud) return;

        int screenWidth = context.getScaledWindowWidth();
        int screenHeight = context.getScaledWindowHeight();
        int x = screenWidth / 2 - 91 - 25;
        int y = screenHeight - 37;

        // Compact iPhone-like handset: metallic bezel, Dynamic Island and chat preview.
        rounded(context, x - 2, y + 2, 24, 28, 7, 0x80000000);
        rounded(context, x, y, 21, 27, 7, 0xFFAFBAC2);
        rounded(context, x + 1, y + 1, 19, 25, 6, 0xFF273847);
        rounded(context, x + 2, y + 2, 17, 23, 5, 0xFF080F18);
        rounded(context, x + 4, y + 5, 13, 16, 3, 0xFF102434);
        rounded(context, x + 7, y + 2, 7, 2, 1, 0xFF020407);
        context.fill(x + 5, y + 8, x + 6, y + 9, 0xFF71DDF4);
        rounded(context, x + 7, y + 8, 8, 3, 2, 0xFF27627A);
        rounded(context, x + 5, y + 13, 9, 2, 1, 0xFF86C8DB);
        rounded(context, x + 5, y + 17, 6, 2, 1, 0xFF527E93);
        rounded(context, x + 8, y + 23, 5, 1, 1, 0xFFB9C9D2);

        String key = compactKey(VectorClient.getPhoneKeyLabel());
        int keyWidth = client.textRenderer.getWidth(key);
        int capWidth = Math.max(18, keyWidth + 8);
        int capX = x + 10 - capWidth / 2;
        int capY = y + 29;
        rounded(context, capX - 1, capY - 1, capWidth + 2, 11, 4, 0xFF020408);
        rounded(context, capX, capY, capWidth, 9, 3, 0xFF52616D);
        rounded(context, capX + 1, capY + 1, capWidth - 2, 7, 2, 0xFF0A1119);
        context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(key),
                x + 10, capY + 1, 0xFFF0F7FA);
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

    private static void rounded(DrawContext context, int x, int y, int width, int height,
                                int radius, int color) {
        int r = Math.min(radius, Math.min(width, height) / 2);
        for (int row = 0; row < height; row++) {
            int inset = 0;
            if (row < r) {
                inset = r - 1 - (int) Math.floor(Math.sqrt(
                        r * r - (r - row - 0.5) * (r - row - 0.5)));
            } else if (row >= height - r) {
                int d = row - (height - r);
                inset = r - 1 - (int) Math.floor(Math.sqrt(
                        r * r - (d + 0.5) * (d + 0.5)));
            }
            context.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
        }
    }
}
