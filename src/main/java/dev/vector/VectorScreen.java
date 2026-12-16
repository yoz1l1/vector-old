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
    private enum Tab { OVERVIEW, VOICE, AI, MODULES, SETTINGS, SOUNDS, PROMPT }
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
    private final float[] tabHover = new float[7];
    private boolean promptFocused;
    private String promptDraft = VectorConfig.customPrompt == null ? "" : VectorConfig.customPrompt;
    private boolean moduleEditorOpen;
    private int moduleEditorFocus = -1;
    private String moduleNameDraft = "";
    private String moduleDescriptionDraft = "";
    private String moduleInstructionsDraft = "";
    private String moduleStatus = "";
    private String selectedUserModuleId;
    private String bindingAction;
    private String sliderTarget;
    private String colorTarget = "background";
    private float pickerHue, pickerSaturation = 0.65f, pickerBrightness = 0.75f;
    private double pointerX, pointerY, lastClickX, lastClickY;
    private long lastClickAt;

    public VectorScreen() {
        this("OVERVIEW");
    }

    public VectorScreen(String initialTab) {
        super(Text.literal("V.E.C.T.O.R."));
        if (initialTab != null) {
            try {
                tab = Tab.valueOf(initialTab.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                tab = Tab.OVERVIEW;
            }
        }
        modelDraft = "gemini".equalsIgnoreCase(VectorConfig.aiProvider) ? VectorConfig.geminiModel : VectorConfig.groqModel;
        loadPickerColor();
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Keep the world and ordinary chat visible behind the VECTOR panel.
    }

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

        c.drawText(textRenderer, Text.literal("V.E.C.T.O.R."), panelX + 20, panelY + 15, 0xFFFFFFFF, true);
        c.drawText(textRenderer, Text.literal("PERSONAL AI INTERFACE  /  MINECRAFT CLIENT"), panelX + 20, panelY + 29, 0xFFB7CFDF, false);
        drawIsland(c, mouseX, mouseY, accent);

        int sidebarWidth = 176;
        drawRounded(c, panelX + 9, panelY + 54, sidebarWidth - 18, panelHeight - 68, 13, 0x66304050);
        c.fill(panelX + sidebarWidth, panelY + 58, panelX + sidebarWidth + 1, panelY + panelHeight - 18, outline);
        String[] labels = {"ОБЗОР", "ГОЛОС", "ИИ", "МОДУЛИ", "ПЕРСОНАЛИЗАЦИЯ", "ЗВУКИ", "ПРОМПТ"};
        for (int i = 0; i < Tab.values().length; i++) {
            int ty = panelY + 69 + i * 43;
            boolean selected = tab == Tab.values()[i];
            boolean hover = inside(mouseX, mouseY, panelX + 17, ty - 7, panelX + sidebarWidth - 16, ty + 22);
            tabHover[i] = MathHelper.clamp(tabHover[i] + (hover ? 0.18f : -0.18f), 0f, 1f);
            float scale = 1.0f + 0.025f * ease(tabHover[i]);
            float centerX = panelX + 80f, centerY = ty + 7f;
            c.getMatrices().push();
            c.getMatrices().translate(centerX, centerY, 0);
            c.getMatrices().scale(scale, scale, 1f);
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
        c.drawText(textRenderer, Text.literal(tabTitle()), x, y, 0xFFFFFFFF, true);
        c.drawText(textRenderer, Text.literal("VECTOR CONTROL PANEL  /  MODULE " + String.format(java.util.Locale.ROOT, "%02d", tab.ordinal() + 1)),
                x + 1, y + 12, 0xFF829BAC, false);
        c.fill(x, y + 25, panelX + panelWidth - 20, y + 26, outline);

        float tabFade = ease(Math.min(1f, (System.currentTimeMillis() - tabChangedAt) / 180f));
        c.getMatrices().push();
        c.getMatrices().translate(0, (1f - tabFade) * 5f, 0);
        switch (tab) {
            case OVERVIEW -> renderOverview(c, x, y + 29, accent);
            case VOICE -> renderVoice(c, x, y + 29, accent);
            case AI -> renderAI(c, x, y + 29, accent);
            case MODULES -> renderModules(c, x, y + 29, accent);
            case SETTINGS -> renderSettings(c, x, y + 29, accent);
            case SOUNDS -> renderSounds(c, x, y + 29, accent);
            case PROMPT -> renderPrompt(c, x, y + 29, accent);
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

    private void renderPrompt(DrawContext c, int x, int y, int accent) {
        c.drawText(textRenderer, Text.literal("ПОВЕДЕНИЕ И ПРАВИЛА VECTOR"), x, y, 0xFF8BE0FF, false);
        c.drawText(textRenderer, Text.literal("Добавь свои инструкции. Они будут передаваться модели вместе с базовыми правилами."), x, y + 17, 0xFFB8CCD9, false);
        int boxY = y + 42;
        drawRounded(c, x, boxY, 520, 232, 10, 0xAA0A151F);
        drawRounded(c, x + 1, boxY + 1, 518, 230, 9, promptFocused ? 0xFF365F75 : 0xFF263D4D);
        drawRounded(c, x + 2, boxY + 2, 516, 228, 8, 0xF20B1721);
        String[] lines = promptDraft.split("\\n", -1);
        int lineY = boxY + 10;
        int maxLines = 18;
        int start = Math.max(0, lines.length - maxLines);
        for (int i = start; i < lines.length && lineY < boxY + 218; i++) {
            for (var wrapped : textRenderer.wrapLines(Text.literal(lines[i]), 496)) {
                if (lineY >= boxY + 218) break;
                c.drawText(textRenderer, wrapped, x + 12, lineY, 0xFFE6F1F7, false);
                lineY += 10;
            }
        }
        drawButton(c, x, boxY + 244, 170, 29,
                VectorClient.isPromptRecording() ? "ОСТАНОВИТЬ ЗАПИСЬ" : "МИКРОФОН · ДИКТОВКА", accent);
        drawButton(c, x + 182, boxY + 244, 150, 29, "СОХРАНИТЬ", accent);
        drawButton(c, x + 344, boxY + 244, 150, 29, "ОЧИСТИТЬ", accent);
        c.drawText(textRenderer, Text.literal("Голос распознаётся локально через Vosk. Ctrl+V — вставить текст."), x, boxY + 284, 0xFF91A9B8, false);
    }

    private void renderOverview(DrawContext c, int x, int y, int accent) {
        int orbX = x + 120, orbY = y + 132;
        drawOrb(c, orbX, orbY, accent);
        int infoX = x + 270;
        c.drawText(textRenderer, Text.literal("V.E.C.T.O.R."), infoX, y + 46, 0xFFFFFFFF, true);
        c.drawText(textRenderer, Text.literal("PERSONAL AI COMPANION"), infoX, y + 65, accent, false);
        c.drawText(textRenderer, Text.literal("Голосовой интерфейс для Minecraft"), infoX, y + 91, 0xFFD4E2EB, false);
        drawLine(c, "ГОЛОС", VectorConfig.voiceEnabled ? "АКТИВЕН" : "ОТКЛЮЧЁН", infoX, y + 125);
        drawLine(c, "РАСПОЗНАВАНИЕ", "VOSK / LOCAL", infoX, y + 148);
        drawLine(c, "ОЗВУЧКА", "PIPER / LOCAL", infoX, y + 171);
        drawLine(c, "НЕЙРОСЕТЬ", aiStatus(), infoX, y + 194);
        c.fill(x, y + 244, panelX + panelWidth - 22, y + 286, 0x553A5669);
        c.drawText(textRenderer, Text.literal("УДЕРЖИВАЙ " + keyName(VectorConfig.pushToTalkKey) + " ДЛЯ РАЗГОВОРА"), x + 12, y + 254, 0xFFE0EDF4, false);
        c.drawText(textRenderer, Text.literal("Распознавание и озвучка выполняются локально."), x + 12, y + 269, 0xFFB8CCD9, false);
    }
    private void drawOrb(DrawContext c, int cx, int cy, int accent) {
        long time = System.currentTimeMillis();
        int r = 76;
        int ar = (accent >> 16) & 255, ag = (accent >> 8) & 255, ab = accent & 255;

        // Low-cost scanline shading keeps the large animated sphere smooth
        // without thousands of per-pixel GUI draw calls every frame.
        for (int yy = -r - 18; yy <= r + 18; yy += 2) {
            double ny = Math.abs((double) yy / (r + 18));
            int half = (int) (Math.sqrt(Math.max(0.0, 1.0 - ny * ny)) * (r + 18));
            int alpha = Math.max(0, (int) (22 * (1.0 - ny)));
            if (alpha > 0) c.fill(cx - half, cy + yy, cx + half, cy + yy + 2,
                    (alpha << 24) | (accent & 0xFFFFFF));
        }

        for (int yy = -r; yy <= r; yy += 2) {
            double ny = (double) yy / r;
            double edge = Math.sqrt(Math.max(0.0, 1.0 - ny * ny));
            int half = (int) (edge * r);
            double highlight = Math.max(0.0, 1.0 - Math.abs(ny + 0.38) * 1.65);
            double leftShade = 0.30 + 0.38 * edge + 0.30 * highlight;
            double rightShade = 0.22 + 0.48 * edge;
            int shimmer = (int) (Math.sin(time / 430.0 + yy * 0.08) * 4);
            int left = 0xE8000000
                    | (Math.min(255, (int)(ar * leftShade) + shimmer) << 16)
                    | (Math.min(255, (int)(ag * leftShade) + shimmer) << 8)
                    | Math.min(255, (int)(ab * leftShade) + shimmer);
            int right = 0xE8000000
                    | (Math.min(255, (int)(ar * rightShade) + shimmer) << 16)
                    | (Math.min(255, (int)(ag * rightShade) + shimmer) << 8)
                    | Math.min(255, (int)(ab * rightShade) + shimmer);
            c.fill(cx - half, cy + yy, cx, cy + yy + 2, left);
            c.fill(cx, cy + yy, cx + half, cy + yy + 2, right);
        }

        // Two orbital rings and animated signal nodes.
        for (int ring = 0; ring < 3; ring++) {
            double tilt = ring == 0 ? 0.36 : ring == 1 ? -0.30 : 0.52;
            double speed = ring == 0 ? 24.0 : ring == 1 ? -31.0 : 43.0;
            double phase = Math.toRadians((time / speed) % 360.0);
            for (int step = 0; step < 360; step += 3) {
                double angle = Math.toRadians(step);
                int px = cx + (int) (Math.cos(angle + phase) * (r + 10));
                int py = cy + (int) (Math.sin(angle + phase) * (r * tilt));
                c.fill(px, py, px + 2, py + 2, ring == 0 ? 0x777DEBFF : 0x557DEBFF);
            }
            int nodeX = cx + (int) (Math.cos(phase) * (r + 10));
            int nodeY = cy + (int) (Math.sin(phase) * (r * tilt));
            c.fill(nodeX - 4, nodeY - 4, nodeX + 5, nodeY + 5, 0xAA7DEBFF);
            c.fill(nodeX - 2, nodeY - 2, nodeX + 3, nodeY + 3, 0xFFFFFFFF);
        }
        // Neural lattice: a moving constellation of nodes and synaptic links
        // inside the core, layered behind the bright central nucleus.
        int[] nx = new int[14];
        int[] ny = new int[14];
        for (int i = 0; i < nx.length; i++) {
            double angle = (Math.PI * 2.0 * i / nx.length) + time / 2600.0;
            double radius = 19.0 + 17.0 * (0.5 + 0.5 * Math.sin(time / 730.0 + i * 1.7));
            nx[i] = cx + (int)(Math.cos(angle) * radius);
            ny[i] = cy + (int)(Math.sin(angle) * radius * 0.72);
        }
        for (int i = 0; i < nx.length; i++) {
            int next = (i + 1) % nx.length;
            int cross = (i + 5) % nx.length;
            drawNeuralLine(c, nx[i], ny[i], nx[next], ny[next], 0x557DEBFF);
            if ((i & 1) == 0) drawNeuralLine(c, nx[i], ny[i], nx[cross], ny[cross], 0x447DEBFF);
        }
        for (int i = 0; i < nx.length; i++) {
            int pulse = (int)(80 + 120 * (0.5 + 0.5 * Math.sin(time / 190.0 + i * 0.9)));
            int node = (pulse << 24) | 0x007DEBFF;
            c.fill(nx[i] - 3, ny[i] - 3, nx[i] + 4, ny[i] + 4, node);
            c.fill(nx[i] - 1, ny[i] - 1, nx[i] + 2, ny[i] + 2, 0xFFE9FCFF);
        }
        for (int i = 0; i < 22; i++) {
            double angle = i * 2.399963229728653 + time / 1900.0;
            double radius = 83 + 7 * Math.sin(time / 410.0 + i);
            int px = cx + (int)(Math.cos(angle) * radius);
            int py = cy + (int)(Math.sin(angle) * radius * 0.58);
            int alpha = 70 + (int)(100 * (0.5 + 0.5 * Math.sin(time / 240.0 + i)));
            c.fill(px - 1, py - 1, px + 2, py + 2, (alpha << 24) | 0x007DEBFF);
        }
        c.fill(cx - 25, cy - 39, cx + 12, cy - 35, 0x99E9FCFF);
        c.fill(cx - 34, cy - 31, cx - 25, cy - 25, 0x667DEBFF);
        c.fill(cx - 5, cy - 5, cx + 6, cy + 6, 0xFFFFFFFF);
        c.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFFBDF5FF);
    }
    private void drawNeuralLine(DrawContext c, int x1, int y1, int x2, int y2, int color) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 0; i <= steps; i++) {
            float p = steps == 0 ? 0f : i / (float) steps;
            int x = Math.round(x1 + (x2 - x1) * p);
            int y = Math.round(y1 + (y2 - y1) * p);
            c.fill(x, y, x + 2, y + 2, color);
        }
    }

    private void renderVoice(DrawContext c, int x, int y, int accent) {
        int rightX = x + 280;
        c.drawText(textRenderer, Text.literal("ВХОДЯЩИЙ ГОЛОС"), x, y, 0xFF8BE0FF, false);
        drawColumnLine(c, "МИКРОФОН", VectorConfig.voiceEnabled ? "АКТИВЕН" : "ОТКЛЮЧЁН", x, 260, y + 27);
        drawColumnLine(c, "РАСПОЗНАВАНИЕ", "VOSK / LOCAL", x, 260, y + 51);
        drawButton(c, x, y + 76, 260, 28,
                VectorConfig.voiceEnabled ? "ОТКЛЮЧИТЬ МИКРОФОН" : "ВКЛЮЧИТЬ МИКРОФОН", accent);
        drawButton(c, x, y + 112, 124, 28,
                bindingAction != null && bindingAction.equals("ptt") ? "НАЖМИ КЛАВИШУ..." : "БИНД ЗАПИСИ", accent);
        drawButton(c, x + 136, y + 112, 124, 28,
                bindingAction != null && bindingAction.equals("menu") ? "НАЖМИ КЛАВИШУ..." : "БИНД МЕНЮ", accent);
        drawColumnLine(c, "КЛАВИША ЗАПИСИ", keyName(VectorConfig.pushToTalkKey) + " / HOLD", x, 260, y + 154);
        drawColumnLine(c, "КЛАВИША МЕНЮ", keyName(VectorConfig.menuKey), x, 260, y + 177);
        drawButton(c, x, y + 198, 260, 26,
                "ПОЛЬЗОВАТЕЛЯ: " + ("female".equalsIgnoreCase(VectorConfig.voiceGender) ? "ЖЕНСКИЙ" : "МУЖСКОЙ"), accent);

        c.fill(rightX - 14, y - 2, rightX - 13, y + 248, 0x66527A91);
        c.drawText(textRenderer, Text.literal("ЛОКАЛЬНАЯ ОЗВУЧКА"), rightX, y, 0xFF8BE0FF, false);
        drawColumnLine(c, "ДВИЖОК", "PIPER TTS", rightX, 270, y + 27);
        drawButton(c, rightX, y + 46, 270, 28,
                "ГОЛОС: " + VoiceOutput.getVoiceLabel(VectorConfig.ttsVoice), accent);
        drawButton(c, rightX, y + 82, 270, 28, "УСТАНОВИТЬ / ПРОВЕРИТЬ PIPER", accent);
        drawButton(c, rightX, y + 118, 270, 28,
                VectorConfig.ttsEnabled ? "ОЗВУЧКА: ВКЛЮЧЕНА" : "ОЗВУЧКА: ВЫКЛЮЧЕНА", accent);
        drawButton(c, rightX, y + 154, 270, 28, "ТЕСТ ГОЛОСА", accent);
        drawSlider(c, rightX, y + 194, 270, "ГРОМКОСТЬ ОЗВУЧКИ", VectorConfig.ttsVolume);
        String status = VoiceOutput.getLastError();
        int statusColor = status.contains("ГОТОВ") ? 0xFF8BF0BD : 0xFFFFC58B;
        var statusLines = textRenderer.wrapLines(Text.literal(status), 270);
        int statusY = y + 226;
        int maxStatusLines = Math.max(1, Math.min(5, (panelY + panelHeight - 12 - statusY) / 10));
        for (int i = 0; i < Math.min(statusLines.size(), maxStatusLines); i++) {
            c.drawText(textRenderer, statusLines.get(i), rightX, statusY + i * 10, statusColor, false);
        }
        if (statusLines.size() > maxStatusLines) {
            c.drawText(textRenderer, Text.literal("…"), rightX + 258, statusY + (maxStatusLines - 1) * 10,
                    statusColor, false);
        }
    }

    private void renderAI(DrawContext c, int x, int y, int accent) {
        drawLine(c, "ПОДКЛЮЧЕНИЕ", aiStatus(), x, y);
        drawButton(c, x, y + 27, 330, 27, "ОСНОВНАЯ СЕТЬ: " + VectorConfig.aiProvider.toUpperCase() + "  /  СМЕНИТЬ", accent);
        c.drawText(textRenderer, Text.literal("МОДЕЛЬ"), x, y + 66, 0xFFE2EDF4, false);
        drawInput(c, x, y + 80, 330, 25, modelDraft, modelFocused);
        c.drawText(textRenderer, Text.literal("GROQ API KEY"), x, y + 117, 0xFFE2EDF4, false);
        String groqLabel = groqKeyDraft.isEmpty() ? (VectorConfig.groqApiKey.isBlank() ? "Вставь ключ Groq" : "Ключ Groq сохранён") : "•".repeat(Math.min(groqKeyDraft.length(), 38));
        drawInput(c, x, y + 130, 330, 25, groqLabel, groqKeyFocused);
        c.drawText(textRenderer, Text.literal("GEMINI API KEY"), x, y + 164, 0xFFE2EDF4, false);
        String geminiLabel = geminiKeyDraft.isEmpty() ? (VectorConfig.geminiApiKey.isBlank() ? "Вставь ключ Gemini" : "Ключ Gemini сохранён") : "•".repeat(Math.min(geminiKeyDraft.length(), 38));
        drawInput(c, x, y + 177, 330, 25, geminiLabel, geminiKeyFocused);
        drawButton(c, x, y + 215, 158, 27, "СОХРАНИТЬ КЛЮЧИ", accent);
        drawButton(c, x + 170, y + 215, 160, 27, VectorConfig.aiEnabled ? "ОТКЛЮЧИТЬ ИИ" : "ВКЛЮЧИТЬ ИИ", accent);
        drawButton(c, x, y + 252, 330, 25, "АВТОПЕРЕКЛЮЧЕНИЕ: " + (VectorConfig.aiAutoFallback ? "ВКЛ" : "ВЫКЛ"), accent);
        drawButton(c, x, y + 282, 330, 27,
                "КОНТЕКСТ ДИАЛОГА: " + (VectorConfig.conversationContextEnabled ? "ВКЛЮЧЁН" : "ВЫКЛЮЧЕН"), accent);
        c.drawText(textRenderer, Text.literal("Помнит 6 последних обменов до закрытия игры и понимает продолжение темы."), x, y + 310, 0xFFB5C9D8, false);
    }

    private void renderModules(DrawContext c, int x, int y, int accent) {
        if (moduleEditorOpen) {
            renderModuleEditor(c, x, y, accent);
            return;
        }

        moduleY = y;
        drawModule(c, "VOICE INPUT", VectorConfig.voiceEnabled ? "ВКЛЮЧЁН" : "ВЫКЛЮЧЕН",
                VectorConfig.voiceEnabled, accent);
        drawModule(c, "AI ASSISTANT", VectorConfig.aiEnabled ? "ВКЛЮЧЁН" : "ВЫКЛЮЧЕН",
                VectorConfig.aiEnabled, accent);
        drawModule(c, "INVENTORY ASSISTANT",
                VectorConfig.inventoryAssistantEnabled ? "ВКЛЮЧЁН" : "ВЫКЛЮЧЕН",
                VectorConfig.inventoryAssistantEnabled, accent);
        drawModule(c, "GAME SETTINGS",
                VectorConfig.gameSettingsAssistantEnabled ? "ВКЛЮЧЁН" : "ВЫКЛЮЧЕН",
                VectorConfig.gameSettingsAssistantEnabled, accent);

        java.util.List<UserModuleManager.UserModule> modules = UserModuleManager.getModules();
        for (UserModuleManager.UserModule module : modules) {
            String label = "CUSTOM: " + module.name();
            if (label.length() > 25) label = label.substring(0, 24) + "…";
            drawModule(c, label, module.enabled() ? "ВКЛЮЧЁН" : "ВЫКЛЮЧЕН",
                    module.enabled(), accent);
        }

        int actionsY = moduleY + 5;
        drawButton(c, x, actionsY, 170, 27,
                modules.size() >= 3 ? "ЛИМИТ МОДУЛЕЙ: 3/3" : "СОЗДАТЬ МОДУЛЬ", accent);
        drawButton(c, x + 182, actionsY, 170, 27, "УДАЛИТЬ ВЫБРАННЫЙ", accent);
        c.drawText(textRenderer, Text.literal("Пользовательские модули добавляют инструкции ИИ, но не запускают код."),
                x, actionsY + 38, 0xFF91A9B8, false);
        if (!moduleStatus.isBlank()) {
            c.drawText(textRenderer, Text.literal(moduleStatus), x, actionsY + 52, 0xFFFFC58B, false);
        }
    }

    private void renderModuleEditor(DrawContext c, int x, int y, int accent) {
        c.drawText(textRenderer, Text.literal("НОВЫЙ ПОЛЬЗОВАТЕЛЬСКИЙ МОДУЛЬ"), x, y,
                0xFF8BE0FF, false);
        c.drawText(textRenderer, Text.literal("Название"), x, y + 22, 0xFFE2EDF4, false);
        drawInput(c, x, y + 35, 360, 25, moduleNameDraft, moduleEditorFocus == 0);
        c.drawText(textRenderer, Text.literal("Краткое описание"), x, y + 68, 0xFFE2EDF4, false);
        drawInput(c, x, y + 81, 360, 25, moduleDescriptionDraft, moduleEditorFocus == 1);
        c.drawText(textRenderer, Text.literal("Инструкции для ИИ"), x, y + 114, 0xFFE2EDF4, false);
        drawRounded(c, x, y + 128, 520, 132, 9, 0xCC233A4A);
        drawRounded(c, x + 1, y + 1 + 128, 518, 130, 8,
                moduleEditorFocus == 2 ? 0xFF152F3F : 0xFF10232F);
        String[] lines = moduleInstructionsDraft.split("\\n", -1);
        int lineY = y + 137;
        for (int i = 0; i < lines.length && lineY < y + 252; i++) {
            for (var wrapped : textRenderer.wrapLines(Text.literal(lines[i]), 496)) {
                if (lineY >= y + 252) break;
                c.drawText(textRenderer, wrapped, x + 10, lineY, 0xFFE6F1F7, false);
                lineY += 10;
            }
        }
        drawButton(c, x, y + 270, 165, 28, "СОХРАНИТЬ", accent);
        drawButton(c, x + 179, y + 270, 165, 28, "ОТМЕНА", accent);
        c.drawText(textRenderer, Text.literal("До 3 модулей · инструкции до 3000 символов · данные хранятся локально."),
                x, y + 307, 0xFF91A9B8, false);
        if (!moduleStatus.isBlank()) {
            c.drawText(textRenderer, Text.literal(moduleStatus), x, y + 322, 0xFFFFC58B, false);
        }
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
        int x = "tts".equals(sliderTarget) ? panelX + 456 : panelX + 176;
        int width = "tts".equals(sliderTarget) ? 270 : 300;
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
            case PROMPT -> "СИСТЕМНЫЙ ПРОМПТ";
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
        for (int i = 0; i < Tab.values().length; i++) {
            int ty = panelY + 69 + i * 43;
            if (inside(mx, my, panelX + 17, ty - 7, panelX + 178, ty + 22)) {
                if (tab != Tab.values()[i]) { tab = Tab.values()[i]; tabChangedAt = System.currentTimeMillis(); playUiSound(); }
                keyFocused = modelFocused = ttsKeyFocused = groqKeyFocused = geminiKeyFocused = false;
                promptFocused = false;
                return true;
            }
        }
        int x = panelX + 198, y = panelY + 66 + 29;
        if (tab == Tab.PROMPT) {
            int boxY = y + 42;
            if (inside(mx, my, x, boxY, x + 520, boxY + 232)) {
                promptFocused = true;
                keyFocused = modelFocused = groqKeyFocused = geminiKeyFocused = false;
                return true;
            }
            if (inside(mx, my, x, boxY + 244, x + 170, boxY + 273)) {
                VectorClient.togglePromptDictation(text -> {
                    if (!promptDraft.isBlank() && !promptDraft.endsWith("\\n")) promptDraft += "\\n";
                    promptDraft += text;
                    if (promptDraft.length() > 12000) promptDraft = promptDraft.substring(promptDraft.length() - 12000);
                    VectorConfig.customPrompt = promptDraft;
                    VectorConfig.save();
                });
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 182, boxY + 244, x + 332, boxY + 273)) {
                VectorConfig.customPrompt = promptDraft;
                VectorConfig.save();
                promptFocused = false;
                playUiSound();
                return true;
            }
            if (inside(mx, my, x + 344, boxY + 244, x + 494, boxY + 273)) {
                promptDraft = "";
                VectorConfig.customPrompt = "";
                VectorConfig.save();
                promptFocused = true;
                return true;
            }
            promptFocused = false;
            return true;
        }
        if (tab == Tab.VOICE) {
            int rightX = x + 280;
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
            if (inside(mx, my, rightX, y + 46, rightX + 270, y + 74)) {
                VectorConfig.ttsVoice = "ru_RU-irina-medium".equals(VectorConfig.ttsVoice)
                        ? "ru_RU-dmitri-medium" : "ru_RU-irina-medium";
                VectorConfig.save(); VoiceOutput.install(); playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 82, rightX + 270, y + 110)) {
                VoiceOutput.install(); playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 118, rightX + 270, y + 146)) {
                VectorConfig.ttsEnabled = !VectorConfig.ttsEnabled;
                if (!VectorConfig.ttsEnabled) VoiceOutput.stop();
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 154, rightX + 270, y + 182)) {
                if (!VectorConfig.ttsEnabled) {
                    VectorConfig.ttsEnabled = true;
                    VectorConfig.save();
                }
                VoiceOutput.speakPreview("Здравствуйте. Я VECTOR. Локальная озвучка Piper работает.", VectorConfig.ttsVoice);
                playUiSound(); return true;
            }
            if (inside(mx, my, rightX, y + 194, rightX + 270, y + 220)) {
                sliderTarget = "tts"; setSliderValue(mx); VectorConfig.save(); return true;
            }
            return super.mouseClicked(mx, my, button);
        }
        if (tab == Tab.AI) {
            if (inside(mx, my, x, y + 282, x + 330, y + 309)) {
                VectorConfig.conversationContextEnabled = !VectorConfig.conversationContextEnabled;
                if (!VectorConfig.conversationContextEnabled) AIService.clearConversationContext();
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 130, x + 330, y + 155)) { groqKeyFocused=true; geminiKeyFocused=keyFocused=modelFocused=false; return true; }
            if (inside(mx, my, x, y + 177, x + 330, y + 202)) { geminiKeyFocused=true; groqKeyFocused=keyFocused=modelFocused=false; return true; }
            if (inside(mx, my, x, y + 80, x + 330, y + 105)) { modelFocused=true; keyFocused=groqKeyFocused=geminiKeyFocused=false; return true; }
            if (inside(mx, my, x, y + 27, x + 330, y + 54)) {
                VectorConfig.aiProvider = VectorConfig.aiProvider.equals("gemini") ? "groq" : "gemini";
                modelDraft = VectorConfig.aiProvider.equals("gemini") ? VectorConfig.geminiModel : VectorConfig.groqModel;
                VectorConfig.save(); playUiSound(); return true;
            }
            if (inside(mx, my, x, y + 215, x + 158, y + 242)) {
                String model = modelDraft.trim().isEmpty() ? (VectorConfig.aiProvider.equals("gemini") ? "gemini-2.5-flash" : "openai/gpt-oss-120b") : modelDraft.trim();
                if (VectorConfig.aiProvider.equals("gemini")) VectorConfig.geminiModel=model; else VectorConfig.groqModel=model;
                if (!groqKeyDraft.isBlank()) VectorConfig.groqApiKey=groqKeyDraft.trim();
                if (!geminiKeyDraft.isBlank()) VectorConfig.geminiApiKey=geminiKeyDraft.trim();
                VectorConfig.aiModel=model;
                if (!VectorConfig.groqApiKey.isBlank() || !VectorConfig.geminiApiKey.isBlank()) VectorConfig.aiEnabled=true;
                VectorConfig.save(); groqKeyDraft=geminiKeyDraft=""; keyFocused=groqKeyFocused=geminiKeyFocused=modelFocused=false; playUiSound(); return true;
            }
            if (inside(mx, my, x + 170, y + 215, x + 330, y + 242)) { VectorConfig.aiEnabled=!VectorConfig.aiEnabled; VectorConfig.save(); playUiSound(); return true; }
            if (inside(mx, my, x, y + 252, x + 330, y + 277)) { VectorConfig.aiAutoFallback=!VectorConfig.aiAutoFallback; VectorConfig.save(); playUiSound(); return true; }
            return true;
        }
        if (tab == Tab.MODULES) {
            int contentX = panelX + 198;
            int contentY = panelY + 66 + 29;
            if (moduleEditorOpen) {
                if (inside(mx, my, contentX, contentY + 35, contentX + 360, contentY + 60)) {
                    moduleEditorFocus = 0; return true;
                }
                if (inside(mx, my, contentX, contentY + 81, contentX + 360, contentY + 106)) {
                    moduleEditorFocus = 1; return true;
                }
                if (inside(mx, my, contentX, contentY + 128, contentX + 520, contentY + 260)) {
                    moduleEditorFocus = 2; return true;
                }
                if (inside(mx, my, contentX, contentY + 270, contentX + 165, contentY + 298)) {
                    try {
                        UserModuleManager.addModule(moduleNameDraft, moduleDescriptionDraft, moduleInstructionsDraft);
                        moduleEditorOpen = false;
                        moduleEditorFocus = -1;
                        moduleNameDraft = moduleDescriptionDraft = moduleInstructionsDraft = "";
                        moduleStatus = "";
                    } catch (RuntimeException error) {
                        moduleStatus = error.getMessage() == null ? "Не удалось создать модуль." : error.getMessage();
                    }
                    playUiSound();
                    return true;
                }
                if (inside(mx, my, contentX + 179, contentY + 270, contentX + 344, contentY + 298)) {
                    moduleEditorOpen = false;
                    moduleEditorFocus = -1;
                    moduleStatus = "";
                    return true;
                }
                return true;
            }

            int rowY = contentY;
            if (inside(mx, my, panelX + 185, rowY, panelX + panelWidth - 20, rowY + 30)) {
                VectorConfig.voiceEnabled = !VectorConfig.voiceEnabled;
                VectorConfig.save(); playUiSound(); return true;
            }
            rowY += 38;
            if (inside(mx, my, panelX + 185, rowY, panelX + panelWidth - 20, rowY + 30)) {
                VectorConfig.aiEnabled = !VectorConfig.aiEnabled;
                VectorConfig.save(); playUiSound(); return true;
            }
            rowY += 38;
            if (inside(mx, my, panelX + 185, rowY, panelX + panelWidth - 20, rowY + 30)) {
                VectorConfig.inventoryAssistantEnabled = !VectorConfig.inventoryAssistantEnabled;
                VectorConfig.save(); playUiSound(); return true;
            }
            rowY += 38;
            if (inside(mx, my, panelX + 185, rowY, panelX + panelWidth - 20, rowY + 30)) {
                VectorConfig.gameSettingsAssistantEnabled = !VectorConfig.gameSettingsAssistantEnabled;
                VectorConfig.save(); playUiSound(); return true;
            }
            rowY += 38;
            java.util.List<UserModuleManager.UserModule> modules = UserModuleManager.getModules();
            for (UserModuleManager.UserModule module : modules) {
                if (inside(mx, my, panelX + 185, rowY, panelX + panelWidth - 20, rowY + 30)) {
                    selectedUserModuleId = module.id();
                    UserModuleManager.toggle(module.id());
                    playUiSound(); return true;
                }
                rowY += 38;
            }
            int actionsY = rowY + 5;
            if (inside(mx, my, contentX, actionsY, contentX + 170, actionsY + 27)) {
                if (modules.size() >= 3) {
                    moduleStatus = "Удалить один из существующих модулей, чтобы создать новый.";
                } else {
                    moduleEditorOpen = true;
                    moduleEditorFocus = 0;
                    moduleStatus = "";
                }
                playUiSound(); return true;
            }
            if (inside(mx, my, contentX + 182, actionsY, contentX + 352, actionsY + 27)) {
                if (selectedUserModuleId != null && UserModuleManager.remove(selectedUserModuleId)) {
                    selectedUserModuleId = null;
                    moduleStatus = "Модуль удалён.";
                } else {
                    moduleStatus = "Сначала выбери пользовательский модуль в списке.";
                }
                playUiSound(); return true;
            }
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
        if (tab == Tab.MODULES && moduleEditorOpen && moduleEditorFocus >= 0
                && !Character.isISOControl(chr)) {
            appendModuleEditorText(String.valueOf(chr));
            return true;
        }
        if (tab == Tab.PROMPT && promptFocused && !Character.isISOControl(chr) && promptDraft.length() < 12000) {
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
        if (tab == Tab.MODULES && moduleEditorOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                moduleEditorOpen = false;
                moduleEditorFocus = -1;
                return true;
            }
            if (moduleEditorFocus >= 0) {
                if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_A) {
                    setModuleEditorText("");
                    return true;
                }
                if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_V && client != null) {
                    String clipboard = client.keyboard.getClipboard();
                    if (clipboard != null) appendModuleEditorText(clipboard);
                    return true;
                }
                if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                    String value = getModuleEditorText();
                    if (!value.isEmpty()) setModuleEditorText(value.substring(0, value.length() - 1));
                    return true;
                }
                if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                    if (moduleEditorFocus < 2) moduleEditorFocus++;
                    else appendModuleEditorText("\\n");
                    return true;
                }
                return true;
            }
        }
        if (tab == Tab.PROMPT && promptFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { promptFocused = false; return true; }
            if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_V && client != null) {
                String clip = client.keyboard.getClipboard();
                if (clip != null) { int left = 12000 - promptDraft.length(); if (left > 0) promptDraft += clip.substring(0, Math.min(left, clip.length())); }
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

    private String getModuleEditorText() {
        return switch (moduleEditorFocus) {
            case 0 -> moduleNameDraft;
            case 1 -> moduleDescriptionDraft;
            case 2 -> moduleInstructionsDraft;
            default -> "";
        };
    }

    private void setModuleEditorText(String value) {
        switch (moduleEditorFocus) {
            case 0 -> moduleNameDraft = value;
            case 1 -> moduleDescriptionDraft = value;
            case 2 -> moduleInstructionsDraft = value;
            default -> { }
        }
    }

    private void appendModuleEditorText(String value) {
        if (value == null || value.isEmpty()) return;
        String current = getModuleEditorText();
        int max = moduleEditorFocus == 0 ? 40 : moduleEditorFocus == 1 ? 100 : 3000;
        int available = max - current.length();
        if (available <= 0) return;
        String addition = value.replace("\r", "").replace("\u0000", "");
        if (moduleEditorFocus != 2) addition = addition.replaceAll("[\\\\n\\\\t]", " ");
        setModuleEditorText(current + addition.substring(0, Math.min(available, addition.length())));
    }

    private String keyName(int code) {
        String name = GLFW.glfwGetKeyName(code, 0);
        return name == null ? "KEY " + code : name.toUpperCase(java.util.Locale.ROOT);
    }

    private boolean inside(double mx,double my,int l,int t,int r,int b) { return mx>=l && mx<=r && my>=t && my<=b; }
}
