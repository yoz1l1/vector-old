package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/**
 * Compact in-game VECTOR phone launcher. Each app opens its matching
 * functional section in the control panel.
 */
public final class VectorPhoneScreen extends Screen {
    private static final String[][] APPS = {
            {"ОБЗОР", "Статус и управление", "OVERVIEW"},
            {"ГОЛОС", "Микрофон и озвучка", "VOICE"},
            {"ИИ", "Groq и Gemini", "AI"},
            {"МОДУЛИ", "Встроенные и свои", "MODULES"},
            {"ВИД", "Цвета и интерфейс", "SETTINGS"},
            {"ПРОМПТ", "Правила помощника", "PROMPT"}
    };

    private int phoneX;
    private int phoneY;
    private int phoneWidth;
    private int phoneHeight;

    public VectorPhoneScreen() {
        super(Text.literal("VECTOR PHONE"));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Keep the game world visible behind the phone.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        phoneWidth = Math.min(360, width - 24);
        phoneHeight = Math.min(438, height - 20);
        phoneX = (width - phoneWidth) / 2;
        phoneY = (height - phoneHeight) / 2;

        drawRounded(context, phoneX - 3, phoneY - 3, phoneWidth + 6, phoneHeight + 6, 27, 0x66000000);
        drawRounded(context, phoneX, phoneY, phoneWidth, phoneHeight, 25, 0xFF344754);
        drawRounded(context, phoneX + 3, phoneY + 3, phoneWidth - 6, phoneHeight - 6, 22, 0xFF08131C);
        drawRounded(context, phoneX + 8, phoneY + 8, phoneWidth - 16, phoneHeight - 16, 18, 0xFF101F2A);

        drawRounded(context, phoneX + phoneWidth / 2 - 35, phoneY + 12, 70, 5, 3, 0xFF536B79);
        context.drawText(textRenderer, Text.literal("VECTOR OS"), phoneX + 22, phoneY + 33, 0xFFF1FAFF, true);
        String status = VectorConfig.aiEnabled ? "AI ONLINE" : "LOCAL MODE";
        int statusWidth = textRenderer.getWidth(status);
        context.drawText(textRenderer, Text.literal(status), phoneX + phoneWidth - statusWidth - 22,
                phoneY + 34, VectorConfig.aiEnabled ? 0xFF84E7BD : 0xFF9AB2C2, false);

        drawRounded(context, phoneX + 18, phoneY + 57, phoneWidth - 36, 1, 1, 0x775D899F);
        context.drawText(textRenderer, Text.literal("ПРИЛОЖЕНИЯ"), phoneX + 22, phoneY + 72, 0xFF8FDFFF, false);
        context.drawText(textRenderer, Text.literal("Выбери раздел VECTOR"), phoneX + 22, phoneY + 86, 0xFF9FB5C3, false);

        int gap = 10;
        int tileWidth = (phoneWidth - 54) / 2;
        int tileHeight = Math.min(72, Math.max(58, (phoneHeight - 178) / 3));
        int startX = phoneX + 18;
        int startY = phoneY + 110;
        for (int i = 0; i < APPS.length; i++) {
            int col = i % 2;
            int row = i / 2;
            int x = startX + col * (tileWidth + gap);
            int y = startY + row * (tileHeight + 10);
            boolean hovered = mouseX >= x && mouseX <= x + tileWidth
                    && mouseY >= y && mouseY <= y + tileHeight;
            int border = hovered ? 0xFF69CDEB : 0xFF29485B;
            drawRounded(context, x, y, tileWidth, tileHeight, 12, border);
            drawRounded(context, x + 1, y + 1, tileWidth - 2, tileHeight - 2, 11,
                    hovered ? 0xFF1B3A4B : 0xFF132B39);
            drawRounded(context, x + 10, y + 11, 4, tileHeight - 22, 2,
                    hovered ? 0xFF9AEAFF : 0xFF4E9AB8);
            context.drawText(textRenderer, Text.literal(APPS[i][0]), x + 23, y + 16,
                    hovered ? 0xFFFFFFFF : 0xFFE7F3F9, true);
            int maxSubtitleWidth = tileWidth - 32;
            String subtitle = fit(APPS[i][1], maxSubtitleWidth);
            context.drawText(textRenderer, Text.literal(subtitle), x + 23, y + 34,
                    0xFF9CB5C4, false);
            context.drawText(textRenderer, Text.literal("ОТКРЫТЬ  ›"), x + 23, y + tileHeight - 17,
                    hovered ? 0xFF9AEAFF : 0xFF6D96AA, false);
        }

        int footerY = phoneY + phoneHeight - 39;
        drawRounded(context, phoneX + 20, footerY - 7, phoneWidth - 40, 1, 1, 0x664A6E82);
        String menuKeyName = GLFW.glfwGetKeyName(VectorConfig.menuKey, 0);
        if (menuKeyName == null || menuKeyName.isBlank()) menuKeyName = "KEY " + VectorConfig.menuKey;
        context.drawText(textRenderer, Text.literal(menuKeyName.toUpperCase(java.util.Locale.ROOT) + "  ·  ЗАКРЫТЬ"),
                phoneX + 22, footerY + 3, 0xFF8CA8B8, false);
        context.drawText(textRenderer, Text.literal("ESC"), phoneX + phoneWidth - 48, footerY + 3, 0xFF8CA8B8, false);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int gap = 10;
        int tileWidth = (phoneWidth - 54) / 2;
        int tileHeight = Math.min(72, Math.max(58, (phoneHeight - 178) / 3));
        int startX = phoneX + 18;
        int startY = phoneY + 110;
        for (int i = 0; i < APPS.length; i++) {
            int col = i % 2;
            int row = i / 2;
            int x = startX + col * (tileWidth + gap);
            int y = startY + row * (tileHeight + 10);
            if (mouseX >= x && mouseX <= x + tileWidth && mouseY >= y && mouseY <= y + tileHeight) {
                if (client != null) client.setScreen(new VectorScreen(APPS[i][2]));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private String fit(String value, int maxWidth) {
        if (textRenderer.getWidth(value) <= maxWidth) return value;
        String result = value;
        while (!result.isEmpty() && textRenderer.getWidth(result + "…") > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result + "…";
    }

    private static void drawRounded(DrawContext context, int x, int y, int width, int height,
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
