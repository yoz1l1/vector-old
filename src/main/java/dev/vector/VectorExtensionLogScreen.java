package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Read-only viewer for the persistent extension lifecycle log. */
public final class VectorExtensionLogScreen extends Screen {
    private final Screen parent;
    private List<String> lines = List.of();
    private String loadError;

    public VectorExtensionLogScreen(Screen parent) {
        super(Text.literal("Журнал расширений VECTOR"));
        this.parent = parent;
        reload();
    }

    private void reload() {
        try {
            Path file = VectorExtensionManager.getLogFile();
            if (file == null || !Files.isRegularFile(file)) {
                lines = List.of("Журнал пока пуст.");
                loadError = null;
                return;
            }
            List<String> all = Files.readAllLines(file, StandardCharsets.UTF_8);
            int start = Math.max(0, all.size() - 24);
            lines = List.copyOf(all.subList(start, all.size()));
            loadError = null;
        } catch (IOException | RuntimeException exception) {
            lines = List.of();
            loadError = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        int left = Math.max(12, (width - 620) / 2);
        int top = Math.max(12, (height - 330) / 2);
        int panelWidth = Math.min(620, width - 24);
        context.fill(left, top, left + panelWidth, top + 330, 0xEE101B26);
        context.drawText(textRenderer, Text.literal("ЖУРНАЛ РАСШИРЕНИЙ"), left + 14, top + 14, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Последние 24 записи · vector-data/logs/extensions.log"),
                left + 14, top + 32, 0xFF91A9B8, false);
        if (loadError != null) {
            context.drawText(textRenderer, Text.literal("Ошибка чтения: " + loadError),
                    left + 14, top + 58, 0xFFFF8C8C, false);
        } else {
            int y = top + 58;
            for (String line : lines) {
                String visible = line.length() > 92 ? line.substring(0, 89) + "..." : line;
                context.drawText(textRenderer, Text.literal(visible), left + 14, y, 0xFFD8E5ED, false);
                y += 10;
                if (y > top + 300) break;
            }
        }
        context.drawText(textRenderer, Text.literal("R · ОБНОВИТЬ"), left + 14, top + 312, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("ESC · НАЗАД"), left + panelWidth - 105, top + 312, 0xFF8BE0FF, false);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            if (client != null) client.setScreen(parent);
            return true;
        }
        if (keyCode == 82) {
            reload();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
