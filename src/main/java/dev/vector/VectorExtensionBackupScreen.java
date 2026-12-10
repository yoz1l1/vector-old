package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.List;

/** Explicit recovery UI for previously uninstalled extension backups. */
public final class VectorExtensionBackupScreen extends Screen {
    private final Screen parent;
    private List<String> backups = List.of();
    private int page;

    public VectorExtensionBackupScreen(Screen parent) {
        super(Text.literal("Резервные копии расширений"));
        this.parent = parent;
        reload();
    }

    private void reload() {
        backups = VectorExtensionStore.getAvailableBackupNames();
        int pageCount = Math.max(1, (backups.size() + 7) / 8);
        page = Math.max(0, Math.min(page, pageCount - 1));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        int panelWidth = Math.min(620, width - 24);
        int left = (width - panelWidth) / 2;
        int top = Math.max(12, (height - 350) / 2);
        context.fill(left, top, left + panelWidth, top + 350, 0xEE101B26);
        context.drawText(textRenderer, Text.literal("ВОССТАНОВЛЕНИЕ РАСШИРЕНИЙ"),
                left + 14, top + 14, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Восстановление всегда требует нового одобрения."),
                left + 14, top + 32, 0xFF91A9B8, false);
        context.drawText(textRenderer, Text.literal("Все разрешения после восстановления выключены."),
                left + 14, top + 44, 0xFF91A9B8, false);

        int start = page * 8;
        if (backups.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Подходящих резервных копий нет."),
                    left + 14, top + 82, 0xFFD8E5ED, false);
        } else {
            for (int i = start; i < Math.min(start + 8, backups.size()); i++) {
                int row = i - start;
                int y = top + 66 + row * 30;
                String name = backups.get(i);
                context.fill(left + 12, y, left + panelWidth - 12, y + 25, 0x66304455);
                String visible = name.length() > 45 ? name.substring(0, 42) + "..." : name;
                context.drawText(textRenderer, Text.literal(visible), left + 20, y + 9, 0xFFD8E5ED, false);
                int buttonX = left + panelWidth - 142;
                context.fill(buttonX, y + 2, buttonX + 118, y + 23, 0xFF23465A);
                context.drawBorder(buttonX, y + 2, 118, 21, 0xFF5595B5);
                context.drawCenteredTextWithShadow(textRenderer, Text.literal("ВОССТАНОВИТЬ"),
                        buttonX + 59, y + 8, 0xFFFFFFFF);
            }
        }

        int footerY = top + 324;
        context.drawText(textRenderer, Text.literal((page + 1) + " / " + Math.max(1, (backups.size() + 7) / 8)),
                left + panelWidth / 2 - 12, footerY + 6, 0xFF91A9B8, false);
        drawFooterButton(context, left + 14, footerY, 92, "ОБНОВИТЬ");
        drawFooterButton(context, left + 116, footerY, 92, "НАЗАД");
        if (page > 0) drawFooterButton(context, left + panelWidth - 194, footerY, 84, "НАЗАД");
        if ((page + 1) * 8 < backups.size()) drawFooterButton(context, left + panelWidth - 102, footerY, 88, "ДАЛЕЕ");
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawFooterButton(DrawContext context, int x, int y, int buttonWidth, String label) {
        context.fill(x, y, x + buttonWidth, y + 22, 0xFF23465A);
        context.drawBorder(x, y, buttonWidth, 22, 0xFF5595B5);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(label),
                x + buttonWidth / 2, y + 7, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int panelWidth = Math.min(620, width - 24);
        int left = (width - panelWidth) / 2;
        int top = Math.max(12, (height - 350) / 2);
        int start = page * 8;
        for (int i = start; i < Math.min(start + 8, backups.size()); i++) {
            int row = i - start;
            int y = top + 66 + row * 30;
            int buttonX = left + panelWidth - 142;
            if (mouseX >= buttonX && mouseX <= buttonX + 118
                    && mouseY >= y + 2 && mouseY <= y + 23) {
                VectorToastHud.playClick();
                String backup = backups.get(i);
                boolean restored = VectorExtensionStore.restoreBackup(backup);
                String message = restored
                        ? "Резервная копия восстановлена как ожидающее одобрения расширение. Все разрешения выключены."
                        : "Не удалось восстановить резервную копию. Исходные файлы сохранены, проверь журнал.";
                VectorToastHud.show("VECTOR · BACKUP", message);
                if (restored) {
                    if (client != null) client.setScreen(parent);
                } else {
                    reload();
                }
                return true;
            }
        }

        int footerY = top + 324;
        if (mouseX >= left + 14 && mouseX <= left + 106
                && mouseY >= footerY && mouseY <= footerY + 22) {
            VectorToastHud.playClick();
            reload();
            return true;
        }
        if (mouseX >= left + 116 && mouseX <= left + 208
                && mouseY >= footerY && mouseY <= footerY + 22) {
            VectorToastHud.playClick();
            if (client != null) client.setScreen(parent);
            return true;
        }
        if (page > 0 && mouseX >= left + panelWidth - 194 && mouseX <= left + panelWidth - 110
                && mouseY >= footerY && mouseY <= footerY + 22) {
            VectorToastHud.playClick();
            page--;
            return true;
        }
        if ((page + 1) * 8 < backups.size()
                && mouseX >= left + panelWidth - 102 && mouseX <= left + panelWidth - 14
                && mouseY >= footerY && mouseY <= footerY + 22) {
            VectorToastHud.playClick();
            page++;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            if (client != null) client.setScreen(parent);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
