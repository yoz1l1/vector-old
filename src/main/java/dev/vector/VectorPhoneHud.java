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

        rounded(context, x - 2, y + 2, 20, 25, 5, 0x80000000);
        rounded(context, x, y, 17, 24, 5, 0xFF9AAAB5);
        rounded(context, x + 1, y + 1, 15, 22, 4, 0xFF182532);
        rounded(context, x + 3, y + 4, 11, 15, 2, 0xFF061522);
        context.fill(x + 6, y + 2, x + 11, y + 3, 0xFF536B7A);
        context.fill(x + 7, y + 2, x + 10, y + 2, 0xFFB7D6E4);
        rounded(context, x + 6, y + 6, 5, 9, 2, 0xFF123E55);
        context.fill(x + 8, y + 7, x + 9, y + 13, 0xFF72DFF5);
        context.fill(x + 6, y + 9, x + 11, y + 10, 0xFF72DFF5);
        context.fill(x + 7, y + 17, x + 10, y + 18, 0xFF9CEBFA);
        context.fill(x + 8, y + 21, x + 9, y + 22, 0xFFE0EDF3);

        String key = compactKey(VectorClient.getPhoneKeyLabel());
        int keyWidth = client.textRenderer.getWidth(key);
        int capWidth = Math.max(18, keyWidth + 8);
        int capX = x + 8 - capWidth / 2;
        int capY = y + 26;
        rounded(context, capX - 1, capY - 1, capWidth + 2, 11, 4, 0xFF020408);
        rounded(context, capX, capY, capWidth, 9, 3, 0xFF52616D);
        rounded(context, capX + 1, capY + 1, capWidth - 2, 7, 2, 0xFF0A1119);
        context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(key),
                x + 8, capY + 1, 0xFFF0F7FA);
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
