package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Read-only in-game review of inert extension proposal documents. */
public final class VectorExtensionDraftReviewScreen extends Screen {
    private final Screen parent;
    private List<Path> drafts = List.of();
    private int selectedIndex;
    private String selectedText = "";
    private String loadError = "";

    public VectorExtensionDraftReviewScreen(Screen parent) {
        super(Text.literal("Черновики расширений VECTOR"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        clearChildren();
        try {
            drafts = VectorExtensionDraftStore.listDrafts();
            loadError = "";
        } catch (IOException exception) {
            drafts = List.of();
            loadError = exception.getMessage();
        }
        selectedIndex = Math.max(0, Math.min(selectedIndex, drafts.size() - 1));
        if (!drafts.isEmpty()) loadSelected();
        int listWidth = Math.min(174, Math.max(120, width / 3));
        int left = 18;
        int top = 48;
        int count = Math.min(6, drafts.size());
        for (int i = 0; i < count; i++) {
            final int index = i;
            String name = drafts.get(i).getFileName().toString();
            if (name.length() > 19) name = name.substring(0, 16) + "...";
            addDrawableChild(ButtonWidget.builder(Text.literal((i == selectedIndex ? "› " : "") + name),
                    button -> {
                        VectorToastHud.playClick();
                        selectedIndex = index;
                        loadSelected();
                    }).dimensions(left, top + i * 27, listWidth, 23).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("НАЗАД"), button -> {
            VectorToastHud.playClick();
            if (client != null) client.setScreen(parent);
        }).dimensions(width - 98, height - 30, 80, 20).build());
    }

    private void loadSelected() {
        if (drafts.isEmpty()) {
            selectedText = "";
            return;
        }
        try {
            selectedText = VectorExtensionDraftStore.readDraft(drafts.get(selectedIndex));
            loadError = "";
        } catch (IOException exception) {
            selectedText = "";
            loadError = exception.getMessage();
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        VectorUiStyle.drawBackdrop(context, width, height);
        int panelLeft = 12, panelTop = 12;
        int panelWidth = width - 24, panelHeight = height - 24;
        VectorUiStyle.drawPanel(context, panelLeft, panelTop, panelWidth, panelHeight);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("СОХРАНЁННЫЕ ЧЕРНОВИКИ"),
                width / 2, 18, 0xFF8BE0FF);
        int listWidth = Math.min(174, Math.max(120, width / 3));
        int textX = 28 + listWidth;
        int textWidth = Math.max(100, width - textX - 18);
        VectorUiStyle.drawCard(context, 12, 42, listWidth + 26, height - 84, false);
        VectorUiStyle.drawCard(context, textX - 10, 42, textWidth + 16, height - 84, true);
        if (!loadError.isBlank()) {
            context.drawText(textRenderer, Text.literal("Ошибка: " + loadError),
                    textX, 52, 0xFFFF8B8B, false);
        } else if (drafts.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Черновиков пока нет."),
                    textX, 52, 0xFFE0EAF0, false);
        } else {
            context.drawText(textRenderer, Text.literal("Только просмотр · исполняемый код отсутствует"),
                    textX, 43, 0xFFFFD18A, false);
            int y = 62;
            int linesDrawn = 0;
            for (String paragraph : selectedText.split("\\R", -1)) {
                for (OrderedText line : textRenderer.wrapLines(Text.literal(paragraph), textWidth)) {
                    if (linesDrawn >= 23) break;
                    context.drawText(textRenderer, line, textX, y, 0xFFE0EAF0, false);
                    y += 10;
                    linesDrawn++;
                }
                if (linesDrawn >= 23) break;
            }
            if (linesDrawn >= 23) {
                context.drawText(textRenderer, Text.literal("...текст сокращён в окне. Полный документ сохранён на диске."),
                        textX, y + 3, 0xFF91A9B8, false);
            }
        }
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
