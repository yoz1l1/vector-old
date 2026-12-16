package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.client.font.TextRenderer;

/** Shared restrained visual language for VECTOR's secondary screens. */
public final class VectorUiStyle {
    private VectorUiStyle() {}

    public static void drawBackdrop(DrawContext context, int width, int height) {
        context.fill(0, 0, width, height, 0xD807111B);
        context.fill(0, 0, width, 2, 0xFF163449);
        context.fill(0, 2, width, 3, 0x9957C8E8);
        for (int i = 0; i < 7; i++) {
            int y = Math.max(4, height / 7 * i);
            context.fill(0, y, width, y + 1, 0x100C83A8);
        }
        context.fill(12, 12, 13, height - 12, 0x3353A3C0);
        context.fill(width - 13, 12, width - 12, height - 12, 0x3353A3C0);
    }

    public static void drawPanel(DrawContext context, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) return;
        context.fill(x + 3, y + 4, x + width + 3, y + height + 4, 0x77000000);
        context.fill(x, y, x + width, y + height, 0xFF263B4A);
        context.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xF20D1A26);
        context.fill(x + 12, y + 12, x + width - 12, y + 13, 0x335C9DB5);
        context.fill(x + 14, y + 5, x + Math.min(width - 14, 110), y + 7, 0xFF55D8FF);
        context.fill(x + 14, y + 8, x + Math.min(width - 14, 54), y + 9, 0x7755D8FF);
    }

    public static void drawCard(DrawContext context, int x, int y, int width, int height, boolean selected) {
        int border = selected ? 0xFF5C9CB8 : 0x88516C7C;
        int fill = selected ? 0xE928485B : 0xC8172A38;
        context.fill(x, y, x + width, y + height, border);
        context.fill(x + 1, y + 1, x + width - 1, y + height - 1, fill);
        context.fill(x + 8, y + 3, x + width - 8, y + 4,
                selected ? 0x667DDFFF : 0x224A8299);
    }

    public static void drawHeading(DrawContext context, TextRenderer renderer,
                                   String title, String subtitle, int x, int y, int width) {
        context.drawText(renderer, Text.literal(title), x + 16, y + 13, 0xFFF2F8FC, true);
        if (subtitle != null && !subtitle.isBlank()) {
            context.drawText(renderer, Text.literal(renderer.trimToWidth(subtitle, Math.max(40, width - 32))),
                    x + 16, y + 30, 0xFF91ADBC, false);
        }
        context.fill(x + 14, y + 46, x + width - 14, y + 47, 0x335B9BB4);
    }

    public static void drawPill(DrawContext context, TextRenderer renderer, String label,
                                int x, int y, int width, int color) {
        context.fill(x, y, x + width, y + 18, 0xAA183447);
        context.fill(x, y, x + 2, y + 18, color);
        context.drawCenteredTextWithShadow(renderer, Text.literal(label),
                x + width / 2, y + 5, 0xFFDCEBF3);
    }
}
