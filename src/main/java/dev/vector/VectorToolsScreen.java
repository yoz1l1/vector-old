package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Launcher for the built-in VECTOR gameplay tools. */
public final class VectorToolsScreen extends Screen {
    private enum Page { HOME, CHESTS, SHULKERS, SEARCH }
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());

    private Page page = Page.HOME;
    private String searchQuery = "";
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private final long openedAt = System.currentTimeMillis();

    public VectorToolsScreen() {
        super(Text.literal("VECTOR Tools"));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        panelWidth = Math.min(760, width - 28);
        panelHeight = Math.min(430, height - 28);
        panelX = (width - panelWidth) / 2;
        panelY = (height - panelHeight) / 2;

        float progress = Math.min(1f, (System.currentTimeMillis() - openedAt) / 220f);
        int alpha = Math.round(226 * progress);
        drawRounded(context, panelX - 2, panelY - 2, panelWidth + 4, panelHeight + 4, 0xAA03070C);
        drawRounded(context, panelX, panelY, panelWidth, panelHeight, (alpha << 24) | 0x00101C27);
        drawRounded(context, panelX + 16, panelY + 16, 92, 3, 0xFF5ED8F4);
        context.drawText(textRenderer, Text.literal("VECTOR  /  ИНСТРУМЕНТЫ"),
                panelX + 22, panelY + 26, 0xFFF1F8FC, true);
        context.drawText(textRenderer, Text.literal("Локальные инструменты Minecraft · данные остаются на этом ПК"),
                panelX + 22, panelY + 42, 0xFF91A9B8, false);

        drawNavigation(context);
        switch (page) {
            case HOME -> renderHome(context);
            case CHESTS -> renderEntries(context, "chest", "ПАМЯТЬ СУНДУКОВ",
                    "Записываются контейнеры, которые ты сам открывал.");
            case SHULKERS -> renderEntries(context, "shulker", "АРХИВ ШАЛКЕРОВ",
                    "Содержимое переносных шалкеров из твоего инвентаря.");
            case SEARCH -> renderSearch(context);
        }

        context.drawText(textRenderer, Text.literal("O  ·  ОТКРЫТЬ / K  ·  ОСНОВНОЕ МЕНЮ"),
                panelX + panelWidth - 230, panelY + panelHeight - 22, 0xFF718A9B, false);
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawNavigation(DrawContext context) {
        int x = panelX + 18;
        int y = panelY + 74;
        int width = 168;
        String[] labels = {"ОБЗОР", "СУНДУКИ", "ШАЛКЕРЫ", "ПОИСК"};
        Page[] pages = Page.values();
        for (int i = 0; i < pages.length; i++) {
            int rowY = y + i * 43;
            boolean selected = page == pages[i];
            drawRounded(context, x, rowY, width, 35, selected ? 0xFF21475D : 0x66304759);
            if (selected) drawRounded(context, x + 2, rowY + 2, 3, 31, 0xFF65DDF8);
            context.drawText(textRenderer, Text.literal(labels[i]), x + 14, rowY + 13,
                    selected ? 0xFFFFFFFF : 0xFFB7C9D6, selected);
        }
        drawRounded(context, panelX + 198, panelY + 72, 1, panelHeight - 110, 0x665C7B8E);
    }

    private void renderHome(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("БЫСТРЫЙ ДОСТУП"), x, y, 0xFF8BE0FF, false);
        drawToolCard(context, x, y + 34, Items.CHEST, "ПАМЯТЬ СУНДУКОВ",
                VectorStorageMemory.count("chest") + " сохранённых контейнеров");
        drawToolCard(context, x + 256, y + 34, Items.SHULKER_BOX, "ШАЛКЕРЫ",
                VectorStorageMemory.count("shulker") + " найденных шалкеров");
        drawToolCard(context, x, y + 158, Items.SPYGLASS, "ПОИСК ПРЕДМЕТОВ",
                "Ищи по названию или ID предмета");
        drawToolCard(context, x + 256, y + 158, Items.AMETHYST_SHARD, "РАСШИРЕНИЯ",
                "Плагины и управление разрешениями");
        context.drawText(textRenderer,
                Text.literal("Открывай сундуки и держи шалкеры в инвентаре — Vector запомнит их содержимое."),
                x, y + 296, 0xFFB5C8D5, false);
        context.drawText(textRenderer,
                Text.literal("Архив ограничен 300 последними записями и хранится в vector-data/storage."),
                x, y + 312, 0xFF718A9B, false);
    }

    private void drawToolCard(DrawContext context, int x, int y, net.minecraft.item.Item item,
                              String title, String subtitle) {
        drawRounded(context, x, y, 238, 108, 0xAA1B2B39);
        drawRounded(context, x + 1, y + 1, 236, 106, 0xCC243D4F);
        context.drawItem(new ItemStack(item), x + 14, y + 18);
        context.drawText(textRenderer, Text.literal(title), x + 50, y + 19, 0xFFEAF5FB, true);
        context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(subtitle, 178)),
                x + 50, y + 39, 0xFF9FB7C7, false);
        context.drawText(textRenderer, Text.literal("ОТКРЫТЬ  →"), x + 50, y + 75, 0xFF66DDF8, false);
    }

    private void renderEntries(DrawContext context, String type, String title, String subtitle) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal(title), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal(subtitle), x, y + 16, 0xFF91A9B8, false);
        List<VectorStorageMemory.Entry> entries = VectorStorageMemory.recent(type, 8);
        if (entries.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Пока пусто. Открой сундук или положи шалкер в инвентарь."),
                    x, y + 56, 0xFFD3E0E8, false);
            return;
        }
        renderEntryRows(context, entries, x, y + 42);
    }

    private void renderSearch(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("ПОИСК ПО АРХИВУ"), x, y, 0xFF8BE0FF, false);
        drawRounded(context, x, y + 24, 500, 30, 0xFF1B2B38);
        context.drawText(textRenderer,
                Text.literal(searchQuery.isBlank() ? "Начни вводить название или ID предмета…" : searchQuery + "▏"),
                x + 10, y + 35, 0xFFE7F2F8, false);
        List<VectorStorageMemory.Entry> matches = VectorStorageMemory.search(searchQuery, 7);
        if (searchQuery.isBlank()) {
            context.drawText(textRenderer, Text.literal("Примеры: алмаз, diamond, minecraft:iron_ingot"),
                    x, y + 72, 0xFF91A9B8, false);
        } else if (matches.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Ничего не найдено в сохранённых контейнерах."),
                    x, y + 72, 0xFFD3E0E8, false);
        } else {
            renderEntryRows(context, matches, x, y + 66);
        }
    }

    private void renderEntryRows(DrawContext context, List<VectorStorageMemory.Entry> entries, int x, int y) {
        for (int i = 0; i < entries.size(); i++) {
            VectorStorageMemory.Entry entry = entries.get(i);
            int rowY = y + i * 38;
            drawRounded(context, x, rowY, 516, 34, 0x9920303E);
            String position = entry.dimension() + " · " + entry.x() + " " + entry.y() + " " + entry.z();
            String preview = entry.items().stream().limit(3)
                    .map(item -> item.name() + " ×" + item.count())
                    .collect(java.util.stream.Collectors.joining(", "));
            String detail = preview.isBlank() ? position : preview + "  ·  " + position;
            String time = TIME_FORMAT.format(Instant.ofEpochMilli(entry.observedAt()));
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(entry.title(), 245)),
                    x + 9, rowY + 5, 0xFFEAF4F9, false);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(detail, 365)),
                    x + 9, rowY + 19, 0xFF8FA8B9, false);
            context.drawText(textRenderer, Text.literal(entry.items().size() + " слотов · " + time),
                    x + 390, rowY + 11, 0xFF69D8F1, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int navX = panelX + 18;
        int navY = panelY + 74;
        for (int i = 0; i < Page.values().length; i++) {
            int rowY = navY + i * 43;
            if (mouseX >= navX && mouseX <= navX + 168 && mouseY >= rowY && mouseY <= rowY + 35) {
                page = Page.values()[i];
                return true;
            }
        }
        if (page == Page.HOME) {
            int x = panelX + 220;
            int y = panelY + 120;
            if (inside(mouseX, mouseY, x, y, x + 238, y + 108)) page = Page.CHESTS;
            else if (inside(mouseX, mouseY, x + 256, y, x + 494, y + 108)) page = Page.SHULKERS;
            else if (inside(mouseX, mouseY, x, y + 158, x + 238, y + 266)) page = Page.SEARCH;
            else if (inside(mouseX, mouseY, x + 256, y + 158, x + 494, y + 266)) {
                VectorScreen modules = new VectorScreen();
                modules.openModulesTab();
                if (client != null) client.setScreen(modules);
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (page == Page.SEARCH) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!searchQuery.isEmpty()) searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (page == Page.SEARCH && !Character.isISOControl(chr) && searchQuery.length() < 64) {
            searchQuery += chr;
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    private static boolean inside(double mx, double my, int x1, int y1, int x2, int y2) {
        return mx >= x1 && mx <= x2 && my >= y1 && my <= y2;
    }

    private static void drawRounded(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x + 4, y, x + width - 4, y + height, color);
        context.fill(x + 2, y + 2, x + width - 2, y + height - 2, color);
        context.fill(x, y + 4, x + width, y + height - 4, color);
    }
}
