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
    private enum Tab { OVERVIEW, VOICE, AI, MODULES, SETTINGS, SOUNDS, ACCESS, QWEN }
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
    private final float[] tabHover = new float[8];
    private boolean promptFocused;
    private String promptDraft = VectorConfig.customPrompt == null ? "" : VectorConfig.customPrompt;
    private String bindingAction;
    private String sliderTarget;
    private String colorTarget = "background";
    private float pickerHue, pickerSaturation = 0.65f, pickerBrightness = 0.75f;
    private double pointerX, pointerY, lastClickX, lastClickY;
    private long lastClickAt;

    public VectorScreen() {
        super(Text.literal("V.E.C.T.O.R."));
        modelDraft = "gemini".equalsIgnoreCase(VectorConfig.aiProvider) ? VectorConfig.geminiModel : ("local".equalsIgnoreCase(VectorConfig.aiProvider) ? VectorConfig.localModelFile : VectorConfig.groqModel);
        loadPickerColor();
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        float uiScale = Math.max(0.55f, Math.min(1.0f, VectorConfig.uiScale));
        mouseX = Math.round((mouseX - width / 2.0f) / uiScale + width / 2.0f);
        mouseY = Math.round((mouseY - height / 2.0f) / uiScale + height / 2.0f);
        pointerX = mouseX;
        pointerY = mouseY;
        panelWidth = Math.min(760, width - 24);
        panelHeight = Math.min(440, height - 24);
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
        c.drawText(textRenderer, Text.literal("V.E.C.T.O.R."), panelX + 20, panelY + 15, 0xFFFFFFFF, true);
        c.drawText(textRenderer, Text.literal("PERSONAL AI INTERFACE  /  MINECRAFT CLIENT"), panelX + 20, panelY + 29, 0xFFB7CFDF, false);
        c.getMatrices().pop();
        drawIsland(c, mouseX, mouseY, accent);

        int sidebarWidth = 176;
        drawRounded(c, panelX + 9, panelY + 54, sidebarWidth - 18, panelHeight - 68, 13, 0x66304050);
        c.fill(panelX + sidebarWidth, panelY + 58, panelX + sidebarWidth + 1, panelY + panelHeight - 18, outline);
        String[] labels = {"ОБЗОР", "ГОЛОС", "ИИ", "МОДУЛИ", "ПЕРСОНАЛИЗАЦИЯ", "ЗВУКИ", "ДОСТУП", "QWEN"};
        int tabStep = Math.max(34, Math.min(43, (panelHeight - 103) / 7));
        for (int i = 0; i < Tab.values().length; i++) {
            int ty = panelY + 69 + i * tabStep;
            boolean selected = tab == Tab.values()[i];
            boolean hover = inside(mouseX, mouseY, panelX + 17, ty - 7, panelX + sidebarWidth - 16, ty + 22);
            tabHover[i] = MathHelper.clamp(tabHover[i] + (hover ? 0.18f : -0.18f), 0f, 1f);
            float scale = 1.0f + 0.025f * ease(tabHover[i]);
            float centerX = panelX + 85f, centerY = ty + 7f;
            c.getMatrices().push();
            c.getMatrices().translate(centerX, centerY, 0);
            c.getMatrices().scale(scale * 1.08f, scale * 1.08f, 1f);
            c.getMatrices().translate(-centerX, -centerY, 0);
            int itemX = panelX + 18, itemY = ty - 8, itemW = sidebarWidth - 34;
            int fill = selected ? 0xDD294C62 : hover ? 0x99506F83 : 0x333C5364;
            drawRounded(c, itemX, itemY, itemW, 33, 11, selected ? 0xFF527D94 : 0x66566F80);
            drawRounded(c, itemX + 1, itemY + 1, itemW - 2, 31, 10, fill);
            if (selected) {
                drawRounded(c, itemX + 2, itemY + 2, itemW - 4, 29, 9, 0xFF3D7894);
                drawRounded(c, itemX + 3, itemY + 3, itemW - 6, 27, 8, fill);
            }
            String index = "0" + (i + 1);
            c.drawText(textRenderer, Text.literal(index), panelX + 25, ty + 3,
                    selected ? accent : 0xFF7892A4, false);
            c.drawText(textRenderer, Text.literal(labels[i]), panelX + 48, ty + 3,
                    selected || hover ? 0xFFFFFFFF : 0xFFC5D6E2, false);
            c.getMatrices().pop();
        }

        int x = panelX + sidebarWidth + 22;
        int y = panelY + 66;
        c.getMatrices().push();
        c.getMatrices().translate(x, y + 9, 0);
        c.getMatrices().scale(1.10f, 1.10f, 1f);
        c.getMatrices().translate(-x, -(y + 9), 0);
        c.drawText(textRenderer, Text.literal(tabTitle()), x, y, 0xFFFFFFFF, true);
        c.drawText(textRenderer, Text.literal("VECTOR CONTROL PANEL  /  MODULE " + String.format(java.util.Locale.ROOT, "%02d", tab.ordinal() + 1)),
                x + 1, y + 12, 0xFF829BAC, false);
        c.getMatrices().pop();
        c.fill(x, y + 25, panelX + panelWidth - 20, y + 26, outline);

        float tabFade = ease(Math.min(1f, (System.currentTimeMillis() - tabChangedAt) / 180f));
        double contentOffsetY = (1f - tabFade) * 5f;
        // Keep hover coordinates aligned with the slightly enlarged content controls.
        pointerX = x + (mouseX - x) / 1.025;
        pointerY = y + (mouseY - y - contentOffsetY) / 1.025;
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
        }
        c.getMatrices().pop();
        c.drawText(textRenderer, Text.literal(keyName(VectorConfig.menuKey) + "  /  ЗАКРЫТЬ"), panelX + panelWidth - 100, panelY + panelHeight - 24, 0xFF91A9B8, false);
        c.getMatrices().pop();
        super.render(c, mouseX, mouseY, delta);
    }

    private void drawIsland(DrawContext c, int mx, int my, int accent) {
        int w = 188, h = 27;
        int x = panelX + (panelWidth - w) / 2, y = panelY + 8;
        boolean hover = inside(mx, my, x, y, x + w, y + h);
        drawRounded(c, x, y, w, h, 14, 0xFF070C12);
        c.drawText(textRenderer, Text.literal("●  VECTOR  /  " + (VectorConfig.aiEnabled ? "ONLINE" : "STANDBY")),
                x + 12, y + 9, hover ? 0xFFFFFFFF : 0xFFBBD3E2, false);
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
        c.drawText(textRenderer, Text.literal("ПРОМПТ И РАЗРЕШЕНИЯ"), x, y, 0xFF8BE0FF, false);
        c.drawText(textRenderer, Text.literal("Задай характер VECTOR и отдельно выбери, что ему разрешено делать."), x, y + 17, 0xFFB8CCD9, false);
        int boxY = y + 38;
        drawRounded(c, x, boxY, 520, 112, 10, 0xAA0A151F);
        drawRounded(c, x + 1, boxY + 1, 518, 110, 9, promptFocused ? 0xFF365F75 : 0xFF263D4D);
        drawRounded(c, x + 2, boxY + 2, 516, 108, 8, 0xF20B1721);
        String[] lines = promptDraft.split("\\n", -1);
        int lineY = boxY + 8;
        int start = Math.max(0, lines.length - 8);
        for (int i = start; i < lines.length && lineY < boxY + 101; i++) {
            for (var wrapped : textRenderer.wrapLines(Text.literal(lines[i]), 496)) {
                if (lineY >= boxY + 101) break;
                c.drawText(textRenderer, wrapped, x + 12, lineY, 0xFFE6F1F7, false);
                lineY += 10;
            }
        }
        drawButton(c, x, boxY + 120, 170, 26,
                VectorClient.isPromptRecording() ? "ОСТАНОВИТЬ ЗАПИСЬ" : "МИКРОФОН · ДИКТОВКА", accent);
        drawButton(c, x + 182, boxY + 120, 150, 26, "СОХРАНИТЬ ПРОМПТ", accent);
        drawButton(c, x + 344, boxY + 120, 150, 26, "ОЧИСТИТЬ", accent);
        c.drawText(textRenderer, Text.literal("РАЗРЕШЕНИЯ · Нажми на переключатель, чтобы изменить доступ"), x, boxY + 158, 0xFF8BE0FF, false);
        drawButton(c, x, boxY + 178, 250, 27, "ИНВЕНТАРЬ: " + (VectorConfig.permissionInventory ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x + 266, boxY + 178, 250, 27, "ВЫБРАСЫВАНИЕ: " + (VectorConfig.permissionDrop ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, boxY + 211, 250, 27, "НАСТРОЙКИ ИГРЫ: " + (VectorConfig.permissionSettings ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x + 266, boxY + 211, 250, 27, "МЕНЮ СЕРВЕРА: " + (VectorConfig.permissionMenuCommands ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, boxY + 244, 250, 27, "ОТПРАВКА В ЧАТ: " + (VectorConfig.permissionChatSend ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, boxY + 280, 340, 26, "УПРАВЛЕНИЕ ДОСТУПОМ РАСШИРЕНИЙ  →", accent);
        c.drawText(textRenderer, Text.literal("Отдельные разрешения модулей настраиваются здесь."), x + 350, boxY + 289, 0xFF91A9B8, false);
    }

    private void renderExtensionAccess(DrawContext c, int x, int y, int accent) {
        drawButton(c, x, y, 220, 25, "← ОСНОВНЫЕ РАЗРЕШЕНИЯ", accent);
        c.drawText(textRenderer, Text.literal("ДОСТУП РАСШИРЕНИЙ"), x, y + 38, 0xFF8BE0FF, false);
        c.drawText(textRenderer, Text.literal("Каждое разрешение выключено по умолчанию и применяется сразу после сохранения."),
                x, y + 52, 0xFFB8CCD9, false);

        java.util.List<String> ids = VectorPermissionStore.getExtensionIds().stream()
                .filter(VectorExtensionStore::isRegistered).toList();
        if (ids.isEmpty()) {
            c.drawText(textRenderer, Text.literal("Нет установленных расширений. Создай модуль во вкладке МОДУЛИ."),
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
        c.drawText(textRenderer, Text.literal("РАЗРЕШЕНИЯ · " + VectorExtensionStore.getDisplayName(selectedId)),
                x, y + 132, 0xFF8BE0FF, false);
        boolean extensionActive = VectorPermissionStore.isExtensionEnabled(selectedId)
                && "installed".equals(VectorExtensionStore.getStatus(selectedId));
        if (!extensionActive) {
            c.drawText(textRenderer, Text.literal("Сначала одобри и включи расширение во вкладке МОДУЛИ."),
                    x, y + 151, 0xFFFFC58B, false);
        }

        c.drawText(textRenderer, Text.literal("Разрешения настраиваются во вкладке ДОСТУП."),
                x, controlsY + 36, 0xFF91A9B8, false);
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
        c.drawText(textRenderer, Text.literal(hex), x + 251, y + 120, 0xFFFFFFFF, false);
        drawSlider(c, x, y + 246, 300, "ПРОЗРАЧНОСТЬ ПАНЕЛИ",
                (95 - VectorConfig.backgroundOpacity) / 80.0f);
        drawSlider(c, x, y + 282, 300, "МАСШТАБ МЕНЮ", (VectorConfig.uiScale - 0.55f) / 0.45f);
        c.drawText(textRenderer, Text.literal("Размер применяется сразу и сохраняется"), x, y + 310, 0xFF91A9B8, false);
    }

    private void drawColorField(DrawContext c, int x, int y, int w, int h) {
        int cols = 30, rows = 18;
        int cellW = w / cols, cellH = h / rows;
        for (int row = 0; row < rows; row++) {
            float brightness = 1f - row / (float)(rows - 1);
            for (int col = 0; col < cols; col++) {
                float saturation = col / (float)(cols - 1);
                int color = java.awt.Color.HSBtoRGB(pickerHue, saturation, brightness);
                c.fill(x + col * cellW, y + row * cellH,
                        x + (col + 1) * cellW, y + (row + 1) * cellH, 0xFF000000 | color);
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
        VectorConfig.save();
    }

    private void renderSounds(DrawContext c, int x, int y, int accent) {
        drawButton(c, x, y + 12, 145, 30, "ЗВУКИ UI: " + (VectorConfig.uiSounds ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x + 155, y + 12, 145, 30, "ГОЛОСОВЫЕ: " + (VectorConfig.voiceSounds ? "ВКЛ" : "ВЫКЛ"), accent);
        c.drawText(textRenderer, Text.literal("ИНТЕРФЕЙСНЫЕ ЗВУКИ"), x, y + 57, 0xFFD0DFE9, false);
        drawButton(c, x, y + 73, 240, 30, "КЛИК  ·  " + VectorConfig.clickSound.toUpperCase(), accent);
        drawSpeakerButton(c, x + 250, y + 73, accent);
        drawButton(c, x, y + 114, 240, 30, "ЗАПИСЬ  ·  " + VectorConfig.voiceStartSound.toUpperCase(), accent);
        drawSpeakerButton(c, x + 250, y + 114, accent);
        drawButton(c, x, y + 155, 240, 30, "ОТВЕТ  ·  " + VectorConfig.responseSound.toUpperCase(), accent);
        drawSpeakerButton(c, x + 250, y + 155, accent);
        drawSlider(c, x, y + 205, 300, "ГРОМКОСТЬ ИНТЕРФЕЙСА", VectorConfig.soundVolume);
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
        c.drawText(textRenderer, Text.literal(name), panelX + 197, moduleY + 10, 0xFFFFFFFF, false);
        int w = textRenderer.getWidth(state);
        c.drawText(textRenderer, Text.literal(state), panelX + panelWidth - 30 - w, moduleY + 10,
                ready ? 0xFF8BF0BD : 0xFFE2C58A, false);
        moduleY += 38;
    }

    private void drawColumnLine(DrawContext c, String label, String value, int x, int columnWidth, int y) {
        c.drawText(textRenderer, Text.literal(label), x, y, 0xFFD0DFE9, false);
        int valueWidth = textRenderer.getWidth(value);
        c.drawText(textRenderer, Text.literal(value), x + columnWidth - valueWidth, y, 0xFF8BE0FF, false);
    }

    private void drawLine(DrawContext c, String label, String value, int x, int y) {
        c.drawText(textRenderer, Text.literal(label), x, y, 0xFFD0DFE9, false);
        int w = textRenderer.getWidth(value);
        c.drawText(textRenderer, Text.literal(value), panelX + panelWidth - 28 - w, y, 0xFF8BE0FF, false);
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

    private void drawButton(DrawContext c, int x, int y, int w, int h, String label, int accent) {
        boolean hover = inside(pointerX, pointerY, x, y, x + w, y + h);
        float scale = hover ? 1.018f : 1.0f;
        c.getMatrices().push();
        c.getMatrices().translate(x + w / 2.0, y + h / 2.0, 0);
        c.getMatrices().scale(scale, scale, 1f);
        c.getMatrices().translate(-(x + w / 2.0), -(y + h / 2.0), 0);
        int edge = hover ? 0xFF82DFFF : 0x885B8298;
        int face = hover ? 0xEE42647B : 0xCC263D50;
        drawRounded(c, x, y + 1, w, h - 1, Math.min(15, h / 2), 0x66000000);
        drawRounded(c, x, y, w, h, Math.min(15, h / 2), edge);
        drawRounded(c, x + 1, y + 1, w - 2, h - 2, Math.min(14, (h - 2) / 2), face);
        drawRounded(c, x + 8, y + 3, Math.max(12, w - 16), 1, 1, hover ? 0xAAE5FAFF : 0x557DEBFF);
        if (hover) {
            drawRounded(c, x + 3, y + 4, 2, h - 8, 1, 0xFF7DEBFF);
            drawRounded(c, x + w - 5, y + 4, 2, h - 8, 1, 0x667DEBFF);
        }
        if (System.currentTimeMillis() - lastClickAt < 150 && inside(lastClickX, lastClickY, x, y, x + w, y + h)) {
            drawRounded(c, x, y, w, h, Math.min(15, h / 2), 0x55FFFFFF);
        }
        int labelWidth = textRenderer.getWidth(label);
        c.drawText(textRenderer, Text.literal(label), x + Math.max(8, (w - labelWidth) / 2),
                y + (h - 8) / 2, hover ? 0xFFFFFFFF : 0xFFE5F0F6, false);
        c.getMatrices().pop();
    }

    private void drawSlider(DrawContext c, int x, int y, int width, String label, float value) {
        float clamped = Math.max(0f, Math.min(1f, value));
        c.drawText(textRenderer, Text.literal(label), x, y, 0xFFD0DFE9, false);
        String percent = Math.round(clamped * 100f) + "%";
        c.drawText(textRenderer, Text.literal(percent), x + width - textRenderer.getWidth(percent), y, 0xFF8BE0FF, false);
        int trackY = y + 14;
        drawRounded(c, x, trackY, width, 6, 3, 0xFF263B4A);
        drawRounded(c, x, trackY, Math.max(6, Math.round(width * clamped)), 6, 3, 0xFF55D8FF);
        int knobX = x + Math.round((width - 8) * clamped);
        drawRounded(c, knobX, trackY - 3, 8, 12, 4, 0xFFFFFFFF);
    }

    private void setSliderValue(double mouseX) {
        int x = "tts".equals(sliderTarget) ? panelX + 470 : panelX + 176;
        int width = "tts".equals(sliderTarget) ? 255 : 300;
        float value = (float)Math.max(0.0, Math.min(1.0, (mouseX - x) / (double)width));
        if ("sound".equals(sliderTarget)) VectorConfig.soundVolume = value;
        else if ("opacity".equals(sliderTarget)) VectorConfig.backgroundOpacity = 95 - Math.round(value * 80f);
        else if ("tts".equals(sliderTarget)) VectorConfig.ttsVolume = value;
        else if ("uiscale".equals(sliderTarget)) VectorConfig.uiScale = 0.55f + value * 0.45f;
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
        c.drawText(textRenderer, Text.literal(value), x + 9, y + 9, 0xFFFFFFFF, false);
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
        };
    }
    private static float ease(float v) { return v * v * (3f - 2f * v); }

    private Identifier soundEvent(String name) {
        return Identifier.of("minecraft", switch (name) {
            case "ping" -> "entity.experience_orb.pickup";
            case "glass" -> "block.amethyst_block.hit";
            case "pulse" -> "block.beacon.activate";
            case "sonar" -> "block.note_block.pling";
            case "bloom" -> "block.conduit.activate";
            case "ripple" -> "block.respawn_anchor.charge";
            default -> "block.note_block.hat";
        });
    }

    private float soundPitch(String name) {
        return switch (name) {
            case "glass" -> 1.12f;
            case "pulse" -> 0.82f;
            case "sonar" -> 1.28f;
            case "bloom" -> 0.94f;
            case "ripple" -> 0.72f;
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
        float uiScale = Math.max(0.55f, Math.min(1.0f, VectorConfig.uiScale));
        mx = (mx - width / 2.0f) / uiScale + width / 2.0f;
        my = (my - height / 2.0f) / uiScale + height / 2.0f;
        if (button != 0) return super.mouseClicked(mx, my, button);
        lastClickX = mx; lastClickY = my; lastClickAt = System.currentTimeMillis();
        int tabStep = Math.max(34, Math.min(43, (panelHeight - 103) / 7));
        for (int i = 0; i < Tab.values().length; i++) {
            int ty = panelY + 69 + i * tabStep;
            if (inside(mx, my, panelX + 17, ty - 7, panelX + 178, ty + 22)) {
                if (tab != Tab.values()[i]) { tab = Tab.values()[i]; tabChangedAt = System.currentTimeMillis(); playUiSound(); }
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
            if (listPageCount > 1 && inside(mx, my, x + 390, sectionY + 16, x + 424, sectionY + 38)) {
                extensionListPage = Math.max(0, extensionListPage - 1);
                selectedExtensionIndex = extensionListPage * 2;
                extensionPermissionPage = 0;
                playUiSound();
                return true;
            }
            if (listPageCount > 1 && inside(mx, my, x + 430, sectionY + 16, x + 464, sectionY + 38)) {
                extensionListPage = Math.min(listPageCount - 1, extensionListPage + 1);
                selectedExtensionIndex = extensionListPage * 2;
                extensionPermissionPage = 0;
                playUiSound();
                return true;
            }
            for (int i = listStart; i < Math.min(listStart + 2, ids.size()); i++) {
                int rowY = sectionY + 16 + (i - listStart) * 25;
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
                        success = VectorExtensionStore.approveExtension(id);
                        showExtensionNotice(success ? "Расширение " + id + " одобрено. Его отдельные разрешения пока выключены."
                                : "Не удалось одобрить " + id + ". Проверь файлы и хранилище.");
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
            if (inside(mx, my, x, boxY, x + 520, boxY + 112)) {
                promptFocused = true;
                keyFocused = modelFocused = groqKeyFocused = geminiKeyFocused = false;
                return true;
            }
            if (inside(mx, my, x, boxY + 120, x + 170, boxY + 146)) {
                VectorClient.togglePromptDictation(text -> {
                    if (!promptDraft.isBlank() && !promptDraft.endsWith("\n")) promptDraft += "\n";
                    promptDraft += text;
                    if (promptDraft.length() > 4000) promptDraft = promptDraft.substring(promptDraft.length() - 4000);
                    VectorConfig.customPrompt = promptDraft;
                    VectorConfig.save();
                });
                playUiSound(); return true;
            }
            if (inside(mx, my, x + 182, boxY + 120, x + 332, boxY + 146)) {
                VectorConfig.customPrompt = promptDraft; VectorConfig.save(); promptFocused = false; playUiSound(); return true;
            }
            if (inside(mx, my, x + 344, boxY + 120, x + 494, boxY + 146)) {
                promptDraft = ""; VectorConfig.customPrompt = ""; VectorConfig.save(); promptFocused = true; return true;
            }
            if (inside(mx,my,x,boxY+178,x+250,boxY+205))
                VectorPermissionStore.setBuiltInEnabled("inventory", !VectorPermissionStore.isBuiltInEnabled("inventory"));
            else if (inside(mx,my,x+266,boxY+178,x+516,boxY+205))
                VectorPermissionStore.setBuiltInEnabled("drop", !VectorPermissionStore.isBuiltInEnabled("drop"));
            else if (inside(mx,my,x,boxY+211,x+250,boxY+238))
                VectorPermissionStore.setBuiltInEnabled("settings", !VectorPermissionStore.isBuiltInEnabled("settings"));
            else if (inside(mx,my,x+266,boxY+211,x+516,boxY+238))
                VectorPermissionStore.setBuiltInEnabled("menu_commands", !VectorPermissionStore.isBuiltInEnabled("menu_commands"));
            else if (inside(mx,my,x,boxY+244,x+250,boxY+271))
                VectorPermissionStore.setBuiltInEnabled("chat_send", !VectorPermissionStore.isBuiltInEnabled("chat_send"));
            else if (inside(mx, my, x, boxY + 280, x + 340, boxY + 306)) {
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
            return true;
        }
        if (tab == Tab.SETTINGS) {
            if (inside(mx,my,x,y+22,x+94,y+48)) { colorTarget="background"; loadPickerColor(); return true; }
            if (inside(mx,my,x+101,y+22,x+195,y+48)) { colorTarget="accent"; loadPickerColor(); return true; }
            if (inside(mx,my,x+202,y+22,x+300,y+48)) { colorTarget="outline"; loadPickerColor(); return true; }
            if (inside(mx,my,x,y+59,x+240,y+203)) { sliderTarget="color"; updatePicker(mx,my,false); return true; }
            if (inside(mx,my,x,y+214,x+240,y+226)) { sliderTarget="hue"; updatePicker(mx,my,true); return true; }
            if (inside(mx,my,x,y+246,x+300,y+268)) { sliderTarget="opacity"; setSliderValue(mx); VectorConfig.save(); return true; }
            if (inside(mx,my,x,y+282,x+300,y+304)) { sliderTarget="uiscale"; setSliderValue(mx); VectorConfig.save(); return true; }
            return super.mouseClicked(mx,my,button);
        }
        if (tab == Tab.SOUNDS) {
            if (inside(mx,my,x,y+12,x+145,y+42)) VectorConfig.uiSounds=!VectorConfig.uiSounds;
            else if (inside(mx,my,x+155,y+12,x+300,y+42)) VectorConfig.voiceSounds=!VectorConfig.voiceSounds;
            else if (inside(mx,my,x,y+73,x+240,y+103)) VectorConfig.clickSound=nextSound(VectorConfig.clickSound);
            else if (inside(mx,my,x+250,y+73,x+300,y+103)) { playPreviewClickSound(); return true; }
            else if (inside(mx,my,x,y+114,x+240,y+144)) VectorConfig.voiceStartSound=nextResponseSound(VectorConfig.voiceStartSound);
            else if (inside(mx,my,x+250,y+114,x+300,y+144)) { playPreviewStartSound(); return true; }
            else if (inside(mx,my,x,y+155,x+240,y+185)) VectorConfig.responseSound=nextResponseSound(VectorConfig.responseSound);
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
        String[] sounds = {"soft", "ping", "glass", "pulse", "sonar", "bloom", "ripple"};
        for (int i = 0; i < sounds.length; i++) if (sounds[i].equals(current)) return sounds[(i + 1) % sounds.length];
        return sounds[0];
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        float uiScale = Math.max(0.55f, Math.min(1.0f, VectorConfig.uiScale));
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
