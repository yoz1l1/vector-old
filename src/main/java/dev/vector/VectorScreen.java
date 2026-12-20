package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class VectorScreen extends Screen {
    private enum Tab { OVERVIEW, VOICE, AI, MODULES, SETTINGS, SOUNDS, ACCESS, QWEN, MEMORY }
    private Tab tab = Tab.OVERVIEW;
    private int panelX, panelY, panelWidth, panelHeight;
    private String keyDraft = "";
    private String modelDraft = "";
    private String groqKeyDraft = "";
    private String geminiKeyDraft = "";
    private boolean keyFocused, modelFocused, ttsKeyFocused, groqKeyFocused, geminiKeyFocused;
    private long openedAt = System.currentTimeMillis();
    private long tabChangedAt = openedAt;
    private int moduleY;
    private int selectedExtensionIndex;
    private int extensionListPage;
    private int extensionPermissionPage;
    private boolean extensionAccessView;
    private String pendingDeleteExtensionId;
    private long pendingDeleteUntil;
    private String cachedPermissionDescriptionId;
    private long cachedPermissionDescriptionsAt;
    private java.util.Map<String, String> cachedPermissionDescriptions = java.util.Map.of();
    private final float[] tabHover = new float[9];
    private int memoryPage;
    private int historyPage;
    private boolean memoryHistoryView;
    private java.util.List<com.google.gson.JsonObject> cachedMemoryEntries;
    private java.util.List<com.google.gson.JsonObject> cachedHistoryEntries;
    private String pendingDeleteMemory;
    private long pendingDeleteMemoryUntil;
    private boolean promptFocused;
    private String promptDraft = VectorConfig.customPrompt == null ? "" : VectorConfig.customPrompt;
    private String bindingAction;
    private String sliderTarget;
    private float sliderDragUiScale = Float.NaN;
    private String colorTarget = "background";
    private float pickerHue, pickerSaturation = 0.65f, pickerBrightness = 0.75f;
    private float cachedColorFieldHue = Float.NaN;
    private int[] cachedColorFieldColors;
    private double pointerX, pointerY, lastClickX, lastClickY;
    private long lastClickAt;

    public VectorScreen() {
        super(Text.literal("V.E.C.T.O.R."));
        modelDraft = "gemini".equalsIgnoreCase(VectorConfig.aiProvider) ? VectorConfig.geminiModel : ("local".equalsIgnoreCase(VectorConfig.aiProvider) ? VectorConfig.localModelFile : VectorConfig.groqModel);
        loadPickerColor();
    }

    static float fitUiScale(float requested, int screenWidth, int screenHeight) {
        float safeRequested = Float.isFinite(requested)
                ? MathHelper.clamp(requested, 0.55f, 1.20f) : 0.82f;
        int baseWidth = Math.max(1, Math.min(760, screenWidth - 24));
        int baseHeight = Math.max(1, Math.min(440, screenHeight - 24));
        float availableWidth = Math.max(1f, screenWidth - 24f);
        float availableHeight = Math.max(1f, screenHeight - 24f);
        float fitWidth = availableWidth / (baseWidth + 6f);
        float fitHeight = availableHeight / (baseHeight + 6f);
        return Math.max(0.01f, Math.min(safeRequested, Math.min(fitWidth, fitHeight)));
    }

    static float normalizeUiTextScale(float requested) {
        return Float.isFinite(requested)
                ? MathHelper.clamp(requested, 0.80f, 1.35f) : 1.0f;
    }

    static float uiTextWidthMultiplier(float scale, boolean bold) {
        // Allow for the largest parent matrix scale used by menu headers, tabs and content.
        return normalizeUiTextScale(scale) * (bold ? 1.08f : 1.0f) * 1.12f;
    }

    static float uiTextScaleForHeight(float requested, int availableHeight) {
        float maxByHeight = Math.max(0.01f, availableHeight) / (9.0f * 1.12f);
        return Math.max(0.01f, Math.min(normalizeUiTextScale(requested), maxByHeight));
    }

    static int textWidthBudget(int availablePixels, float scale, boolean bold) {
        if (availablePixels <= 0) return 0;
        return Math.max(1, (int)Math.floor(availablePixels / uiTextWidthMultiplier(scale, bold)));
    }

    private float effectiveUiTextScale() {
        return normalizeUiTextScale(VectorConfig.uiTextScale);
    }

    private int effectiveUiTextWidth(String value) {
        return Math.max(0, (int)Math.ceil(textRenderer.getWidth(value)
                * uiTextWidthMultiplier(effectiveUiTextScale(), VectorConfig.uiTextBold)));
    }

    private int effectiveUiTextWidth(Text value) {
        return Math.max(0, (int)Math.ceil(textRenderer.getWidth(styleUiText(value))
                * effectiveUiTextScale() * 1.12f));
    }

    private int effectiveUiTextWidth(net.minecraft.text.OrderedText value) {
        return Math.max(0, (int)Math.ceil(textRenderer.getWidth(value) * effectiveUiTextScale() * 1.12f));
    }

    private Text styleUiText(Text value) {
        if (value == null || !VectorConfig.uiTextBold) return value == null ? Text.empty() : value;
        return value.copy().styled(style -> style.withBold(true));
    }

    private Text fitUiText(Text value, int availablePixels) {
        return fitUiTextAtScale(value, availablePixels, effectiveUiTextScale());
    }

    private Text fitUiTextAtScale(Text value, int availablePixels, float scale) {
        Text styled = styleUiText(value);
        int budget = textWidthBudget(availablePixels, scale, VectorConfig.uiTextBold);
        String fitted = textRenderer.trimToWidth(styled.getString(), Math.max(1, budget));
        return styleUiText(Text.literal(fitted));
    }

    private String trimUiString(String value, int availablePixels) {
        String safe = value == null ? "" : value;
        int budget = textWidthBudget(availablePixels, effectiveUiTextScale(), VectorConfig.uiTextBold);
        return textRenderer.trimToWidth(safe, Math.max(1, budget));
    }

    private java.util.List<net.minecraft.text.OrderedText> wrapUiLines(Text value, int availablePixels) {
        return textRenderer.wrapLines(styleUiText(value),
                Math.max(1, textWidthBudget(availablePixels, effectiveUiTextScale(), VectorConfig.uiTextBold)));
    }

    private int uiTextLineStep(int baseStep) {
        return Math.max(baseStep, (int)Math.ceil(baseStep * effectiveUiTextScale()));
    }

    private int remainingUiContentHeight(int y) {
        return Math.max(1, panelY + panelHeight - 30 - y);
    }

    private void drawUiText(DrawContext c, Text value, int x, int y, int color, boolean shadow) {
        int available = Math.max(1, panelX + panelWidth - 18 - x);
        drawUiTextBounded(c, value, x, y, color, shadow, available, remainingUiContentHeight(y));
    }

    private void drawUiText(DrawContext c, Text value, int x, int y, int color,
                            boolean shadow, int maxWidth) {
        drawUiTextBounded(c, value, x, y, color, shadow, maxWidth, remainingUiContentHeight(y));
    }

    private void drawUiTextBounded(DrawContext c, Text value, int x, int y, int color,
                                   boolean shadow, int maxWidth, int maxHeight) {
        float scale = uiTextScaleForHeight(effectiveUiTextScale(), maxHeight);
        Text fitted = fitUiTextAtScale(value, Math.max(1, maxWidth), scale);
        c.getMatrices().push();
        c.getMatrices().translate(x, y, 0);
        c.getMatrices().scale(scale, scale, 1f);
        c.drawText(textRenderer, fitted, 0, 0, color, shadow);
        c.getMatrices().pop();
    }

    private void drawUiText(DrawContext c, net.minecraft.text.OrderedText value,
                            int x, int y, int color, boolean shadow) {
        int available = Math.max(1, panelX + panelWidth - 18 - x);
        drawUiText(c, value, x, y, color, shadow, available);
    }

    private void drawUiText(DrawContext c, net.minecraft.text.OrderedText value,
                            int x, int y, int color, boolean shadow, int maxWidth) {
        float scale = uiTextScaleForHeight(effectiveUiTextScale(), remainingUiContentHeight(y));
        c.getMatrices().push();
        c.getMatrices().translate(x, y, 0);
        c.getMatrices().scale(scale, scale, 1f);
        c.drawText(textRenderer, value, 0, 0, color, shadow);
        c.getMatrices().pop();
    }

    /** Opens the existing extension/plugin manager from the tools launcher. */
    public void openModulesTab() {
        tab = Tab.MODULES;
        tabChangedAt = System.currentTimeMillis();
    }

    /** Focuses a freshly-created module in the live module list without reopening Minecraft. */
    public void focusExtension(String extensionId) {
        tab = Tab.MODULES;
        extensionAccessView = false;
        tabChangedAt = System.currentTimeMillis();
        java.util.List<String> ids = VectorPermissionStore.getExtensionIds().stream()
                .filter(VectorExtensionStore::isRegistered).toList();
        int index = ids.indexOf(extensionId);
        if (index >= 0) {
            selectedExtensionIndex = index;
            extensionListPage = index / 2;
        }
        extensionPermissionPage = 0;
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        // Keep the entire canvas transform fixed while the panel-size slider is dragged.
        // The new size is applied on release, avoiding a moving pointer/scale feedback loop.
        float uiScale = Float.isFinite(sliderDragUiScale) ? sliderDragUiScale
                : fitUiScale(VectorConfig.uiScale, width, height);
        mouseX = Math.round((mouseX - width / 2.0f) / uiScale + width / 2.0f);
        mouseY = Math.round((mouseY - height / 2.0f) / uiScale + height / 2.0f);
        pointerX = mouseX;
        pointerY = mouseY;
        panelWidth = Math.max(1, Math.min(760, width - 24));
        panelHeight = Math.max(1, Math.min(440, height - 24));
        panelX = (width - panelWidth) / 2;
        panelY = (height - panelHeight) / 2;

        float open = ease(Math.min(1f, (System.currentTimeMillis() - openedAt) / 260f));
        c.getMatrices().push();
        c.getMatrices().translate(width / 2.0, height / 2.0, 0);
        c.getMatrices().scale((0.96f + 0.04f * open) * uiScale, (0.96f + 0.04f * open) * uiScale, 1f);
        c.getMatrices().translate(-width / 2.0, -height / 2.0, 0);

        int bgAlpha = Math.round(MathHelper.clamp(VectorConfig.backgroundOpacity, 15, 95) * 2.55f);
        int bg = (bgAlpha << 24) | (VectorConfig.backgroundColor & 0xFFFFFF);
        int accent = 0xFF000000 | (VectorConfig.accentColor & 0xFFFFFF);
        int outlineAlpha = Math.min(255, bgAlpha + 42);
        int outline = (outlineAlpha << 24) | (VectorConfig.outlineColor & 0xFFFFFF);

        // Layered frame, restrained glow and inset surface.
        drawRounded(c, panelX - 3, panelY - 3, panelWidth + 6, panelHeight + 6, 22, 0x44000000);
        drawRounded(c, panelX, panelY, panelWidth, panelHeight, 20, outline);
        drawRounded(c, panelX + 2, panelY + 2, panelWidth - 4, panelHeight - 4, 18, bg);
        drawRounded(c, panelX + 12, panelY + 51, panelWidth - 24, 1, 1, 0x445C829B);
        drawRounded(c, panelX + 20, panelY + 5, 76, 3, 2, accent);
        drawRounded(c, panelX + 20, panelY + 9, 34, 1, 1, 0x667DEBFF);

        c.getMatrices().push();
        c.getMatrices().translate(panelX + 20, panelY + 22, 0);
        c.getMatrices().scale(1.08f, 1.08f, 1f);
        c.getMatrices().translate(-(panelX + 20), -(panelY + 22), 0);
        drawUiText(c, Text.literal("V.E.C.T.O.R."), panelX + 20, panelY + 15, 0xFFFFFFFF, true);
        drawUiText(c, Text.literal("PERSONAL AI INTERFACE  /  MINECRAFT CLIENT"), panelX + 20, panelY + 29, 0xFFB7CFDF, false);
        c.getMatrices().pop();
        drawIsland(c, mouseX, mouseY, accent);

        int sidebarWidth = 176;
        drawRounded(c, panelX + 9, panelY + 54, sidebarWidth - 18, panelHeight - 68, 13, 0x66304050);
        c.fill(panelX + sidebarWidth, panelY + 58, panelX + sidebarWidth + 1, panelY + panelHeight - 18, outline);
        String[] labels = {"ОБЗОР", "ГОЛОС", "ИИ", "МОДУЛИ", "ПЕРСОНАЛИЗАЦИЯ", "ЗВУКИ", "ДОСТУП", "QWEN", "ПАМЯТЬ"};
        int tabStep = Math.max(12, Math.min(43, Math.round((panelHeight - 86) / 8.5f)));
        int tabHeight = Math.min(33, Math.max(11, tabStep - 2));
        for (int i = 0; i < Tab.values().length; i++) {
            int ty = panelY + 69 + i * tabStep;
            int itemY = ty - tabHeight / 2;
            boolean selected = tab == Tab.values()[i];
            boolean hover = inside(mouseX, mouseY, panelX + 17, itemY, panelX + sidebarWidth - 16, itemY + tabHeight);
            tabHover[i] = MathHelper.clamp(tabHover[i] + (hover ? 0.18f : -0.18f), 0f, 1f);
            float scale = 1.0f + 0.025f * ease(tabHover[i]);
            float centerX = panelX + 85f, centerY = ty;
            c.getMatrices().push();
            c.getMatrices().translate(centerX, centerY, 0);
            c.getMatrices().scale(scale * 1.08f, scale * 1.08f, 1f);
            c.getMatrices().translate(-centerX, -centerY, 0);
            int itemX = panelX + 18, itemW = sidebarWidth - 34;
            int fill = selected ? 0xDD294C62 : hover ? 0x99506F83 : 0x333C5364;
            drawRounded(c, itemX, itemY, itemW, tabHeight, Math.min(11, tabHeight / 2),
                    selected ? 0xFF527D94 : 0x66566F80);
            drawRounded(c, itemX + 1, itemY + 1, itemW - 2, tabHeight - 2,
                    Math.min(10, Math.max(4, tabHeight / 2)), fill);
            if (selected && tabHeight > 15) {
                drawRounded(c, itemX + 2, itemY + 2, itemW - 4, tabHeight - 4, 7, 0xFF3D7894);
                drawRounded(c, itemX + 3, itemY + 3, itemW - 6, tabHeight - 6, 6, fill);
            }
            String index = "0" + (i + 1);
            int textY = ty - 4;
            drawUiTextBounded(c, Text.literal(index), panelX + 25, textY,
                    selected ? accent : 0xFF7892A4, false, 16, Math.max(8, tabHeight - 2));
            drawUiTextBounded(c, Text.literal(labels[i]), panelX + 48, textY,
                    selected || hover ? 0xFFFFFFFF : 0xFFC5D6E2, false,
                    Math.max(20, itemW - 48), Math.max(8, tabHeight - 2));
            c.getMatrices().pop();
        }

        int x = panelX + sidebarWidth + 22;
        int y = panelY + 66;
        c.getMatrices().push();
        c.getMatrices().translate(x, y + 9, 0);
        c.getMatrices().scale(1.10f, 1.10f, 1f);
        c.getMatrices().translate(-x, -(y + 9), 0);
        drawUiText(c, Text.literal(tabTitle()), x, y, 0xFFFFFFFF, true);
        drawUiText(c, Text.literal("VECTOR CONTROL PANEL  /  MODULE " + String.format(java.util.Locale.ROOT, "%02d", tab.ordinal() + 1)),
                x + 1, y + 12, 0xFF829BAC, false);
        c.getMatrices().pop();
        c.fill(x, y + 25, panelX + panelWidth - 20, y + 26, outline);

        float tabFade = ease(Math.min(1f, (System.currentTimeMillis() - tabChangedAt) / 180f));
        double contentOffsetY = (1f - tabFade) * 5f;
        // Keep hover coordinates aligned with the slightly enlarged content controls.
        pointerX = x + (mouseX - x) / 1.025;
        pointerY = y + (mouseY - y - contentOffsetY) / 1.025;
        // Clip each tab's drawing area to the panel so buttons and labels cannot
        // escape the content frame on smaller GUI resolutions.
        c.enableScissor(x, y + 29, panelX + panelWidth - 14, panelY + panelHeight - 30);
        c.getMatrices().push();
        c.getMatrices().translate(x, y + 29 + contentOffsetY, 0);
        c.getMatrices().scale(1.025f, 1.025f, 1f);
        c.getMatrices().translate(-x, -(y + 29), 0);
        switch (tab) {
            case OVERVIEW -> renderOverview(c, x, y + 29, accent);
            case VOICE -> renderVoice(c, x, y + 29, accent);
            case AI -> renderAI(c, x, y + 29, accent);
            case MODULES -> renderModules(c, x, y + 29, accent);
            case SETTINGS -> renderSettings(c, x, y + 29, accent);
            case SOUNDS -> renderSounds(c, x, y + 29, accent);
            case ACCESS -> renderAccess(c, x, y + 29, accent);
            case QWEN -> renderQwen(c, x, y + 29, accent);
            case MEMORY -> renderMemory(c, x, y + 29, accent);
        }
        c.getMatrices().pop();
        c.disableScissor();
        drawUiText(c, Text.literal(VectorPhoneHud.compactKey(VectorClient.getMenuKeyLabel()) + "  /  ЗАКРЫТЬ"),
                panelX + panelWidth - 100, panelY + panelHeight - 24, 0xFF91A9B8, false, 84);
        c.getMatrices().pop();
        super.render(c, mouseX, mouseY, delta);
    }

    private void drawIsland(DrawContext c, int mx, int my, int accent) {
        int w = 188, h = 27;
        int x = panelX + (panelWidth - w) / 2, y = panelY + 8;
        boolean hover = inside(mx, my, x, y, x + w, y + h);
        drawRounded(c, x, y, w, h, 14, 0xFF070C12);
        drawUiText(c, Text.literal("●  VECTOR  /  " + (VectorConfig.aiEnabled ? "ONLINE" : "STANDBY")),
                x + 12, y + 9, hover ? 0xFFFFFFFF : 0xFFBBD3E2, false, w - 58);
        long t = System.currentTimeMillis();
        for (int i = 0; i < 4; i++) {
            int bar = 3 + (int)(Math.abs(Math.sin(t / 180.0 + i * 1.1)) * 8);
            c.fill(x + w - 37 + i * 6, y + 20 - bar, x + w - 34 + i * 6, y + 20, accent);
        }
    }

    private void renderAccess(DrawContext c, int x, int y, int accent) {
        if (extensionAccessView) {
            renderExtensionAccess(c, x, y, accent);
            return;
        }
        drawUiText(c, Text.literal("ЗАДАЙ ХАРАКТЕР VECTOR"), x, y, 0xFF8BE0FF, false);
        int boxY = y + 38;
        drawRounded(c, x, boxY, 520, 96, 10, 0xAA0A151F);
        drawRounded(c, x + 1, boxY + 1, 518, 94, 9, promptFocused ? 0xFF365F75 : 0xFF263D4D);
        drawRounded(c, x + 2, boxY + 2, 516, 92, 8, 0xF20B1721);
        String[] lines = promptDraft.split("\\n", -1);
        int lineY = boxY + 7;
        int start = Math.max(0, lines.length - 7);
        boolean caretDrawn = false;
        for (int i = start; i < lines.length && lineY < boxY + 87; i++) {
            java.util.List<net.minecraft.text.OrderedText> wrappedLines =
                    wrapUiLines(Text.literal(lines[i]), 496);
            for (int j = 0; j < wrappedLines.size(); j++) {
                if (lineY >= boxY + 87) break;
                var wrapped = wrappedLines.get(j);
                drawUiText(c, wrapped, x + 12, lineY, 0xFFE6F1F7, false);
                boolean caretVisible = promptFocused && i == lines.length - 1
                        && j == wrappedLines.size() - 1 && (System.currentTimeMillis() / 500L) % 2L == 0L;
                if (caretVisible) {
                    int caretX = x + 12 + (int)Math.ceil(textRenderer.getWidth(wrapped) * effectiveUiTextScale() * 1.025f);
                    c.fill(caretX, lineY - 1, caretX + 1, lineY + 8, 0xFF8BE0FF);
                    caretDrawn = true;
                }
                lineY += uiTextLineStep(10);
            }
        }
        if (promptFocused && !caretDrawn && lineY < boxY + 87
                && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            c.fill(x + 12, lineY - 1, x + 13, lineY + 8, 0xFF8BE0FF);
        }
        drawButton(c, x, boxY + 102, 170, 26, "СОХРАНИТЬ ХАРАКТЕР", accent);
        drawButton(c, x + 182, boxY + 102, 150, 26, "ОЧИСТИТЬ", accent);
        drawUiText(c, Text.literal("РАЗРЕШЕНИЯ · Включай только нужные возможности"), x, boxY + 135, 0xFF8BE0FF, false);
        drawButton(c, x, boxY + 153, 250, 27, "ИНВЕНТАРЬ: " + (VectorConfig.permissionInventory ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x + 266, boxY + 153, 250, 27, "ВЫБРАСЫВАНИЕ: " + (VectorConfig.permissionDrop ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, boxY + 183, 250, 27, "НАСТРОЙКИ ИГРЫ: " + (VectorConfig.permissionSettings ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x + 266, boxY + 183, 250, 27, "МЕНЮ СЕРВЕРА: " + (VectorConfig.permissionMenuCommands ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, boxY + 213, 250, 27, "ОТПРАВКА В ЧАТ: " + (VectorConfig.permissionChatSend ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, boxY + 246, 516, 26, "УПРАВЛЕНИЕ ДОСТУПОМ РАСШИРЕНИЙ  →", accent);
    }

    private void renderExtensionAccess(DrawContext c, int x, int y, int accent) {
        drawButton(c, x, y, 220, 25, "← ОСНОВНЫЕ РАЗРЕШЕНИЯ", accent);
        drawButton(c, x + 230, y, 260, 25, "МОИ НАБОРЫ РАЗРЕШЕНИЙ", accent);
        drawUiText(c, Text.literal("ДОСТУП РАСШИРЕНИЙ"), x, y + 38, 0xFF8BE0FF, false);
        drawUiText(c, Text.literal("Каждое разрешение выключено по умолчанию и применяется сразу после сохранения."),
                x, y + 52, 0xFFB8CCD9, false);

        java.util.List<String> ids = VectorPermissionStore.getExtensionIds().stream()
                .filter(VectorExtensionStore::isRegistered).toList();
        if (ids.isEmpty()) {
            drawUiText(c, Text.literal("Нет установленных расширений. Создай модуль во вкладке МОДУЛИ."),
                    x, y + 88, 0xFF91A9B8, false);
            return;
        }

        int listPageCount = Math.max(1, (ids.size() + 1) / 2);
        extensionListPage = Math.max(0, Math.min(extensionListPage, listPageCount - 1));
        int listStart = extensionListPage * 2;
        for (int i = listStart; i < Math.min(listStart + 2, ids.size()); i++) {
            String id = ids.get(i);
            String label = VectorExtensionStore.getDisplayName(id) + "  ·  "
                    + VectorExtensionStore.getStatus(id).toUpperCase(java.util.Locale.ROOT);
            if (i == selectedExtensionIndex) label = "●  " + label;
            drawButton(c, x, y + 68 + (i - listStart) * 28, 390, 24, label, accent);
        }
        if (listPageCount > 1) {
            drawButton(c, x + 400, y + 68, 34, 24, "‹", accent);
            drawButton(c, x + 440, y + 68, 34, 24, "›", accent);
        }

        selectedExtensionIndex = Math.max(0, Math.min(selectedExtensionIndex, ids.size() - 1));
        String selectedId = ids.get(selectedExtensionIndex);
        drawUiText(c, Text.literal("РАЗРЕШЕНИЯ · " + VectorExtensionStore.getDisplayName(selectedId)),
                x, y + 132, 0xFF8BE0FF, false);
        boolean extensionActive = VectorPermissionStore.isExtensionEnabled(selectedId)
                && "installed".equals(VectorExtensionStore.getStatus(selectedId));
        if (!extensionActive) {
            drawUiText(c, Text.literal("Сначала одобри и включи расширение во вкладке МОДУЛИ."),
                    x, y + 151, 0xFFFFC58B, false);
        }

        java.util.Map<String, Boolean> permissions = VectorPermissionStore.getExtensionPermissions(selectedId);
        long descriptionNow = System.currentTimeMillis();
        if (!selectedId.equals(cachedPermissionDescriptionId)
                || descriptionNow - cachedPermissionDescriptionsAt >= 1000L) {
            cachedPermissionDescriptions = VectorExtensionStore.getPermissionDescriptions(selectedId);
            cachedPermissionDescriptionId = selectedId;
            cachedPermissionDescriptionsAt = descriptionNow;
        }
        java.util.Map<String, String> descriptions = cachedPermissionDescriptions;
        java.util.List<java.util.Map.Entry<String, Boolean>> entries = new java.util.ArrayList<>(permissions.entrySet());
        int pageCount = Math.max(1, (entries.size() + 1) / 2);
        extensionPermissionPage = Math.max(0, Math.min(extensionPermissionPage, pageCount - 1));
        int start = extensionPermissionPage * 2;
        if (entries.isEmpty()) {
            drawUiText(c, Text.literal("Расширение не объявило разрешений."), x, y + 178, 0xFF91A9B8, false);
            return;
        }
        for (int i = start; i < Math.min(start + 2, entries.size()); i++) {
            var permission = entries.get(i);
            int px = x + (i - start) * 260;
            String id = permission.getKey();
            String label = id.length() > 25 ? id.substring(0, 22) + "..." : id;
            drawButton(c, px, y + 170, 250, 28,
                    label + "  ·  " + (permission.getValue() ? "ВКЛЮЧЕНО" : "ВЫКЛЮЧЕНО"), accent);
            String description = descriptions.getOrDefault(id, "");
            if (!description.isBlank()) {
                drawUiText(c, Text.literal(trimUiString(description, 246)),
                        px, y + 203, 0xFF91A9B8, false);
            }
        }
        if (pageCount > 1) {
            drawUiText(c, Text.literal((extensionPermissionPage + 1) + "/" + pageCount),
                    x + 390, y + 244, 0xFFB8CCD9, false);
            drawButton(c, x + 420, y + 238, 34, 22, "‹", accent);
            drawButton(c, x + 460, y + 238, 34, 22, "›", accent);
        }
    }

    private void renderOverview(DrawContext c, int x, int y, int accent) {
        int orbX = x + 120, orbY = y + 132;
        drawOrb(c, orbX, orbY, accent);
        int infoX = x + 270;
        drawUiText(c, Text.literal("V.E.C.T.O.R."), infoX, y + 46, 0xFFFFFFFF, true);
        drawUiText(c, Text.literal("PERSONAL AI COMPANION"), infoX, y + 65, accent, false);
        drawUiText(c, Text.literal("Голосовой интерфейс для Minecraft"), infoX, y + 91, 0xFFD4E2EB, false);
        drawLine(c, "ГОЛОС", VectorConfig.voiceEnabled ? "АКТИВЕН" : "ОТКЛЮЧЁН", infoX, y + 125);
        drawLine(c, "РАСПОЗНАВАНИЕ", "VOSK / LOCAL", infoX, y + 148);
        drawLine(c, "ОЗВУЧКА", "PIPER / LOCAL", infoX, y + 171);
        drawLine(c, "НЕЙРОСЕТЬ", aiStatus(), infoX, y + 194);
        c.fill(x, y + 244, panelX + panelWidth - 22, y + 286, 0x553A5669);
        drawUiText(c, Text.literal("УДЕРЖИВАЙ " + keyName(VectorConfig.pushToTalkKey) + " ДЛЯ РАЗГОВОРА"), x + 12, y + 254, 0xFFE0EDF4, false);
        drawUiText(c, Text.literal("Распознавание и озвучка выполняются локально."), x + 12, y + 269, 0xFFB8CCD9, false);
    }
    /**
     * A lightweight pseudo-volumetric neural sphere. The mesh is projected in 3D,
     * then drawn as depth-shaded links and nodes. It uses only a bounded number of
     * primitives and keeps all animation on the client render thread.
     */
    private void drawOrb(DrawContext c, int cx, int cy, int accent) {
        long now = System.currentTimeMillis();
        // A compact 5×14 mesh keeps the overview animation smooth on slower PCs.
        int rings = 5;
        int sectors = 14;
        int radius = 72;
        double yaw = now / 4300.0;
        double pitch = Math.sin(now / 5100.0) * 0.23;
        double cyaw = Math.cos(yaw), syaw = Math.sin(yaw);
        double cpitch = Math.cos(pitch), spitch = Math.sin(pitch);

        int[][] px = new int[rings][sectors];
        int[][] py = new int[rings][sectors];
        double[][] depth = new double[rings][sectors];

        // Soft atmospheric halo and two slow orbital tracks.
        for (int layer = 0; layer < 3; layer++) {
            int r = radius + 9 + layer * 5;
            int alpha = 13 - layer * 2;
            drawOrbEllipse(c, cx, cy, r, Math.max(9, r / 3), yaw * (layer % 2 == 0 ? 1.0 : -0.72),
                    (alpha << 24) | blendOrbColor(accent, 0xFF7DEBFF, 0.45f));
        }
        drawOrbEllipse(c, cx, cy, radius + 15, 18, -yaw * 0.62,
                0x557DEBFF);
        drawOrbEllipse(c, cx, cy, radius + 20, 11, yaw * 0.48,
                0x4455D8FF);

        for (int ring = 0; ring < rings; ring++) {
            double latitude = -1.22 + (2.44 * ring / (rings - 1.0));
            double cosLat = Math.cos(latitude);
            double sinLat = Math.sin(latitude);
            for (int sector = 0; sector < sectors; sector++) {
                double longitude = (Math.PI * 2.0 * sector / sectors);
                double x3 = cosLat * Math.cos(longitude);
                double y3 = sinLat;
                double z3 = cosLat * Math.sin(longitude);

                double rotatedX = x3 * cyaw - z3 * syaw;
                double rotatedZ = x3 * syaw + z3 * cyaw;
                double rotatedY = y3 * cpitch - rotatedZ * spitch;
                double finalZ = y3 * spitch + rotatedZ * cpitch;
                double perspective = 1.0 / (1.0 - finalZ * 0.16);

                px[ring][sector] = cx + (int) Math.round(rotatedX * radius * perspective);
                py[ring][sector] = cy + (int) Math.round(rotatedY * radius * perspective);
                depth[ring][sector] = finalZ;
            }
        }

        // Longitudinal links.
        for (int ring = 0; ring < rings; ring++) {
            for (int sector = 0; sector < sectors; sector++) {
                int next = (sector + 1) % sectors;
                drawNeuralLink(c, px[ring][sector], py[ring][sector],
                        px[ring][next], py[ring][next],
                        (depth[ring][sector] + depth[ring][next]) * 0.5,
                        accent, now, ring * sectors + sector);
            }
        }

        // Latitudinal links and a sparse diagonal weave make the sphere read as a
        // connected neural structure rather than a set of flat concentric rings.
        for (int ring = 0; ring < rings - 1; ring++) {
            for (int sector = 0; sector < sectors; sector++) {
                int next = (sector + 1) % sectors;
                drawNeuralLink(c, px[ring][sector], py[ring][sector],
                        px[ring + 1][sector], py[ring + 1][sector],
                        (depth[ring][sector] + depth[ring + 1][sector]) * 0.5,
                        accent, now, 1000 + ring * sectors + sector);
                if ((ring + sector) % 2 == 0) {
                    drawNeuralLink(c, px[ring][sector], py[ring][sector],
                            px[ring + 1][next], py[ring + 1][next],
                            (depth[ring][sector] + depth[ring + 1][next]) * 0.5,
                            accent, now, 2000 + ring * sectors + sector);
                }
            }
        }

        // Draw nodes over the links. Depth controls glow, size and brightness.
        for (int ring = 0; ring < rings; ring++) {
            for (int sector = 0; sector < sectors; sector++) {
                double front = Math.max(0.0, Math.min(1.0, (depth[ring][sector] + 1.0) * 0.5));
                int x = px[ring][sector], y = py[ring][sector];
                int glowAlpha = 12 + (int) (front * 24);
                c.fill(x - 3, y - 3, x + 4, y + 4,
                        (glowAlpha << 24) | (0x7DEBFF));
                int nodeAlpha = 95 + (int) (front * 150);
                int nodeColor = (nodeAlpha << 24) | blendOrbColor(accent, 0xFFE9FCFF, (float) (0.2 + front * 0.72));
                int size = front > 0.48 ? 3 : 2;
                c.fill(x - size / 2, y - size / 2, x - size / 2 + size, y - size / 2 + size, nodeColor);
            }
        }

        float pulse = 0.5f + 0.5f * (float) Math.sin(now / 530.0);
        int core = 10 + Math.round(pulse * 5);
        c.fill(cx - 19, cy - 19, cx + 19, cy + 19, 0x147DEBFF);
        drawRounded(c, cx - 8, cy - 8, 16, 16, 8, 0x667DEBFF);
        drawRounded(c, cx - core / 2, cy - core / 2, core, core, core / 2, 0xFFE9FCFF);
        drawRounded(c, cx - 2, cy - 2, 4, 4, 2, 0xFFFFFFFF);
    }

    private void drawNeuralLink(DrawContext c, int x0, int y0, int x1, int y1,
                                double depth, int accent, long now, int seed) {
        double front = Math.max(0.0, Math.min(1.0, (depth + 1.0) * 0.5));
        int alpha = 28 + (int) (front * 76);
        int rgb = blendOrbColor(accent, 0xFF7DEBFF, (float) (0.28 + front * 0.52));

        int dx = x1 - x0, dy = y1 - y0;
        int steps = Math.max(Math.abs(dx), Math.abs(dy));
        if (steps == 0) return;
        int pulseStep = (int) ((now / 85L + seed * 3L) % (steps + 1L));
        for (int i = 0; i <= steps; i++) {
            int x = x0 + dx * i / steps;
            int y = y0 + dy * i / steps;
            int localAlpha = alpha;
            if (i == pulseStep) localAlpha = Math.min(220, alpha + 90);
            if (i == pulseStep || i % 3 == 0 || (front > 0.7 && (i & 1) == 0)) {
                c.fill(x, y, x + 1, y + 1, (localAlpha << 24) | rgb);
            }
        }
    }

    private void drawOrbEllipse(DrawContext c, int cx, int cy, int rx, int ry, double rotation, int color) {
        // Dotted ellipse sampling gives the orbital trails a fine glow at a fixed,
        // low primitive count instead of rasterizing every pixel of every segment.
        for (int i = 0; i < 32; i++) {
            double angle = Math.PI * 2.0 * i / 32.0;
            double ex = Math.cos(angle) * rx;
            double ey = Math.sin(angle) * ry;
            int x = cx + (int) Math.round(ex * Math.cos(rotation) - ey * Math.sin(rotation));
            int y = cy + (int) Math.round(ex * Math.sin(rotation) + ey * Math.cos(rotation));
            c.fill(x, y, x + 2, y + 2, color);
        }
    }

    private static int blendOrbColor(int from, int to, float amount) {
        float t = Math.max(0.0f, Math.min(1.0f, amount));
        int r = Math.round(((from >> 16) & 255) * (1 - t) + ((to >> 16) & 255) * t);
        int g = Math.round(((from >> 8) & 255) * (1 - t) + ((to >> 8) & 255) * t);
        int b = Math.round((from & 255) * (1 - t) + (to & 255) * t);
        return (r << 16) | (g << 8) | b;
    }

    private void renderVoice(DrawContext c, int x, int y, int accent) {
        int rightX = x + 272;
        drawUiText(c, Text.literal("ВХОДЯЩИЙ ГОЛОС"), x, y, 0xFF8BE0FF, false);
        drawColumnLine(c, "МИКРОФОН", VectorConfig.voiceEnabled ? "АКТИВЕН" : "ОТКЛЮЧЁН", x, 260, y + 27);
        drawColumnLine(c, "РАСПОЗНАВАНИЕ", "VOSK / LOCAL", x, 260, y + 51);
        drawButton(c, x, y + 76, 260, 28,
                VectorConfig.voiceEnabled ? "ОТКЛЮЧИТЬ МИКРОФОН" : "ВКЛЮЧИТЬ МИКРОФОН", accent);
        drawButton(c, x, y + 112, 124, 28,
                bindingAction != null && bindingAction.equals("ptt") ? "НАЖМИ КЛАВИШУ..." : "БИНД ЗАПИСИ", accent);
        drawButton(c, x + 136, y + 112, 124, 28,
                bindingAction != null && bindingAction.equals("menu") ? "НАЖМИ КЛАВИШУ..." : "БИНД МЕНЮ", accent);
        drawColumnLine(c, "КЛАВИША ЗАПИСИ", keyName(VectorConfig.pushToTalkKey) + " / HOLD", x, 260, y + 154);
        drawColumnLine(c, "КЛАВИША МЕНЮ", VectorClient.getMenuKeyLabel(), x, 260, y + 177);
        drawButton(c, x, y + 198, 260, 26,
                "ПОЛ: " + ("female".equalsIgnoreCase(VectorConfig.voiceGender) ? "ЖЕНСКОЙ" : "МУЖСКОЙ"), accent);
        drawButton(c, x, y + 231, 260, 26,
                "ОБРАЩЕНИЕ: " + ("english".equalsIgnoreCase(VectorConfig.voiceAddressStyle) ? "СЭР / МИСС" : "ГОСПОДИН / ГОСПОЖА"), accent);

        c.fill(rightX - 14, y - 2, rightX - 13, y + 248, 0x66527A91);
        drawUiText(c, Text.literal("ЛОКАЛЬНАЯ ОЗВУЧКА"), rightX, y, 0xFF8BE0FF, false);
        drawColumnLine(c, "ДВИЖОК", "PIPER TTS", rightX, 255, y + 27);
        drawButton(c, rightX, y + 46, 255, 28,
                "ГОЛОС: " + VoiceOutput.getVoiceLabel(VectorConfig.ttsVoice), accent);
        drawButton(c, rightX, y + 82, 255, 28, "УСТАНОВИТЬ / ПРОВЕРИТЬ PIPER", accent);
        drawButton(c, rightX, y + 118, 255, 28,
                VectorConfig.ttsEnabled ? "ОЗВУЧКА: ВКЛЮЧЕНА" : "ОЗВУЧКА: ВЫКЛЮЧЕНА", accent);
        drawButton(c, rightX, y + 154, 255, 28, "ТЕСТ ГОЛОСА", accent);
        drawSlider(c, rightX, y + 194, 255, "ГРОМКОСТЬ ОЗВУЧКИ", VectorConfig.ttsVolume);
        String status = VoiceOutput.getLastError();
        int statusColor = status.contains("ГОТОВ") ? 0xFF8BF0BD : 0xFFFFC58B;
        var statusLines = wrapUiLines(Text.literal(status), 255);
        int statusY = y + 226;
        int statusLineStep = uiTextLineStep(10);
        int maxStatusLines = Math.max(1, Math.min(5,
                (panelY + panelHeight - 12 - statusY) / statusLineStep));
        for (int i = 0; i < Math.min(statusLines.size(), maxStatusLines); i++) {
            drawUiText(c, statusLines.get(i), rightX, statusY + i * uiTextLineStep(10), statusColor, false);
        }
        if (statusLines.size() > maxStatusLines) {
            drawUiText(c, Text.literal("…"), rightX + 245,
                    statusY + (maxStatusLines - 1) * statusLineStep, statusColor, false, 10);
        }
    }

    private void renderAI(DrawContext c, int x, int y, int accent) {
        drawLine(c, "ПОДКЛЮЧЕНИЕ", aiStatus(), x, y);
        drawButton(c, x, y + 27, 330, 27, "ОСНОВНАЯ СЕТЬ: " + VectorConfig.aiProvider.toUpperCase() + "  /  СМЕНИТЬ", accent);
        drawUiText(c, Text.literal("local".equalsIgnoreCase(VectorConfig.aiProvider) ? "ФАЙЛ МОДЕЛИ (GGUF)" : "МОДЕЛЬ"), x, y + 66, 0xFFE2EDF4, false);
        drawInput(c, x, y + 80, 330, 25, modelDraft, modelFocused);
        drawUiText(c, Text.literal("GROQ API KEY"), x, y + 117, 0xFFE2EDF4, false);
        String groqLabel = groqKeyDraft.isEmpty() ? (VectorConfig.groqApiKey.isBlank() ? "Вставь ключ Groq" : "Ключ Groq сохранён") : "•".repeat(Math.min(groqKeyDraft.length(), 38));
        drawInput(c, x, y + 130, 330, 25, groqLabel, groqKeyFocused);
        drawUiText(c, Text.literal("GEMINI API KEY"), x, y + 164, 0xFFE2EDF4, false);
        String geminiLabel = geminiKeyDraft.isEmpty() ? (VectorConfig.geminiApiKey.isBlank() ? "Вставь ключ Gemini" : "Ключ Gemini сохранён") : "•".repeat(Math.min(geminiKeyDraft.length(), 38));
        drawInput(c, x, y + 177, 330, 25, geminiLabel, geminiKeyFocused);
        drawButton(c, x, y + 215, 158, 27, "СОХРАНИТЬ КЛЮЧИ", accent);
        drawButton(c, x + 170, y + 215, 160, 27, VectorConfig.aiEnabled ? "ОТКЛЮЧИТЬ ИИ" : "ВКЛЮЧИТЬ ИИ", accent);
        drawButton(c, x, y + 252, 330, 25, "АВТОПЕРЕКЛЮЧЕНИЕ: " + (VectorConfig.aiAutoFallback ? "ВКЛ" : "ВЫКЛ"), accent);
        if ("local".equalsIgnoreCase(VectorConfig.aiProvider)) {
            drawButton(c, x, y + 286, 330, 27,
                    LocalQwenInstaller.isRunning() ? "УСТАНОВКА ЛОКАЛЬНОЙ QWEN..." : "УСТАНОВИТЬ / ПРОВЕРИТЬ QWEN", accent);
            String installStatus = LocalQwenInstaller.getStatus();
            int statusY = y + 320;
            var statusLines = wrapUiLines(Text.literal(installStatus), 330);
            for (int i = 0; i < Math.min(2, statusLines.size()); i++) {
                drawUiText(c, statusLines.get(i), x, statusY + i * uiTextLineStep(10), 0xFFB5C9D8, false);
            }
        } else {
            drawButton(c, x, y + 286, 330, 27,
                    "КОНТЕКСТ В ОБЛАКО: " + (VectorConfig.shareConversationContext ? "ВКЛ" : "ВЫКЛ"), accent);
            drawUiText(c, Text.literal("По умолчанию история и сохранённые факты не отправляются внешним провайдерам."),
                    x, y + 320, 0xFFB5C9D8, false);
        }
    }

    private void renderQwen(DrawContext c, int x, int y, int accent) {
        drawUiText(c, Text.literal("СОСТОЯНИЕ ЛОКАЛЬНОЙ МОДЕЛИ"), x, y, 0xFF8BE0FF, false);
        drawLine(c, "СЕРВЕР", LocalQwenRuntime.getStatus(), x, y + 27);
        drawLine(c, "ПАМЯТЬ", LocalQwenRuntime.getMemoryModeStatus(), x, y + 51);
        drawLine(c, "GGUF", LocalQwenRuntime.getModelFileStatus(), x, y + 75);
        drawLine(c, "ТАЙМЕР", LocalQwenRuntime.getIdleStatus(), x, y + 99);
        long unloadMinutes = LocalQwenRuntime.getUnloadAfterMinutes();
        drawLine(c, "АВТОВЫГРУЗКА", unloadMinutes == 0 ? "отключена" : unloadMinutes + " мин бездействия", x, y + 123);
        drawUiText(c, Text.literal("РЕЖИМ ЗАГРУЗКИ МОДЕЛИ"), x, y + 158, 0xFF8BE0FF, false);
        var info = wrapUiLines(Text.literal(LocalQwenRuntime.getMappedMemoryInfo()), 430);
        for (int i = 0; i < Math.min(3, info.size()); i++)
            drawUiText(c, info.get(i), x, y + 177 + i * uiTextLineStep(11), 0xFFB5C9D8, false);
        drawUiText(c, Text.literal("Точный лимит RAM не задан: фактическое потребление зависит от Windows, контекста и модели."),
                x, y + 222, 0xFFFFC58B, false);
        drawUiText(c, Text.literal("После ответа сервер остаётся готовым; по таймеру процесс полностью завершится."),
                x, y + 240, 0xFFB5C9D8, false);
        drawUiText(c, Text.literal("Фактическая RAM процесса llama.cpp отдельно пока не измеряется."),
                x, y + 258, 0xFF91A9B8, false);
    }

    private void renderMemory(DrawContext c, int x, int y, int accent) {
        drawButton(c, x, y, 104, 24, "ФАКТЫ", accent);
        drawButton(c, x + 114, y, 112, 24, "ИСТОРИЯ", accent);
        if (memoryHistoryView) {
            drawUiText(c, Text.literal("ИСТОРИЯ ДИАЛОГОВ · ГОЛОС И ТЕЛЕФОН"),
                    x, y + 31, 0xFF8BE0FF, false);
            drawUiText(c, Text.literal("Переписка хранится локально на этом компьютере."),
                    x, y + 45, 0xFFB5C9D8, false);
            if (cachedHistoryEntries == null) {
                cachedHistoryEntries = new java.util.ArrayList<>(VectorMemoryStore.recentHistory(100));
                java.util.Collections.reverse(cachedHistoryEntries);
            }
            java.util.List<com.google.gson.JsonObject> entries = cachedHistoryEntries;
            int pageCount = Math.max(1, (entries.size() + 3) / 4);
            historyPage = Math.max(0, Math.min(historyPage, pageCount - 1));
            if (entries.isEmpty()) {
                drawUiText(c, Text.literal("История пока пуста. Поговори с VECTOR голосом или в телефоне."),
                        x, y + 72, 0xFFB8CCD9, false);
            } else {
                int start = historyPage * 4;
                for (int i = start; i < Math.min(start + 4, entries.size()); i++) {
                    com.google.gson.JsonObject entry = entries.get(i);
                    int rowY = y + 63 + (i - start) * 46;
                    drawRounded(c, x, rowY, 520, 44, 7, 0xAA142532);
                    long timestamp = entry.has("timestamp") ? entry.get("timestamp").getAsLong() : 0L;
                    String stamp = timestamp > 0
                            ? java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm")
                                .withZone(java.time.ZoneId.systemDefault())
                                .format(java.time.Instant.ofEpochMilli(timestamp))
                            : "ДИАЛОГ";
                    int rowLineStep = uiTextLineStep(10);
                    drawUiText(c, Text.literal(stamp), x + 8, rowY + 2, 0xFF8BE0FF, false, 480);
                    String user = entry.has("user") ? entry.get("user").getAsString() : "";
                    String assistant = entry.has("assistant") ? entry.get("assistant").getAsString() : "";
                    drawUiText(c, Text.literal("ТЫ: " + trimUiString(user, 486)),
                            x + 8, rowY + 2 + rowLineStep, 0xFFE1EAF0, false, 486);
                    drawUiText(c, Text.literal("VECTOR: " + trimUiString(assistant, 462)),
                            x + 8, rowY + 2 + rowLineStep * 2, 0xFFB8D8E7, false, 462);
                }
            }
            if (pageCount > 1) {
                drawUiText(c, Text.literal((historyPage + 1) + " / " + pageCount),
                        x + 205, y + 269, 0xFFB8CCD9, false);
                drawButton(c, x + 150, y + 262, 38, 25, "‹", accent);
                drawButton(c, x + 272, y + 262, 38, 25, "›", accent);
            }
            drawUiText(c, Text.literal("Записей диалога: " + entries.size()
                    + (entries.size() == 100 ? "+" : "")), x, y + 294, 0xFF91A9B8, false);
            return;
        }

        drawUiText(c, Text.literal("СОХРАНЁННЫЕ ФАКТЫ · ЛОКАЛЬНО НА ЭТОМ ПК"),
                x, y + 31, 0xFF8BE0FF, false);
        drawUiText(c, Text.literal("Закреплённые записи можно удалить вручную."),
                x, y + 45, 0xFFB5C9D8, false);
        if (cachedMemoryEntries == null) cachedMemoryEntries = VectorMemoryStore.recentMemories(100);
        java.util.List<com.google.gson.JsonObject> entries = cachedMemoryEntries;
        int pageCount = Math.max(1, (entries.size() + 3) / 4);
        memoryPage = Math.max(0, Math.min(memoryPage, pageCount - 1));
        if (entries.isEmpty()) {
            drawUiText(c, Text.literal("Пока нет сохранённых фактов."), x, y + 72, 0xFFB8CCD9, false);
        } else {
            int start = memoryPage * 4;
            for (int i = start; i < Math.min(start + 4, entries.size()); i++) {
                com.google.gson.JsonObject entry = entries.get(i);
                int rowY = y + 63 + (i - start) * 46;
                drawRounded(c, x, rowY, 520, 44, 7, 0xAA142532);
                String category = entry.has("category") ? entry.get("category").getAsString() : "general";
                boolean pinned = entry.has("pinned") && entry.get("pinned").getAsBoolean();
                int importance = entry.has("importance") ? entry.get("importance").getAsInt() : 1;
                drawUiText(c, Text.literal(category.toUpperCase(java.util.Locale.ROOT)
                                + " · ВАЖНОСТЬ " + importance + (pinned ? " · ЗАКРЕПЛЕНО" : "")),
                        x + 8, rowY + 4, 0xFF8BE0FF, false, 405);
                String content = entry.get("content").getAsString();
                drawUiText(c, Text.literal(trimUiString(content, 405)),
                        x + 8, rowY + 22, 0xFFE1EAF0, false, 405);
                String deleteLabel = content.equals(pendingDeleteMemory)
                        && System.currentTimeMillis() < pendingDeleteMemoryUntil ? "ТОЧНО?" : "УДАЛИТЬ";
                drawButton(c, x + 428, rowY + 10, 84, 25, deleteLabel, 0xFFE07A7A);
            }
        }
        if (pageCount > 1) {
            drawUiText(c, Text.literal((memoryPage + 1) + " / " + pageCount),
                    x + 205, y + 269, 0xFFB8CCD9, false);
            drawButton(c, x + 150, y + 262, 38, 25, "‹", accent);
            drawButton(c, x + 272, y + 262, 38, 25, "›", accent);
        }
        drawUiText(c, Text.literal("Сохранённых фактов: " + entries.size()
                + (entries.size() == 100 ? "+" : "")), x, y + 294, 0xFF91A9B8, false);
    }
    private void renderModules(DrawContext c, int x, int y, int accent) {
        moduleY = y;
        drawModule(c, "VOICE INPUT", "ГОТОВ", true, accent);
        drawModule(c, "AI PROVIDER", VectorConfig.aiProvider.toUpperCase(java.util.Locale.ROOT), VectorConfig.aiEnabled, accent);
        drawModule(c, "LOCAL QWEN", VectorConfig.aiProvider.equals("local") && VectorConfig.aiEnabled ? LocalQwenRuntime.getStatus() : "НЕ АКТИВНА", VectorConfig.aiProvider.equals("local") && VectorConfig.aiEnabled, accent);
        drawModule(c, "INVENTORY ASSISTANT", "ДОСТУПЕН", true, accent);

        int sectionY = y + 158;
        drawUiText(c, Text.literal("УСТАНОВЛЕННЫЕ РАСШИРЕНИЯ"), x, sectionY, 0xFF8BE0FF, false);
        java.util.List<String> ids = VectorPermissionStore.getExtensionIds().stream()
                .filter(VectorExtensionStore::isRegistered).toList();
        drawButton(c, x, sectionY + 68, 150, 25, "СОЗДАТЬ", accent);
        drawButton(c, x + 160, sectionY + 68, 100, 25, "ЧЕРНОВИКИ", accent);
        drawButton(c, x + 270, sectionY + 68, 90, 25, "ЖУРНАЛ", accent);
        drawButton(c, x + 370, sectionY + 68, 115, 25, "КОПИИ", accent);
        if (ids.isEmpty()) {
            drawUiText(c, Text.literal("Пока нет зарегистрированных расширений."), x, sectionY + 19, 0xFFB8CCD9, false);
            drawUiText(c, Text.literal("Создай черновик новой функции для технической проверки."), x, sectionY + 33, 0xFF829BAC, false);
            return;
        }

        selectedExtensionIndex = Math.max(0, Math.min(selectedExtensionIndex, ids.size() - 1));
        int listPageCount = Math.max(1, (ids.size() + 1) / 2);
        extensionListPage = Math.max(0, Math.min(extensionListPage, listPageCount - 1));
        int listStart = extensionListPage * 2;
        for (int i = listStart; i < Math.min(listStart + 2, ids.size()); i++) {
            String id = ids.get(i);
            int rowY = sectionY + 16 + (i - listStart) * 25;
            boolean selected = i == selectedExtensionIndex;
            drawRounded(c, x, rowY, 320, 22, 6, selected ? 0xFF31566A : 0x88304455);
            String label = VectorExtensionStore.getDisplayName(id);
            if (label.length() > 25) label = label.substring(0, 22) + "...";
            String status = VectorExtensionStore.getStatus(id).toUpperCase(java.util.Locale.ROOT);
            Text fittedStatus = fitUiText(Text.literal(status), 100);
            int statusWidth = effectiveUiTextWidth(fittedStatus);
            int nameBudget = Math.max(40, 298 - statusWidth);
            drawUiText(c, fitUiText(Text.literal(label), nameBudget), x + 7, rowY + 7,
                    0xFFE6F1F7, false, nameBudget);
            drawUiText(c, fittedStatus, x + 313 - statusWidth, rowY + 7,
                    "INSTALLED".equals(status) ? 0xFF8BF0BD : 0xFFE2C58A, false, 100);
            drawButton(c, x + 327, rowY, 20, 22, "✎", accent);
            drawModuleTrashIcon(c, x + 351, rowY);
        }
        if (listPageCount > 1) {
            drawUiText(c, Text.literal((extensionListPage + 1) + "/" + listPageCount),
                    x + 374, sectionY + 24, 0xFFB8CCD9, false);
            drawButton(c, x + 400, sectionY + 16, 34, 22, "‹", accent);
            drawButton(c, x + 440, sectionY + 16, 34, 22, "›", accent);
        }

        String selectedId = ids.get(selectedExtensionIndex);
        String status = VectorExtensionStore.getStatus(selectedId);
        int controlsY = sectionY + 104;
        if ("pending_approval".equals(status)) {
            drawButton(c, x, controlsY, 156, 25, "ОДОБРИТЬ УСТАНОВКУ", accent);
        } else {
            drawButton(c, x, controlsY, 156, 25,
                    VectorPermissionStore.isExtensionEnabled(selectedId) ? "ОТКЛЮЧИТЬ" : "ВКЛЮЧИТЬ", accent);
        }
        VectorExtensionWorkerSession.State workerState = VectorExtensionWorkerRuntime.getState(selectedId);
        boolean workerLaunching = VectorExtensionWorkerRuntime.isLaunching(selectedId);
        String workerLabel = workerLaunching ? "WORKER: ЗАПУСК..."
                : workerState == null ? "WORKER: ОСТАНОВЛЕН"
                : "WORKER: " + switch (workerState) {
                    case STARTING -> "СТАРТ";
                    case HANDSHAKING -> "HANDSHAKE";
                    case READY -> "РАБОТАЕТ";
                    case STOPPING -> "ОСТАНОВКА";
                    case STOPPED -> "ОСТАНОВЛЕН";
                    case FAILED -> "ОШИБКА";
                };
        drawButton(c, x + 166, controlsY, 160, 25, workerLabel, accent);
        if (!"pending_approval".equals(status)) {
            String deleteLabel = selectedId.equals(pendingDeleteExtensionId)
                    && System.currentTimeMillis() < pendingDeleteUntil ? "ПОДТВЕРДИТЬ УДАЛЕНИЕ" : "УДАЛИТЬ";
            drawButton(c, x + 340, controlsY, 145, 25, deleteLabel, 0xFFE07A7A);
        }

        java.util.Map<String, Boolean> modulePermissions = VectorPermissionStore.getExtensionPermissions(selectedId);
        java.util.List<String> missingPermissions = modulePermissions.entrySet().stream()
                .filter(entry -> !entry.getValue()).map(java.util.Map.Entry::getKey).toList();
        String readiness;
        if ("pending_approval".equals(status)) readiness = "ОЖИДАЕТ ОДОБРЕНИЯ · сначала нажми «ОДОБРИТЬ УСТАНОВКУ».";
        else if (!VectorPermissionStore.isExtensionEnabled(selectedId)) readiness = "МОДУЛЬ ВЫКЛЮЧЕН · нажми «ВКЛЮЧИТЬ».";
        else if (!"installed".equals(status)) readiness = "МОДУЛЬ НЕ ЗАПУЩЕН · статус: " + status.toUpperCase(java.util.Locale.ROOT);
        else if (!missingPermissions.isEmpty()) readiness = "НЕ ВЫДАНЫ ПРАВА: " + String.join(", ", missingPermissions)
                + " · открой ДОСТУП.";
        else readiness = "ГОТОВ · условия проверяются автоматически.";
        drawUiText(c, Text.literal(trimUiString(readiness, 500)),
                x, controlsY + 36, missingPermissions.isEmpty() ? 0xFF91A9B8 : 0xFFFFC58B, false);
    }
    private void renderSettings(DrawContext c, int x, int y, int accent) {
        drawLine(c, "ЦВЕТ ПАНЕЛИ", colorTarget.toUpperCase(java.util.Locale.ROOT), x, y);
        drawButton(c, x, y + 22, 94, 26, "ФОН", accent);
        drawButton(c, x + 101, y + 22, 94, 26, "АКЦЕНТ", accent);
        drawButton(c, x + 202, y + 22, 98, 26, "КОНТУР", accent);
        drawColorField(c, x, y + 59, 240, 144);
        drawHueBar(c, x, y + 214, 240, 12);
        int selected = currentPickerColor();
        drawRounded(c, x + 253, y + 65, 47, 47, 12, 0xFF000000 | selected);
        String hex = String.format(java.util.Locale.ROOT, "#%06X", selected & 0xFFFFFF);
        drawUiText(c, Text.literal(hex), x + 251, y + 120, 0xFFFFFFFF, false);
        int controlsX = x + 315;
        int controlsWidth = 190;
        drawSlider(c, controlsX, y + 8, controlsWidth, "ПРОЗРАЧНОСТЬ ПАНЕЛИ",
                (95 - VectorConfig.backgroundOpacity) / 80.0f);
        drawSlider(c, controlsX, y + 43, controlsWidth, "РАЗМЕР ПАНЕЛИ",
                (VectorConfig.uiScale - 0.55f) / 0.65f);
        drawSlider(c, controlsX, y + 78, controlsWidth, "РАЗМЕР ТЕКСТА",
                (VectorConfig.uiTextScale - 0.80f) / 0.55f);
        drawButton(c, controlsX, y + 111, controlsWidth, 27,
                "ЖИРНЫЙ ТЕКСТ: " + (VectorConfig.uiTextBold ? "ВКЛ" : "ВЫКЛ"), accent);
        drawRounded(c, controlsX, y + 151, 200, 26, 8, 0xCC1A2D3C);
        drawRounded(c, controlsX, y + 151, 3, 26, 2, accent);
        String phoneBinding = "ТЕЛЕФОН · " + VectorPhoneHud.compactKey(VectorClient.getPhoneKeyLabel());
        drawUiText(c, Text.literal(phoneBinding), controlsX + 10, y + 160,
                0xFFE5F0F6, false, 180);
        drawUiText(c, Text.literal("Клавиша меняется в настройках Minecraft"),
                controlsX, y + 181, 0xFF91A9B8, false, controlsWidth);
        drawSlider(c, controlsX, y + 220, controlsWidth, "МАСШТАБ ТЕЛЕФОНА",
                (VectorConfig.phoneScale - 0.65f) / 0.50f);
        drawRounded(c, x, y + 246, 300, 58, 10, 0xAA142532);
        drawUiText(c, Text.literal("ПРИМЕР ОФОРМЛЕНИЯ"), x + 10, y + 251,
                0xFF8BE0FF, false, 280);
        drawUiText(c, Text.literal("VECTOR · Пример текста 123"), x + 10, y + 266,
                0xFFEAF4F8, true, 280);
        drawUiText(c, Text.literal("Размер и жирность применяются ко всем разделам."),
                x + 10, y + 286, 0xFF91A9B8, false, 280);
    }

    private void drawColorField(DrawContext c, int x, int y, int w, int h) {
        int cols = 30, rows = 18;
        int cellW = w / cols, cellH = h / rows;
        if (cachedColorFieldColors == null || Float.compare(cachedColorFieldHue, pickerHue) != 0) {
            cachedColorFieldColors = new int[cols * rows];
            cachedColorFieldHue = pickerHue;
            for (int row = 0; row < rows; row++) {
                float brightness = 1f - row / (float)(rows - 1);
                for (int col = 0; col < cols; col++) {
                    float saturation = col / (float)(cols - 1);
                    cachedColorFieldColors[row * cols + col] =
                            0xFF000000 | java.awt.Color.HSBtoRGB(pickerHue, saturation, brightness);
                }
            }
        }
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                c.fill(x + col * cellW, y + row * cellH,
                        x + (col + 1) * cellW, y + (row + 1) * cellH,
                        cachedColorFieldColors[row * cols + col]);
            }
        }
        int cx = x + Math.round(pickerSaturation * (w - 1));
        int cy = y + Math.round((1f - pickerBrightness) * (h - 1));
        drawPickerRing(c, cx, cy);
    }

    private void drawHueBar(DrawContext c, int x, int y, int w, int h) {
        int segments = 60;
        for (int i = 0; i < segments; i++) {
            int color = java.awt.Color.HSBtoRGB(i / (float)segments, 1f, 1f);
            int left = x + i * w / segments;
            int right = x + (i + 1) * w / segments;
            c.fill(left, y, right, y + h, 0xFF000000 | color);
        }
        int marker = x + Math.round(pickerHue * (w - 1));
        drawRounded(c, marker - 2, y - 3, 4, h + 6, 2, 0xFFFFFFFF);
    }

    private void drawPickerRing(DrawContext c, int cx, int cy) {
        for (int yy = -5; yy <= 5; yy++) {
            int span = (int)Math.sqrt(Math.max(0, 25 - yy * yy));
            c.fill(cx - span - 1, cy + yy, cx - span + 1, cy + yy + 1, 0xFF101820);
            c.fill(cx + span, cy + yy, cx + span + 2, cy + yy + 1, 0xFFFFFFFF);
        }
    }

    private int currentPickerColor() {
        return switch (colorTarget) {
            case "accent" -> VectorConfig.accentColor;
            case "outline" -> VectorConfig.outlineColor;
            default -> VectorConfig.backgroundColor;
        };
    }

    private void loadPickerColor() {
        int color = currentPickerColor();
        float[] hsb = java.awt.Color.RGBtoHSB((color >> 16) & 255,
                (color >> 8) & 255, color & 255, null);
        pickerHue = hsb[0];
        pickerSaturation = hsb[1];
        pickerBrightness = hsb[2];
    }

    private void updatePicker(double mouseX, double mouseY, boolean hueBar) {
        int x = panelX + 186;
        int y = panelY + 95;
        if (hueBar) {
            pickerHue = Math.max(0f, Math.min(1f, (float)(mouseX - x) / 240f));
        } else {
            pickerSaturation = Math.max(0f, Math.min(1f, (float)(mouseX - x) / 240f));
            pickerBrightness = 1f - Math.max(0f, Math.min(1f, (float)(mouseY - (y + 59)) / 144f));
        }
        int rgb = java.awt.Color.HSBtoRGB(pickerHue, pickerSaturation, pickerBrightness) & 0xFFFFFF;
        if ("accent".equals(colorTarget)) VectorConfig.accentColor = rgb;
        else if ("outline".equals(colorTarget)) VectorConfig.outlineColor = rgb;
        else VectorConfig.backgroundColor = rgb;
        // Persist once on mouseReleased; writing config on every drag event caused disk I/O stutter.
    }

    private void renderSounds(DrawContext c, int x, int y, int accent) {
        drawButton(c, x, y + 12, 145, 30, "ЗВУКИ UI: " + (VectorConfig.uiSounds ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x + 155, y + 12, 145, 30, "ГОЛОСОВЫЕ: " + (VectorConfig.voiceSounds ? "ВКЛ" : "ВЫКЛ"), accent);
        drawUiText(c, Text.literal("ИНТЕРФЕЙСНЫЕ ЗВУКИ"), x, y + 57, 0xFFD0DFE9, false);
        drawButton(c, x, y + 73, 240, 30, "КЛИК  ·  " + soundLabel(VectorConfig.clickSound), accent);
        drawSpeakerButton(c, x + 250, y + 73, accent);
        drawButton(c, x, y + 114, 240, 30, "ЗАПИСЬ  ·  " + soundLabel(VectorConfig.voiceStartSound), accent);
        drawSpeakerButton(c, x + 250, y + 114, accent);
        drawButton(c, x, y + 155, 240, 30, "ОТВЕТ  ·  " + soundLabel(VectorConfig.responseSound), accent);
        drawSpeakerButton(c, x + 250, y + 155, accent);
        drawSlider(c, x, y + 205, 300, "ГРОМКОСТЬ ИНТЕРФЕЙСА", VectorConfig.soundVolume);
    }
    private String soundLabel(String id) {
        return switch (id) {
            case "soft" -> "МЯГКИЙ";
            case "ping" -> "ЗВОНОК";
            case "glass" -> "СТЕКЛО";
            case "pulse" -> "ИМПУЛЬС";
            case "sonar" -> "ПЛИНГ";
            case "bloom" -> "РАССВЕТ";
            case "ripple" -> "ВОЛНА";
            case "bell" -> "КОЛОКОЛЬЧИК";
            case "chime" -> "ПЕРЕЛИВ";
            case "harp" -> "АРФА";
            case "xylophone" -> "КСИЛОФОН";
            case "flute" -> "ФЛЕЙТА";
            case "bit" -> "БИТ";
            case "cowbell" -> "БУБЕНЧИК";
            case "guitar" -> "ГИТАРА";
            case "iron_xylophone" -> "ЖЕЛЕЗНЫЙ КСИЛОФОН";
            case "banjo" -> "БАНДЖО";
            default -> "МЯГКИЙ";
        };
    }

    private void drawSpeakerButton(DrawContext c, int x, int y, int accent) {
        drawButton(c, x, y, 32, 26, "", accent);
        int color = 0xFFFFFFFF;
        c.fill(x + 8, y + 10, x + 12, y + 17, color);
        c.fill(x + 12, y + 7, x + 15, y + 20, color);
        c.fill(x + 15, y + 5, x + 17, y + 22, color);
        c.fill(x + 19, y + 8, x + 20, y + 10, color);
        c.fill(x + 21, y + 6, x + 22, y + 8, color);
        c.fill(x + 19, y + 17, x + 20, y + 19, color);
        c.fill(x + 21, y + 19, x + 22, y + 21, color);
    }
    private void showExtensionNotice(String message) {
        VectorToastHud.show("VECTOR", message);
    }

    private void drawModule(DrawContext c, String name, String state, boolean ready, int accent) {
        c.fill(panelX + 185, moduleY, panelX + panelWidth - 20, moduleY + 30, 0x553D5668);
        c.fill(panelX + 185, moduleY, panelX + 187, moduleY + 30, accent);
        drawUiText(c, Text.literal(name), panelX + 197, moduleY + 10, 0xFFFFFFFF, false);
        int rightEdge = panelX + panelWidth - 30;
        int columnWidth = Math.max(1, rightEdge - (panelX + 197));
        int valueBudget = Math.max(1, Math.min(210, columnWidth / 2));
        String fittedState = trimUiString(state, valueBudget);
        int valueWidth = effectiveUiTextWidth(fittedState);
        int nameBudget = Math.max(1, columnWidth - valueWidth - 8);
        drawUiText(c, Text.literal(trimUiString(name, nameBudget)),
                panelX + 197, moduleY + 10, 0xFFFFFFFF, false, nameBudget);
        drawUiText(c, Text.literal(fittedState), rightEdge - valueWidth, moduleY + 10,
                ready ? 0xFF8BF0BD : 0xFFE2C58A, false, valueWidth + 2);
        moduleY += 38;
    }

    private void drawColumnLine(DrawContext c, String label, String value, int x, int columnWidth, int y) {
        Text fittedValue = fitUiText(Text.literal(value), Math.max(24, columnWidth / 2));
        int valueWidth = effectiveUiTextWidth(fittedValue);
        int labelBudget = Math.max(24, columnWidth - valueWidth - 10);
        drawUiText(c, fitUiText(Text.literal(label), labelBudget), x, y,
                0xFFD0DFE9, false, labelBudget);
        drawUiText(c, fittedValue, x + columnWidth - valueWidth, y,
                0xFF8BE0FF, false, valueWidth + 2);
    }

    private void drawLine(DrawContext c, String label, String value, int x, int y) {
        int rightEdge = panelX + panelWidth - 28;
        int valueBudget = Math.min(210, Math.max(40, rightEdge - x - 100));
        Text fittedValue = fitUiText(Text.literal(value), valueBudget);
        int valueWidth = effectiveUiTextWidth(fittedValue);
        int labelBudget = Math.max(24, rightEdge - x - valueWidth - 12);
        drawUiText(c, fitUiText(Text.literal(label), labelBudget), x, y,
                0xFFD0DFE9, false, labelBudget);
        drawUiText(c, fittedValue, rightEdge - valueWidth, y,
                0xFF8BE0FF, false, valueWidth + 2);
    }

    private void drawRounded(DrawContext c, int x, int y, int w, int h, int radius, int color) {
        int r = Math.min(radius, Math.min(w, h) / 2);
        for (int row = 0; row < h; row++) {
            int inset = 0;
            if (row < r) inset = r - 1 - (int)Math.floor(Math.sqrt(r*r - (r-row-0.5)*(r-row-0.5)));
            else if (row >= h-r) { int d = row-(h-r); inset = r - 1 - (int)Math.floor(Math.sqrt(r*r - (d+0.5)*(d+0.5))); }
            c.fill(x + inset, y + row, x + w - inset, y + row + 1, color);
        }
    }

    private void drawModuleTrashIcon(DrawContext c, int x, int y) {
        boolean hover = inside(pointerX, pointerY, x, y, x + 22, y + 22);
        drawRounded(c, x, y, 22, 22, 6, hover ? 0xFF713E49 : 0xAA293846);
        int color = hover ? 0xFFFFC3C8 : 0xFFB88C95;
        c.fill(x + 7, y + 6, x + 15, y + 8, color);
        c.fill(x + 8, y + 4, x + 14, y + 6, color);
        c.fill(x + 9, y + 3, x + 13, y + 4, color);
        c.fill(x + 8, y + 8, x + 14, y + 17, color);
        c.fill(x + 10, y + 10, x + 11, y + 15, 0xFF713E49);
        c.fill(x + 12, y + 10, x + 13, y + 15, 0xFF713E49);
    }

    private void drawButton(DrawContext c, int x, int y, int w, int h, String label, int accent) {
        boolean hover = inside(pointerX, pointerY, x, y, x + w, y + h);
        int radius = Math.min(9, h / 2);
        int accentColor = 0xFF000000 | (accent & 0x00FFFFFF);
        int edge = hover ? 0xFF80DDF4 : 0x665A788B;
        int face = hover ? 0xF02A5064 : 0xE8172B3A;
        drawRounded(c, x, y + 2, w, h - 1, radius, 0x66000000);
        drawRounded(c, x, y, w, h, radius, edge);
        drawRounded(c, x + 1, y + 1, w - 2, h - 2, Math.max(3, radius - 1), face);
        c.fill(x + 9, y + 2, x + w - 9, y + 3, hover ? 0x5589DFF4 : 0x223F738B);
        c.fill(x + 4, y + 5, x + 5, y + h - 5, hover ? accentColor : 0x664A8198);
        if (hover) c.fill(x + w - 3, y + 6, x + w - 2, y + h - 6, 0x5586E4F4);
        if (System.currentTimeMillis() - lastClickAt < 150 && inside(lastClickX, lastClickY, x, y, x + w, y + h)) {
            drawRounded(c, x, y, w, h, Math.min(15, h / 2), 0x55FFFFFF);
        }
        int horizontalPadding = w <= 24 ? 4 : w <= 40 ? 8 : 18;
        int labelBudget = Math.max(1, w - horizontalPadding);
        float labelScale = uiTextScaleForHeight(effectiveUiTextScale(), h - 4);
        Text fittedLabel = fitUiTextAtScale(Text.literal(label), labelBudget, labelScale);
        int labelWidth = (int)Math.ceil(textRenderer.getWidth(fittedLabel) * labelScale * 1.12f);
        int textY = y + Math.round((h - 9f * labelScale * 1.12f) / 2f);
        drawUiTextBounded(c, fittedLabel, x + Math.max(2, (w - labelWidth) / 2),
                textY, hover ? 0xFFFFFFFF : 0xFFE5F0F6, false, labelBudget, h - 4);
    }

    private void drawSlider(DrawContext c, int x, int y, int width, String label, float value) {
        float clamped = Math.max(0f, Math.min(1f, value));
        String percent = Math.round(clamped * 100f) + "%";
        int percentWidth = effectiveUiTextWidth(percent);
        int labelBudget = Math.max(20, width - percentWidth - 8);
        drawUiText(c, fitUiText(Text.literal(label), labelBudget),
                x, y, 0xFFD0DFE9, false, labelBudget);
        drawUiText(c, Text.literal(percent), x + width - percentWidth, y,
                0xFF8BE0FF, false, percentWidth + 2);
        int trackY = y + 14;
        drawRounded(c, x, trackY, width, 6, 3, 0xFF263B4A);
        drawRounded(c, x, trackY, Math.max(6, Math.round(width * clamped)), 6, 3, 0xFF55D8FF);
        int knobX = x + Math.round((width - 8) * clamped);
        drawRounded(c, knobX, trackY - 3, 8, 12, 4, 0xFFFFFFFF);
    }

    private void setSliderValue(double mouseX) {
        int x = "tts".equals(sliderTarget) ? panelX + 470
                : ("phonescale".equals(sliderTarget) || "opacity".equals(sliderTarget)
                    || "uiscale".equals(sliderTarget) || "textscale".equals(sliderTarget))
                    ? panelX + 513 : panelX + 176;
        int width = ("phonescale".equals(sliderTarget) || "opacity".equals(sliderTarget)
                || "uiscale".equals(sliderTarget) || "textscale".equals(sliderTarget))
                ? 190 : "tts".equals(sliderTarget) ? 255 : 300;
        float value = (float)Math.max(0.0, Math.min(1.0, (mouseX - x) / (double)width));
        if ("sound".equals(sliderTarget)) VectorConfig.soundVolume = value;
        else if ("opacity".equals(sliderTarget)) VectorConfig.backgroundOpacity = 95 - Math.round(value * 80f);
        else if ("tts".equals(sliderTarget)) VectorConfig.ttsVolume = value;
        else if ("uiscale".equals(sliderTarget)) VectorConfig.uiScale = 0.55f + value * 0.65f;
        else if ("textscale".equals(sliderTarget)) VectorConfig.uiTextScale = 0.80f + value * 0.55f;
        else if ("phonescale".equals(sliderTarget)) VectorConfig.phoneScale = 0.65f + value * 0.50f;
    }

    private void drawPalette(DrawContext c, int x, int y, int[] colors, int selected) {
        for (int i = 0; i < colors.length; i++) {
            int sx = x + i * 11;
            c.fill(sx, y, sx + 9, y + 9, 0xFF000000 | colors[i]);
            if (colors[i] == selected) {
                c.fill(sx - 1, y - 1, sx + 10, y, 0xFFFFFFFF);
                c.fill(sx - 1, y + 9, sx + 10, y + 10, 0xFFFFFFFF);
            }
        }
    }

    private void drawInput(DrawContext c, int x, int y, int w, int h, String value, boolean focused) {
        drawRounded(c, x, y, w, h, 9, focused ? 0xEE526D80 : 0xCC304454);
        drawRounded(c, x + 8, y + 2, w - 16, 1, 1, focused ? 0x887BE0FF : 0x558198A8);
        drawUiText(c, fitUiText(Text.literal(value), w - 22), x + 9, y + 9,
                0xFFFFFFFF, false, w - 22);
    }

    
    private String aiStatus() {
        if (!VectorConfig.aiEnabled) return "ВЫКЛЮЧЕН";
        if ("local".equalsIgnoreCase(VectorConfig.aiProvider)) return LocalQwenRuntime.getStatus();
        if (VectorConfig.groqApiKey.isBlank() && VectorConfig.geminiApiKey.isBlank()) return "НУЖЕН API-КЛЮЧ";
        return "НАСТРОЕН";
    }
    private String tabTitle() {
        return switch (tab) {
            case OVERVIEW -> "ЦЕНТР УПРАВЛЕНИЯ";
            case VOICE -> "ГОЛОСОВОЙ МОДУЛЬ";
            case AI -> "ПОДКЛЮЧЕНИЕ НЕЙРОСЕТИ";
            case MODULES -> "АРХИТЕКТУРА МОДУЛЕЙ";
            case SETTINGS -> "ПЕРСОНАЛИЗАЦИЯ";
            case SOUNDS -> "ЗВУКОВОЙ МОДУЛЬ";
            case ACCESS -> "ДОСТУП И ПОВЕДЕНИЕ VECTOR";
            case QWEN -> "СОСТОЯНИЕ ЛОКАЛЬНОЙ QWEN";
            case MEMORY -> "ДОЛГОВРЕМЕННАЯ ПАМЯТЬ";
        };
    }
    private static float ease(float v) { return v * v * (3f - 2f * v); }

    private Identifier soundEvent(String name) {
        return Identifier.of("minecraft", switch (name) {
            case "ping" -> "entity.experience_orb.pickup";
            case "glass" -> "block.amethyst_block.hit";
            case "pulse" -> "block.beacon.activate";
            case "sonar", "bit" -> "block.note_block.pling";
            case "bloom" -> "block.conduit.activate";
            case "ripple" -> "block.respawn_anchor.charge";
            case "bell" -> "block.note_block.bell";
            case "chime" -> "block.note_block.chime";
            case "harp" -> "block.note_block.harp";
            case "xylophone" -> "block.note_block.xylophone";
            case "flute" -> "block.note_block.flute";
            case "cowbell" -> "block.note_block.cow_bell";
            case "guitar" -> "block.note_block.guitar";
            case "iron_xylophone" -> "block.note_block.iron_xylophone";
            case "banjo" -> "block.note_block.banjo";
            default -> "block.note_block.hat";
        });
    }

    private float soundPitch(String name) {
        return switch (name) {
            case "glass" -> 1.12f;
            case "pulse" -> 0.82f;
            case "sonar", "flute" -> 1.28f;
            case "bloom" -> 0.94f;
            case "ripple" -> 0.72f;
            case "bell" -> 1.08f;
            case "chime" -> 1.22f;
            case "harp" -> 0.96f;
            case "xylophone" -> 1.10f;
            case "bit" -> 1.34f;
            case "cowbell" -> 0.88f;
            case "guitar" -> 0.92f;
            case "iron_xylophone" -> 1.14f;
            case "banjo" -> 0.98f;
            default -> 1.0f;
        };
    }

    private void playUiSound() {
        if (!VectorConfig.uiSounds || client == null) return;
        String name = VectorConfig.clickSound;
        client.getSoundManager().play(new PositionedSoundInstance(soundEvent(name), SoundCategory.MASTER,
                VectorConfig.soundVolume, soundPitch(name), Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }

    private void playPreviewClickSound() {
        if (client == null) return;
        String name = VectorConfig.clickSound;
        client.getSoundManager().play(new PositionedSoundInstance(soundEvent(name), SoundCategory.MASTER,
                VectorConfig.soundVolume, soundPitch(name), Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }
    private void playPreviewStartSound() {
        if (client == null) return;
        Identifier event = soundEvent(VectorConfig.voiceStartSound);
        client.getSoundManager().play(new PositionedSoundInstance(event, SoundCategory.MASTER,
                VectorConfig.soundVolume, soundPitch(VectorConfig.voiceStartSound), Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }

    private void playPreviewSound() {
        if (client == null) return;
        Identifier event = soundEvent(VectorConfig.responseSound);
        client.getSoundManager().play(new PositionedSoundInstance(event, SoundCategory.MASTER,
                VectorConfig.soundVolume, soundPitch(VectorConfig.responseSound), Random.create(), false, 0,
                net.minecraft.client.sound.SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        float uiScale = fitUiScale(VectorConfig.uiScale, width, height);
        mx = (mx - width / 2.0f) / uiScale + width / 2.0f;
        my = (my - height / 2.0f) / uiScale + height / 2.0f;
        if (button != 0) return super.mouseClicked(mx, my, button);
        lastClickX = mx; lastClickY = my; lastClickAt = System.currentTimeMillis();
        int tabStep = Math.max(12, Math.min(43, Math.round((panelHeight - 86) / 8.5f)));
        int tabHeight = Math.min(33, Math.max(11, tabStep - 2));
        for (int i = 0; i < Tab.values().length; i++) {
            int ty = panelY + 69 + i * tabStep;
            int itemY = ty - tabHeight / 2;
            if (inside(mx, my, panelX + 17, itemY, panelX + 160, itemY + tabHeight)) {
                if (tab != Tab.values()[i]) {
                    tab = Tab.values()[i];
                    tabChangedAt = System.currentTimeMillis();
                    if (tab == Tab.MEMORY) {
                        cachedMemoryEntries = null;
                        cachedHistoryEntries = null;
                    }
                    playUiSound();
                }
                keyFocused = modelFocused = ttsKeyFocused = groqKeyFocused = geminiKeyFocused = false;
                promptFocused = false;
                return true;
            }
        }
        int x = panelX + 198, y = panelY + 66 + 29;
        float contentFade = ease(Math.min(1f, (System.currentTimeMillis() - tabChangedAt) / 180f));
        double contentOffsetY = (1f - contentFade) * 5f;
        mx = x + (mx - x) / 1.025;
        my = y + (my - y - contentOffsetY) / 1.025;
        if (!inside(mx, my, x, y,
                panelX + panelWidth - 14, panelY + panelHeight - 30)) return true;
        if (tab == Tab.MEMORY) {
            if (inside(mx, my, x, y, x + 104, y + 24)) {
                memoryHistoryView = false;
                memoryPage = 0;
                cachedMemoryEntries = null;
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 114, y, x + 226, y + 24)) {
                memoryHistoryView = true;
                historyPage = 0;
                cachedHistoryEntries = null;
                playUiSound();
                return true;
            }
            if (memoryHistoryView) {
                if (cachedHistoryEntries == null) {
                    cachedHistoryEntries = new java.util.ArrayList<>(VectorMemoryStore.recentHistory(100));
                    java.util.Collections.reverse(cachedHistoryEntries);
                }
                int pages = Math.max(1, (cachedHistoryEntries.size() + 3) / 4);
                historyPage = Math.max(0, Math.min(historyPage, pages - 1));
                if (pages > 1 && inside(mx, my, x + 150, y + 262, x + 188, y + 287)) {
                    historyPage = Math.max(0, historyPage - 1);
                    playUiSound();
                } else if (pages > 1 && inside(mx, my, x + 272, y + 262, x + 310, y + 287)) {
                    historyPage = Math.min(pages - 1, historyPage + 1);
                    playUiSound();
                }
                return true;
            }
            if (cachedMemoryEntries == null) cachedMemoryEntries = VectorMemoryStore.recentMemories(100);
            java.util.List<com.google.gson.JsonObject> entries = cachedMemoryEntries;
            int pages = Math.max(1, (entries.size() + 3) / 4);
            memoryPage = Math.max(0, Math.min(memoryPage, pages - 1));
            if (pages > 1 && inside(mx, my, x + 150, y + 262, x + 188, y + 287)) {
                memoryPage = Math.max(0, memoryPage - 1);
                playUiSound();
                return true;
            }
            if (pages > 1 && inside(mx, my, x + 272, y + 262, x + 310, y + 287)) {
                memoryPage = Math.min(pages - 1, memoryPage + 1);
                playUiSound();
                return true;
            }
            int start = memoryPage * 4;
            for (int i = start; i < Math.min(start + 4, entries.size()); i++) {
                com.google.gson.JsonObject entry = entries.get(i);
                int rowY = y + 63 + (i - start) * 46;
                if (inside(mx, my, x + 428, rowY + 10, x + 512, rowY + 35)) {
                    String content = entry.get("content").getAsString();
                    if (!content.equals(pendingDeleteMemory)
                            || System.currentTimeMillis() >= pendingDeleteMemoryUntil) {
                        pendingDeleteMemory = content;
                        pendingDeleteMemoryUntil = System.currentTimeMillis() + 5000L;
                    } else {
                        boolean removed = VectorMemoryStore.removeMemory(content);
                        pendingDeleteMemory = null;
                        pendingDeleteMemoryUntil = 0L;
                        cachedMemoryEntries = null;
                        VectorHud.setProviderNotice(removed ? "Запись памяти удалена." : "Не удалось удалить запись памяти.");
                    }
                    playUiSound();
                    return true;
                }
            }
            return true;
        }
        if (tab == Tab.MODULES) {
            java.util.List<String> ids = VectorPermissionStore.getExtensionIds().stream()
                    .filter(VectorExtensionStore::isRegistered).toList();
            int sectionY = y + 158;
            if (inside(mx, my, x, sectionY + 68, x + 150, sectionY + 93)) {
                if (client != null) client.setScreen(new VectorExtensionBuilderScreen(this));
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 160, sectionY + 68, x + 260, sectionY + 93)) {
                if (client != null) client.setScreen(new VectorExtensionDraftReviewScreen(this));
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 270, sectionY + 68, x + 360, sectionY + 93)) {
                if (client != null) client.setScreen(new VectorExtensionLogScreen(this));
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 370, sectionY + 68, x + 485, sectionY + 93)) {
                if (client != null) client.setScreen(new VectorExtensionBackupScreen(this));
                playUiSound();
                return true;
            }
            int listPageCount = Math.max(1, (ids.size() + 1) / 2);
            extensionListPage = Math.max(0, Math.min(extensionListPage, listPageCount - 1));
            int listStart = extensionListPage * 2;
            if (listPageCount > 1 && inside(mx, my, x + 400, sectionY + 16, x + 434, sectionY + 38)) {
                extensionListPage = Math.max(0, extensionListPage - 1);
                selectedExtensionIndex = extensionListPage * 2;
                extensionPermissionPage = 0;
                playUiSound();
                return true;
            }
            if (listPageCount > 1 && inside(mx, my, x + 440, sectionY + 16, x + 474, sectionY + 38)) {
                extensionListPage = Math.min(listPageCount - 1, extensionListPage + 1);
                selectedExtensionIndex = extensionListPage * 2;
                extensionPermissionPage = 0;
                playUiSound();
                return true;
            }
            for (int i = listStart; i < Math.min(listStart + 2, ids.size()); i++) {
                int rowY = sectionY + 16 + (i - listStart) * 25;
                String rowId = ids.get(i);
                if (inside(mx, my, x + 327, rowY, x + 347, rowY + 22)) {
                    if ("pending_approval".equals(VectorExtensionStore.getStatus(rowId))) {
                        showExtensionNotice("Сначала одобри установку модуля, затем его можно редактировать.");
                    } else {
                        try {
                            VectorAutomationModuleStore.readEditableSpec(rowId);
                            if (client != null) client.setScreen(new VectorExtensionBuilderScreen(this, rowId));
                        } catch (Exception exception) {
                            String reason = exception.getMessage() == null
                                    ? "У модуля нет поддерживаемой спецификации automation.json."
                                    : exception.getMessage();
                            showExtensionNotice("Этот модуль нельзя редактировать здесь: " + reason);
                        }
                    }
                    playUiSound();
                    return true;
                }
                if (inside(mx, my, x + 351, rowY, x + 373, rowY + 22)) {
                    long now = System.currentTimeMillis();
                    if (!rowId.equals(pendingDeleteExtensionId) || now >= pendingDeleteUntil) {
                        pendingDeleteExtensionId = rowId;
                        pendingDeleteUntil = now + 5000L;
                        showExtensionNotice("Удалить «" + VectorExtensionStore.getDisplayName(rowId)
                                + "»? Нажми корзину ещё раз в течение 5 секунд. Перед удалением будет создана резервная копия.");
                    } else {
                        boolean removed = VectorExtensionStore.uninstallExtension(rowId);
                        pendingDeleteExtensionId = null;
                        pendingDeleteUntil = 0L;
                        if (removed) {
                            java.util.List<String> remaining = VectorPermissionStore.getExtensionIds().stream()
                                    .filter(VectorExtensionStore::isRegistered).toList();
                            selectedExtensionIndex = remaining.isEmpty() ? 0 : Math.min(i, remaining.size() - 1);
                            extensionListPage = remaining.isEmpty() ? 0 : selectedExtensionIndex / 2;
                            extensionPermissionPage = 0;
                        }
                        showExtensionNotice(removed
                                ? "Модуль «" + VectorExtensionStore.getDisplayName(rowId)
                                    + "» удалён. Резервная копия сохранена."
                                : "Не удалось удалить модуль. Проверь журнал расширений.");
                    }
                    playUiSound();
                    return true;
                }
                if (inside(mx, my, x, rowY, x + 320, rowY + 22)) {
                    if (selectedExtensionIndex != i) extensionPermissionPage = 0;
                    selectedExtensionIndex = i;
                    extensionListPage = i / 2;
                    playUiSound();
                    return true;
                }
            }
            if (!ids.isEmpty()) {
                selectedExtensionIndex = Math.max(0, Math.min(selectedExtensionIndex, ids.size() - 1));
                String id = ids.get(selectedExtensionIndex);
                String status = VectorExtensionStore.getStatus(id);
                int controlsY = sectionY + 104;
                if (inside(mx, my, x, controlsY, x + 156, controlsY + 25)) {
                    boolean success;
                    if ("pending_approval".equals(status)) {
                        if (client != null) {
                            client.setScreen(new VectorModuleApprovalScreen(this, id));
                            showExtensionNotice("Проверь список функций и разрешений перед подтверждением модуля.");
                        } else {
                            showExtensionNotice("Не удалось открыть карточку подтверждения модуля.");
                        }
                        playUiSound();
                        return true;
                    } else if ("disabled".equals(status) && !VectorPermissionStore.isExtensionEnabled(id)) {
                        success = VectorExtensionStore.enableExtension(id);
                        showExtensionNotice(success ? "Расширение " + id + " включено." : "Не удалось включить " + id + ".");
                    } else if (VectorPermissionStore.isExtensionEnabled(id)
                            || "installed".equals(status) || "failed".equals(status)) {
                        success = VectorExtensionStore.disableExtension(id);
                        showExtensionNotice(success ? "Расширение " + id + " отключено." : "Не удалось отключить " + id + ".");
                    } else {
                        success = false;
                        showExtensionNotice("Нельзя изменить состояние расширения: " + status);
                    }
                    playUiSound();
                    return true;
                }
                if (inside(mx, my, x + 166, controlsY, x + 326, controlsY + 25)) {
                    VectorExtensionWorkerSession.State workerState =
                            VectorExtensionWorkerRuntime.getState(id);
                    if (VectorExtensionWorkerRuntime.isLaunching(id)) {
                        showExtensionNotice("Worker " + id + " ещё запускается. Дождись handshake.");
                    } else if (workerState == VectorExtensionWorkerSession.State.STOPPING) {
                        showExtensionNotice("Worker " + id + " уже останавливается.");
                    } else if (workerState == VectorExtensionWorkerSession.State.READY
                            || workerState == VectorExtensionWorkerSession.State.HANDSHAKING
                            || workerState == VectorExtensionWorkerSession.State.STARTING) {
                        boolean stopping = VectorExtensionWorkerRuntime.stop(id);
                        showExtensionNotice(stopping ? "Запрошена остановка worker " + id + "."
                                : "Не удалось запросить остановку worker " + id + ".");
                    } else if (!"installed".equals(status)
                            || !VectorPermissionStore.isExtensionEnabled(id)) {
                        showExtensionNotice("Сначала одобри и включи расширение " + id + ".");
                    } else {
                        VectorExtensionWorkerRuntime.startAsync(id, result -> {
                            switch (result) {
                                case STARTED -> showExtensionNotice("Worker " + id
                                        + " запущен. Ожидается handshake; расширение ещё не готово.");
                                case ALREADY_RUNNING -> showExtensionNotice("Worker " + id + " уже запущен.");
                                case NOT_APPROVED_OR_DISABLED -> showExtensionNotice(
                                        "Запуск запрещён: расширение отключено, не одобрено или пакет повреждён.");
                                case LIMIT_REACHED -> showExtensionNotice(
                                        "Достигнут лимит одновременно работающих worker-процессов.");
                                case LAUNCH_FAILED -> showExtensionNotice(
                                        "Не удалось запустить worker " + id + ". Подробности — в журнале расширений.");
                            }
                        });
                        showExtensionNotice("Запрос запуска worker " + id + " отправлен.");
                    }
                    playUiSound();
                    return true;
                }
                if (!"pending_approval".equals(status)
                        && inside(mx, my, x + 340, controlsY, x + 485, controlsY + 25)) {
                    if (!id.equals(pendingDeleteExtensionId) || System.currentTimeMillis() >= pendingDeleteUntil) {
                        pendingDeleteExtensionId = id;
                        pendingDeleteUntil = System.currentTimeMillis() + 5000L;
                        showExtensionNotice("Нажми «ПОДТВЕРДИТЬ УДАЛЕНИЕ» ещё раз в течение 5 секунд. Будет создана резервная копия.");
                    } else {
                        boolean removed = VectorExtensionStore.uninstallExtension(id);
                        pendingDeleteExtensionId = null;
                        pendingDeleteUntil = 0L;
                        if (removed) {
                            selectedExtensionIndex = Math.max(0, Math.min(selectedExtensionIndex, ids.size() - 2));
                            extensionPermissionPage = 0;
                            extensionListPage = selectedExtensionIndex / 2;
                        }
                        showExtensionNotice(removed ? "Расширение " + id
                                + " удалено. Резервная копия сохранена в vector-data/backups/extensions."
                                : "Удаление " + id + " не завершено. Проверь журнал расширений.");
                    }
                    playUiSound();
                    return true;
                }
            }
            return true;
        }
        if (tab == Tab.ACCESS) {
            if (extensionAccessView) {
                if (inside(mx, my, x, y, x + 220, y + 25)) {
                    extensionAccessView = false;
                    playUiSound();
                    return true;
                }
                if (inside(mx, my, x + 230, y, x + 490, y + 25)) {
                    if (client != null) client.setScreen(new VectorPermissionProfileScreen(this));
                    playUiSound();
                    return true;
                }
                java.util.List<String> ids = VectorPermissionStore.getExtensionIds().stream()
                        .filter(VectorExtensionStore::isRegistered).toList();
                if (ids.isEmpty()) return true;
                int listPageCount = Math.max(1, (ids.size() + 1) / 2);
                extensionListPage = Math.max(0, Math.min(extensionListPage, listPageCount - 1));
                int listStart = extensionListPage * 2;
                if (listPageCount > 1 && inside(mx, my, x + 400, y + 68, x + 434, y + 92)) {
                    extensionListPage = Math.max(0, extensionListPage - 1);
                    selectedExtensionIndex = extensionListPage * 2;
                    extensionPermissionPage = 0;
                    playUiSound();
                    return true;
                }
                if (listPageCount > 1 && inside(mx, my, x + 440, y + 68, x + 474, y + 92)) {
                    extensionListPage = Math.min(listPageCount - 1, extensionListPage + 1);
                    selectedExtensionIndex = extensionListPage * 2;
                    extensionPermissionPage = 0;
                    playUiSound();
                    return true;
                }
                for (int i = listStart; i < Math.min(listStart + 2, ids.size()); i++) {
                    int rowY = y + 68 + (i - listStart) * 28;
                    if (inside(mx, my, x, rowY, x + 390, rowY + 24)) {
                        selectedExtensionIndex = i;
                        extensionListPage = i / 2;
                        extensionPermissionPage = 0;
                        playUiSound();
                        return true;
                    }
                }
                selectedExtensionIndex = Math.max(0, Math.min(selectedExtensionIndex, ids.size() - 1));
                String id = ids.get(selectedExtensionIndex);
                java.util.Map<String, Boolean> permissions = VectorPermissionStore.getExtensionPermissions(id);
                java.util.List<java.util.Map.Entry<String, Boolean>> entries = new java.util.ArrayList<>(permissions.entrySet());
                int pageCount = Math.max(1, (entries.size() + 1) / 2);
                extensionPermissionPage = Math.max(0, Math.min(extensionPermissionPage, pageCount - 1));
                if (pageCount > 1 && inside(mx, my, x + 420, y + 238, x + 454, y + 260)) {
                    extensionPermissionPage = Math.max(0, extensionPermissionPage - 1);
                    playUiSound();
                    return true;
                }
                if (pageCount > 1 && inside(mx, my, x + 460, y + 238, x + 494, y + 260)) {
                    extensionPermissionPage = Math.min(pageCount - 1, extensionPermissionPage + 1);
                    playUiSound();
                    return true;
                }
                if (VectorPermissionStore.isExtensionEnabled(id)
                        && "installed".equals(VectorExtensionStore.getStatus(id))) {
                    int start = extensionPermissionPage * 2;
                    for (int i = start; i < Math.min(start + 2, entries.size()); i++) {
                        int px = x + (i - start) * 260;
                        if (inside(mx, my, px, y + 170, px + 250, y + 198)) {
                            var permission = entries.get(i);
                            boolean saved = VectorPermissionStore.setExtensionPermissionEnabled(
                                    id, permission.getKey(), !permission.getValue());
                            showExtensionNotice(saved ? "Разрешение " + permission.getKey()
                                    + (permission.getValue() ? " отключено." : " включено.")
                                    : "Не удалось сохранить разрешение " + permission.getKey() + ".");
                            playUiSound();
                            return true;
                        }
                    }
                } else if (inside(mx, my, x, y + 170, x + 510, y + 205)) {
                    showExtensionNotice("Сначала одобри и включи расширение во вкладке МОДУЛИ.");
                    playUiSound();
                    return true;
                }
                return true;
            }
            int boxY = y + 38;
            if (inside(mx, my, x, boxY, x + 520, boxY + 96)) {
                promptFocused = true;
                keyFocused = modelFocused = groqKeyFocused = geminiKeyFocused = false;
                return true;
            }
            if (inside(mx, my, x, boxY + 102, x + 170, boxY + 128)) {
                VectorConfig.customPrompt = promptDraft;
                VectorConfig.save();
                promptFocused = false;
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 182, boxY + 102, x + 332, boxY + 128)) {
                promptDraft = "";
                VectorConfig.customPrompt = "";
                VectorConfig.save();
                promptFocused = true;
                return true;
            }
            if (inside(mx,my,x,boxY+153,x+250,boxY+180))
                VectorPermissionStore.setBuiltInEnabled("inventory", !VectorPermissionStore.isBuiltInEnabled("inventory"));
            else if (inside(mx,my,x+266,boxY+153,x+516,boxY+180))
                VectorPermissionStore.setBuiltInEnabled("drop", !VectorPermissionStore.isBuiltInEnabled("drop"));
            else if (inside(mx,my,x,boxY+183,x+250,boxY+210))
                VectorPermissionStore.setBuiltInEnabled("settings", !VectorPermissionStore.isBuiltInEnabled("settings"));
            else if (inside(mx,my,x+266,boxY+183,x+516,boxY+210))
                VectorPermissionStore.setBuiltInEnabled("menu_commands", !VectorPermissionStore.isBuiltInEnabled("menu_commands"));
            else if (inside(mx,my,x,boxY+213,x+250,boxY+240))
                VectorPermissionStore.setBuiltInEnabled("chat_send", !VectorPermissionStore.isBuiltInEnabled("chat_send"));
            else if (inside(mx, my, x, boxY + 246, x + 516, boxY + 272)) {
                extensionAccessView = true;
                promptFocused = false;
                playUiSound();
                return true;
            } else { promptFocused = false; return true; }
            VectorConfig.save(); playUiSound(); return true;
        }
        if (tab == Tab.VOICE) {
            int rightX = x + 272;
            if (inside(mx, my, x, y + 76, x + 260, y + 104)) {
                VectorConfig.voiceEnabled = !VectorConfig.voiceEnabled;
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 112, x + 124, y + 140)) { bindingAction = "ptt"; return true; }
            if (inside(mx, my, x + 136, y + 112, x + 260, y + 140)) { bindingAction = "menu"; return true; }
            if (inside(mx, my, x, y + 198, x + 260, y + 224)) {
                VectorConfig.voiceGender = "female".equalsIgnoreCase(VectorConfig.voiceGender) ? "male" : "female";
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 231, x + 260, y + 257)) {
                VectorConfig.setVoiceAddressStyle("english".equalsIgnoreCase(VectorConfig.voiceAddressStyle)
                        ? "russian" : "english");
                playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 46, rightX + 255, y + 74)) {
                VectorConfig.ttsVoice = "ru_RU-irina-medium".equals(VectorConfig.ttsVoice)
                        ? "ru_RU-dmitri-medium" : "ru_RU-irina-medium";
                VectorConfig.save(); VoiceOutput.install(); playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 82, rightX + 255, y + 110)) {
                VoiceOutput.install(); playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 118, rightX + 255, y + 146)) {
                VectorConfig.ttsEnabled = !VectorConfig.ttsEnabled;
                if (!VectorConfig.ttsEnabled) VoiceOutput.stop();
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 154, rightX + 255, y + 182)) {
                if (!VectorConfig.ttsEnabled) {
                    VectorConfig.ttsEnabled = true;
                    VectorConfig.save();
                }
                VoiceOutput.speakPreview("Здравствуйте. Я VECTOR. Локальная озвучка Piper работает.", VectorConfig.ttsVoice);
                playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 194, rightX + 255, y + 220)) {
                sliderTarget = "tts"; setSliderValue(mx); VectorConfig.save(); return true;
            }
            return super.mouseClicked(mx, my, button);
        }
        if (tab == Tab.AI) {
            if (VectorConfig.aiProvider.equals("local") && inside(mx, my, x, y + 286, x + 330, y + 313)) {
                if (!LocalQwenInstaller.isRunning()) LocalQwenInstaller.startInstall();
                playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 130, x + 330, y + 155)) { groqKeyFocused=true; geminiKeyFocused=keyFocused=modelFocused=false; return true; }
            if (inside(mx, my, x, y + 177, x + 330, y + 202)) { geminiKeyFocused=true; groqKeyFocused=keyFocused=modelFocused=false; return true; }
            if (inside(mx, my, x, y + 80, x + 330, y + 105)) { modelFocused=true; keyFocused=groqKeyFocused=geminiKeyFocused=false; return true; }
            if (inside(mx, my, x, y + 27, x + 330, y + 54)) {
                VectorConfig.aiProvider = VectorConfig.aiProvider.equals("groq") ? "gemini" : (VectorConfig.aiProvider.equals("gemini") ? "local" : "groq");
                modelDraft = VectorConfig.aiProvider.equals("gemini") ? VectorConfig.geminiModel : (VectorConfig.aiProvider.equals("local") ? VectorConfig.localModelFile : VectorConfig.groqModel);
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 215, x + 158, y + 242)) {
                String model = modelDraft.trim().isEmpty() ? (VectorConfig.aiProvider.equals("gemini") ? "gemini-2.5-flash" : (VectorConfig.aiProvider.equals("local") ? "Qwen3-4B-Q4_K_M.gguf" : "openai/gpt-oss-120b")) : modelDraft.trim();
                if (VectorConfig.aiProvider.equals("gemini")) VectorConfig.geminiModel=model;
                else if (VectorConfig.aiProvider.equals("local")) { VectorConfig.localModelFile=java.nio.file.Path.of(model).getFileName().toString(); }
                else VectorConfig.groqModel=model;
                if (!groqKeyDraft.isBlank()) VectorConfig.groqApiKey=groqKeyDraft.trim();
                if (!geminiKeyDraft.isBlank()) VectorConfig.geminiApiKey=geminiKeyDraft.trim();
                VectorConfig.aiModel=model;
                if (!VectorConfig.aiProvider.equals("local") && (!VectorConfig.groqApiKey.isBlank() || !VectorConfig.geminiApiKey.isBlank())) VectorConfig.aiEnabled=true;
                VectorConfig.save(); groqKeyDraft=geminiKeyDraft=""; keyFocused=groqKeyFocused=geminiKeyFocused=modelFocused=false; playUiSound(); return true;
            }
            if (inside(mx, my, x + 170, y + 215, x + 330, y + 242)) {
                if (VectorConfig.aiProvider.equals("local") && !LocalQwenInstaller.isInstalled()) return true;
                VectorConfig.aiEnabled=!VectorConfig.aiEnabled;
                if (VectorConfig.aiProvider.equals("local")) VectorConfig.localAiEnabled=VectorConfig.aiEnabled;
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 252, x + 330, y + 277)) { VectorConfig.aiAutoFallback=!VectorConfig.aiAutoFallback; VectorConfig.save(); playUiSound(); return true; }
            if (!"local".equalsIgnoreCase(VectorConfig.aiProvider)
                    && inside(mx, my, x, y + 286, x + 330, y + 313)) {
                VectorConfig.shareConversationContext = !VectorConfig.shareConversationContext;
                VectorConfig.save(); playUiSound(); return true;
            }
            return true;
        }
        if (tab == Tab.SETTINGS) {
            if (inside(mx,my,x,y+22,x+94,y+48)) { colorTarget="background"; loadPickerColor(); return true; }
            if (inside(mx,my,x+101,y+22,x+195,y+48)) { colorTarget="accent"; loadPickerColor(); return true; }
            if (inside(mx,my,x+202,y+22,x+300,y+48)) { colorTarget="outline"; loadPickerColor(); return true; }
            if (inside(mx,my,x,y+59,x+240,y+203)) { sliderTarget="color"; updatePicker(mx,my,false); return true; }
            if (inside(mx,my,x,y+214,x+240,y+226)) { sliderTarget="hue"; updatePicker(mx,my,true); return true; }
            int controlsX = x + 315;
            if (inside(mx,my,controlsX,y+8,controlsX+190,y+35)) { sliderTarget="opacity"; setSliderValue(mx); VectorConfig.save(); return true; }
            if (inside(mx,my,controlsX,y+43,controlsX+190,y+70)) { sliderTarget="uiscale"; sliderDragUiScale=uiScale; setSliderValue(mx); return true; }
            if (inside(mx,my,controlsX,y+78,controlsX+190,y+105)) { sliderTarget="textscale"; setSliderValue(mx); VectorConfig.save(); return true; }
            if (inside(mx,my,controlsX,y+111,controlsX+190,y+138)) {
                VectorConfig.uiTextBold = !VectorConfig.uiTextBold;
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx,my,controlsX,y+220,controlsX+190,y+247)) { sliderTarget="phonescale"; setSliderValue(mx); VectorConfig.save(); return true; }
            return super.mouseClicked(mx,my,button);
        }
        if (tab == Tab.SOUNDS) {
            if (inside(mx,my,x,y+12,x+145,y+42)) VectorConfig.uiSounds=!VectorConfig.uiSounds;
            else if (inside(mx,my,x+155,y+12,x+300,y+42)) VectorConfig.voiceSounds=!VectorConfig.voiceSounds;
            else if (inside(mx,my,x,y+73,x+240,y+103)) VectorConfig.clickSound=nextSound(VectorConfig.clickSound);
            else if (inside(mx,my,x+250,y+73,x+300,y+103)) { playPreviewClickSound(); return true; }
            else if (inside(mx,my,x,y+114,x+240,y+144)) { VectorConfig.voiceStartSound=nextResponseSound(VectorConfig.voiceStartSound); playPreviewStartSound(); }
            else if (inside(mx,my,x+250,y+114,x+300,y+144)) { playPreviewStartSound(); return true; }
            else if (inside(mx,my,x,y+155,x+240,y+185)) { VectorConfig.responseSound=nextResponseSound(VectorConfig.responseSound); playPreviewSound(); }
            else if (inside(mx,my,x+250,y+155,x+300,y+185)) { playPreviewSound(); return true; }
            else if (inside(mx,my,x,y+205,x+300,y+227)) { sliderTarget="sound"; setSliderValue(mx); VectorConfig.save(); return true; }
            else return super.mouseClicked(mx,my,button);
            VectorConfig.save(); playUiSound(); return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private int nextColor(int current) {
        int[] colors = {0x182535,0x151A2C,0x202B32,0x2A2034,0x172C2B};
        return cycle(colors,current);
    }
    private int nextAccent(int current) {
        int[] colors = {0x55D8FF,0xA78BFA,0x70E1B2,0xFFB86B,0xFF7EA8};
        return cycle(colors,current);
    }
    private int cycle(int[] colors,int current) {
        for(int i=0;i<colors.length;i++) if(colors[i]==current) return colors[(i+1)%colors.length];
        return colors[0];
    }
    private String nextSound(String current) { return nextSoundOption(current); }
    private String nextResponseSound(String current) { return nextSoundOption(current); }
    private String nextSoundOption(String current) {
        String[] sounds = {"soft", "ping", "glass", "pulse", "sonar", "bloom", "ripple",
                "bell", "chime", "harp", "xylophone", "flute", "bit", "cowbell",
                "guitar", "iron_xylophone", "banjo"};
        for (int i = 0; i < sounds.length; i++) if (sounds[i].equals(current)) return sounds[(i + 1) % sounds.length];
        return sounds[0];
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        float uiScale = Float.isFinite(sliderDragUiScale) ? sliderDragUiScale
                : fitUiScale(VectorConfig.uiScale, width, height);
        mouseX = (mouseX - width / 2.0f) / uiScale + width / 2.0f;
        mouseY = (mouseY - height / 2.0f) / uiScale + height / 2.0f;
        if (button == 0 && sliderTarget != null) {
            int contentX = panelX + 198;
            int contentY = panelY + 66 + 29;
            float contentFade = ease(Math.min(1f, (System.currentTimeMillis() - tabChangedAt) / 180f));
            double contentOffsetY = (1f - contentFade) * 5f;
            mouseX = contentX + (mouseX - contentX) / 1.025;
            mouseY = contentY + (mouseY - contentY - contentOffsetY) / 1.025;
            if ("color".equals(sliderTarget)) updatePicker(mouseX, mouseY, false);
            else if ("hue".equals(sliderTarget)) updatePicker(mouseX, mouseY, true);
            else setSliderValue(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && sliderTarget != null) {
            sliderTarget = null;
            sliderDragUiScale = Float.NaN;
            VectorConfig.save();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override public boolean charTyped(char chr, int modifiers) {
        if (tab == Tab.ACCESS && promptFocused && !Character.isISOControl(chr) && promptDraft.length() < 4000) {
            promptDraft += chr;
            return true;
        }
        if (tab == Tab.VOICE && ttsKeyFocused && !Character.isISOControl(chr)) {
            if (keyDraft.length() < 256) keyDraft += chr;
            return true;
        }
        if (tab == Tab.AI && (groqKeyFocused || geminiKeyFocused || modelFocused) && !Character.isISOControl(chr)) {
            if (groqKeyFocused && groqKeyDraft.length() < 256) groqKeyDraft += chr;
            if (geminiKeyFocused && geminiKeyDraft.length() < 256) geminiKeyDraft += chr;
            if (modelFocused && modelDraft.length() < 100) modelDraft += chr;
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (tab == Tab.ACCESS && promptFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { promptFocused = false; return true; }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_V && client != null) {
                String clip = client.keyboard.getClipboard();
                if (clip != null) { int left = 4000 - promptDraft.length(); if (left > 0) promptDraft += clip.substring(0, Math.min(left, clip.length())); }
                return true;
            }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_A) { promptDraft = ""; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) { if (!promptDraft.isEmpty()) promptDraft = promptDraft.substring(0, promptDraft.length() - 1); return true; }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) { promptDraft += "\n"; return true; }
        }
        if (tab == Tab.VOICE && ttsKeyFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { ttsKeyFocused=false; return true; }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_V && client != null) {
                String clip=client.keyboard.getClipboard();
                if (clip!=null) { String clean=clip.replaceAll("[\\r\\n\\t]", "").trim(); int left=256-keyDraft.length(); if(left>0) keyDraft+=clean.substring(0,Math.min(clean.length(),left)); }
                return true;
            }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_A) { keyDraft=""; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) { if(!keyDraft.isEmpty()) keyDraft=keyDraft.substring(0,keyDraft.length()-1); return true; }
            if (keyCode == GLFW.GLFW_KEY_ENTER) { ttsKeyFocused=false; return true; }
        }
        if (bindingAction != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { bindingAction = null; return true; }
            if (bindingAction.equals("ptt")) VectorClient.rebindPushToTalk(keyCode);
            else VectorClient.rebindMenu(keyCode);
            bindingAction = null; playUiSound(); return true;
        }
        if (tab == Tab.AI && (groqKeyFocused || geminiKeyFocused || modelFocused)) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { groqKeyFocused=geminiKeyFocused=modelFocused=false; return true; }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_V && client != null) {
                String clip=client.keyboard.getClipboard();
                if (clip!=null) {
                    String clean=clip.replaceAll("[\\r\\n\\t]", "");
                    if (groqKeyFocused) { int left=256-groqKeyDraft.length(); if(left>0) groqKeyDraft+=clean.substring(0,Math.min(left,clean.length())); }
                    if (geminiKeyFocused) { int left=256-geminiKeyDraft.length(); if(left>0) geminiKeyDraft+=clean.substring(0,Math.min(left,clean.length())); }
                    if (modelFocused) { int left=100-modelDraft.length(); if(left>0) modelDraft+=clean.substring(0,Math.min(left,clean.length())); }
                }
                return true;
            }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_A) { if(groqKeyFocused)groqKeyDraft=""; if(geminiKeyFocused)geminiKeyDraft=""; if(modelFocused)modelDraft=""; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) { if(groqKeyFocused&&!groqKeyDraft.isEmpty())groqKeyDraft=groqKeyDraft.substring(0,groqKeyDraft.length()-1); if(geminiKeyFocused&&!geminiKeyDraft.isEmpty())geminiKeyDraft=geminiKeyDraft.substring(0,geminiKeyDraft.length()-1); if(modelFocused&&!modelDraft.isEmpty())modelDraft=modelDraft.substring(0,modelDraft.length()-1); return true; }
            if (keyCode == GLFW.GLFW_KEY_ENTER) { groqKeyFocused=geminiKeyFocused=modelFocused=false; return true; }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private String keyName(int code) {
        String name = GLFW.glfwGetKeyName(code, 0);
        return name == null ? "KEY " + code : name.toUpperCase(java.util.Locale.ROOT);
    }

    private boolean inside(double mx,double my,int l,int t,int r,int b) { return mx>=l && mx<=r && my>=t && my<=b; }
}
