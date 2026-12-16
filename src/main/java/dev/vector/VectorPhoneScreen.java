package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Animated iPhone-inspired VECTOR chat panel that slides in from the right. */
public final class VectorPhoneScreen extends Screen {
    private static final int BASE_WIDTH = 340;
    private static final int BASE_HEIGHT = 590;
    private static final long OPEN_DURATION_MS = 760L;
    private static final long CLOSE_DURATION_MS = 520L;
    private static volatile boolean requestPending;

    private final long openedAt = System.currentTimeMillis();
    private long closingAt;
    private boolean closing;
    private String input = "";
    private boolean inputFocused = true;
    private String status = "Локальная история чата";
    private float scrollOffset;
    private List<VectorPhoneChatStore.Message> chatMessages = List.of();
    private List<Bubble> cachedBubbles = List.of();
    private boolean bubbleLayoutDirty = true;
    private int phoneX;
    private int phoneY;
    private float phoneScale;
    private float openProgress;
    private int cachedScrollMaximum;

    private record Bubble(VectorPhoneChatStore.Message message, List<OrderedText> lines,
                          int width, int height, int top) {}

    public VectorPhoneScreen() {
        super(Text.literal("VECTOR Phone"));
        chatMessages = VectorPhoneChatStore.recentMessages(200);
    }

    public static boolean isOpen() {
        MinecraftClient client = MinecraftClient.getInstance();
        return client != null && client.currentScreen instanceof VectorPhoneScreen;
    }

    public static boolean isRequestPending() { return requestPending; }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void tick() {
        if (closing && System.currentTimeMillis() - closingAt >= CLOSE_DURATION_MS) {
            if (client != null && client.currentScreen == this) client.setScreen(null);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        if (closing) {
            float t = MathHelper.clamp((now - closingAt) / (float) CLOSE_DURATION_MS, 0f, 1f);
            openProgress = 1f - easeOutCubic(t);
        } else {
            float t = MathHelper.clamp((now - openedAt) / (float) OPEN_DURATION_MS, 0f, 1f);
            openProgress = easeOutCubic(t);
        }

        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        phoneScale = Math.min(MathHelper.clamp(VectorConfig.phoneScale, 0.65f, 1.15f),
                Math.max(0.35f, (sh - 12f) / BASE_HEIGHT));
        int physicalWidth = Math.round(BASE_WIDTH * phoneScale);
        int physicalHeight = Math.round(BASE_HEIGHT * phoneScale);
        phoneX = sw - physicalWidth - 10;
        int targetY = (sh - physicalHeight) / 2;
        // The phone stays docked on the right and rises smoothly from below the viewport.
        phoneY = Math.round(targetY + (physicalHeight + 20) * (1f - openProgress));

        int dimAlpha = Math.round(112f * openProgress);
        if (dimAlpha > 0) context.fill(0, 0, sw, sh, (dimAlpha << 24) | 0x00040A10);

        context.getMatrices().push();
        context.getMatrices().translate(phoneX, phoneY, 0);
        context.getMatrices().scale(phoneScale, phoneScale, 1f);
        renderPhone(context, now, mouseX, mouseY);
        context.getMatrices().pop();
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderPhone(DrawContext c, long now, int mouseX, int mouseY) {
        // Layered body, polished rails and inset glass.
        rounded(c, -7, 0, BASE_WIDTH + 14, BASE_HEIGHT, 48, 0x55000000);
        rounded(c, -4, -2, BASE_WIDTH + 8, BASE_HEIGHT + 4, 45, 0xFF667681);
        rounded(c, -2, -1, BASE_WIDTH + 4, BASE_HEIGHT + 2, 43, 0xFF17222C);
        rounded(c, 0, 0, BASE_WIDTH, BASE_HEIGHT, 42, 0xFF05090F);
        rounded(c, 4, 4, BASE_WIDTH - 8, BASE_HEIGHT - 8, 39, 0xFF101A25);
        rounded(c, 7, 7, BASE_WIDTH - 14, BASE_HEIGHT - 14, 36, 0xFF0B131D);
        c.fill(22, 8, BASE_WIDTH - 22, 9, 0x336CE9FF);

        // Status bar and the Dynamic Island.
        c.drawText(textRenderer, Text.literal(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))),
                27, 16, 0xFFF3F8FC, true);
        drawSignal(c, 258, 15);
        drawBattery(c, 289, 14);
        rounded(c, 113, 9, 114, 28, 15, 0xFF020407);
        rounded(c, 119, 12, 72, 21, 12, 0xFF070A10);
        c.fill(128, 13, 184, 14, 0x222D3946);
        rounded(c, 198, 16, 10, 10, 5, 0xFF101923);
        c.fill(201, 19, 205, 23, 0xFF263F55);
        c.fill(202, 20, 204, 22, 0xFF6DDAFF);

        // VECTOR title bar and controls.
        rounded(c, 16, 48, 308, 40, 16, 0xAA162534);
        rounded(c, 24, 55, 27, 27, 10, 0xFF183D52);
        drawVectorGlyph(c, 37, 68);
        c.drawText(textRenderer, Text.literal("VECTOR"), 59, 55, 0xFFF5FAFE, true);
        c.drawText(textRenderer, Text.literal("ЛИЧНЫЙ ЧАТ"), 59, 68, 0xFF8DA8BA, false);
        drawSmallButton(c, 268, 55, 24, 25, "＋", mouseX, mouseY);
        drawSmallButton(c, 296, 55, 24, 25, "×", mouseX, mouseY);

        int chatTop = 99;
        int chatBottom = 496;
        rounded(c, 13, chatTop - 5, 314, chatBottom - chatTop + 10, 20, 0x661A2A38);
        c.drawText(textRenderer, Text.literal("ИСТОРИЯ СОХРАНЯЕТСЯ ЛОКАЛЬНО"), 25, chatTop + 2,
                0xFF63869B, false);
        String contextStatus = requestPending ? "● VECTOR ПЕЧАТАЕТ"
                : "local".equalsIgnoreCase(VectorConfig.aiProvider) ? "● ЛОКАЛЬНАЯ МОДЕЛЬ"
                : VectorConfig.shareConversationContext ? "● КОНТЕКСТ В ЗАПРОСЕ"
                : "● ОБЛАЧНЫЙ КОНТЕКСТ ВЫКЛЮЧЕН";
        c.drawText(textRenderer, Text.literal(contextStatus), 25, chatTop + 16,
                requestPending ? 0xFF79DDF5 : 0xFF7ED7B0, false);

        int viewportTop = chatTop + 34;
        int viewportBottom = chatBottom - 8;
        List<Bubble> bubbles = buildBubbles(viewportTop, viewportBottom);
        int contentHeight = bubbles.isEmpty() ? 0
                : bubbles.get(bubbles.size() - 1).top() + bubbles.get(bubbles.size() - 1).height() - viewportTop;
        cachedScrollMaximum = Math.max(0, contentHeight - (viewportBottom - viewportTop));
        scrollOffset = MathHelper.clamp(scrollOffset, 0f, cachedScrollMaximum);

        c.enableScissor(14, viewportTop, BASE_WIDTH - 14, viewportBottom);
        c.getMatrices().push();
        float scrollY = cachedScrollMaximum - scrollOffset;
        c.getMatrices().translate(0, -scrollY, 0);
        if (bubbles.isEmpty()) {
            renderWelcome(c, viewportTop, now);
        } else {
            for (Bubble bubble : bubbles) renderBubble(c, bubble);
        }
        c.getMatrices().pop();
        c.disableScissor();

        if (requestPending) {
            int pulse = 110 + (int)(75 * (0.5 + 0.5 * Math.sin(now / 170.0)));
            rounded(c, 26, viewportBottom - 19, 106, 15, 7, (pulse << 24) | 0x001E5268);
            c.drawText(textRenderer, Text.literal("VECTOR думает…"), 33, viewportBottom - 16,
                    0xFFE0F4FA, false);
        }

        // Composer fixed to the phone's bottom.
        rounded(c, 15, 507, 310, 62, 18, 0xFF152331);
        rounded(c, 20, 512, 300, 48, 14, inputFocused ? 0xFF31566A : 0xFF223543);
        rounded(c, 21, 513, 298, 46, 13, 0xFF0D1822);
        String visibleInput = input.isBlank() ? "Написать VECTOR…" : input;
        if (textRenderer.getWidth(visibleInput) > 226) {
            visibleInput = "…" + visibleInput.substring(Math.max(0, visibleInput.length() - 36));
        }
        c.drawText(textRenderer, Text.literal(visibleInput), 31, 531,
                input.isBlank() ? 0xFF688293 : 0xFFEAF4F8, false);
        rounded(c, 273, 519, 38, 34, 12, input.isBlank() || requestPending
                ? 0xFF314855 : 0xFF287C9C);
        drawSendGlyph(c, 292, 536, input.isBlank() || requestPending ? 0xFF7D929D : 0xFFFFFFFF);
        c.drawText(textRenderer, Text.literal("ENTER · ОТПРАВИТЬ"), 28, 572, 0xFF597488, false);
        rounded(c, 142, 580, 56, 4, 2, 0xFFAFBAC4);
        drawCloseAffordance(c);
    }

    private List<Bubble> buildBubbles(int viewportTop, int viewportBottom) {
        if (!bubbleLayoutDirty) return cachedBubbles;
        List<Bubble> bubbles = new ArrayList<>();
        int cursor = viewportTop + 8;
        int maxTextWidth = 250;
        for (VectorPhoneChatStore.Message message : chatMessages) {
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(message.text()), maxTextWidth);
            int measured = 0;
            for (OrderedText line : lines) measured = Math.max(measured, textRenderer.getWidth(line));
            int bubbleWidth = Math.min(278, Math.max(88, measured + 24));
            int bubbleHeight = Math.max(32, lines.size() * 10 + 18);
            bubbles.add(new Bubble(message, lines, bubbleWidth, bubbleHeight, cursor));
            cursor += bubbleHeight + 9;
        }
        cachedBubbles = List.copyOf(bubbles);
        bubbleLayoutDirty = false;
        return cachedBubbles;
    }

    private void refreshMessages() {
        chatMessages = VectorPhoneChatStore.recentMessages(200);
        bubbleLayoutDirty = true;
    }

    private void renderBubble(DrawContext c, Bubble bubble) {
        boolean user = "user".equals(bubble.message().role());
        boolean error = "error".equals(bubble.message().role());
        int x = user ? BASE_WIDTH - 17 - bubble.width() : 17;
        int fill = user ? 0xFF245B78 : error ? 0xFF4A3038 : 0xFF1E2C39;
        rounded(c, x, bubble.top(), bubble.width(), bubble.height(), 15, fill);
        rounded(c, x + 5, bubble.top() + 4, bubble.width() - 10, 1, 1,
                user ? 0x4478DFFF : 0x334F819A);
        int color = error ? 0xFFFFCFD1 : 0xFFE8F1F6;
        int lineY = bubble.top() + 10;
        for (OrderedText line : bubble.lines()) {
            c.drawText(textRenderer, line, x + 12, lineY, color, false);
            lineY += 10;
        }
        String label = user ? "ТЫ" : error ? "СИСТЕМА" : "VECTOR";
        c.drawText(textRenderer, Text.literal(label), x + 12, bubble.top() + bubble.height() - 9,
                user ? 0xFF9BDDF4 : 0xFF81AFC6, false);
    }

    private void renderWelcome(DrawContext c, int viewportTop, long now) {
        rounded(c, 37, viewportTop + 80, 266, 158, 22, 0xFF162735);
        rounded(c, 137, viewportTop + 98, 66, 66, 22, 0xFF1D4B63);
        drawVectorGlyph(c, 170, viewportTop + 131);
        c.drawText(textRenderer, Text.literal("Привет. Я VECTOR."), 94, viewportTop + 177,
                0xFFF2F7FB, true);
        c.drawText(textRenderer, Text.literal("О чём поговорим?"), 101, viewportTop + 194,
                0xFF9BB5C5, false);
        float pulse = 0.5f + 0.5f * (float)Math.sin(now / 500.0);
        int alpha = 90 + Math.round(pulse * 90);
        rounded(c, 146, viewportTop + 220, 48, 3, 2, (alpha << 24) | 0x0075DFFF);
    }

    private void drawVectorGlyph(DrawContext c, int centerX, int centerY) {
        rounded(c, centerX - 8, centerY - 8, 16, 16, 6, 0xFF0E1D2A);
        c.fill(centerX - 1, centerY - 6, centerX + 2, centerY + 6, 0xFF8CEBFF);
        c.fill(centerX - 6, centerY - 1, centerX + 6, centerY + 2, 0xFF8CEBFF);
        c.fill(centerX - 5, centerY - 5, centerX - 2, centerY - 2, 0xFFEAFBFF);
        c.fill(centerX + 3, centerY + 3, centerX + 6, centerY + 6, 0xFF3B9DBE);
    }

    private void drawSignal(DrawContext c, int x, int y) {
        for (int i = 0; i < 4; i++) {
            int h = 3 + i * 2;
            c.fill(x + i * 4, y + 10 - h, x + i * 4 + 2, y + 10, 0xFFEAF4F8);
        }
    }

    private void drawBattery(DrawContext c, int x, int y) {
        rounded(c, x, y, 22, 11, 3, 0xFFEAF4F8);
        rounded(c, x + 2, y + 2, 16, 7, 2, 0xFF5FD5A4);
        c.fill(x + 22, y + 3, x + 24, y + 8, 0xFFEAF4F8);
    }

    private void drawSmallButton(DrawContext c, int x, int y, int w, int h, String label,
                                 double mouseX, double mouseY) {
        double localMouseX = (mouseX - phoneX) / phoneScale;
        double localMouseY = (mouseY - phoneY) / phoneScale;
        boolean hover = inside(localMouseX, localMouseY, x, y, x + w, y + h);
        rounded(c, x, y, w, h, 9, hover ? 0xFF33576A : 0xFF1A2B38);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal(label), x + w / 2, y + 8,
                hover ? 0xFFFFFFFF : 0xFFB4C8D4);
    }

    private void drawSendGlyph(DrawContext c, int x, int y, int color) {
        c.fill(x - 7, y - 1, x + 7, y + 2, color);
        c.fill(x + 2, y - 6, x + 8, y, color);
        c.fill(x + 2, y + 1, x + 8, y + 7, color);
    }

    private void drawCloseAffordance(DrawContext c) {
        // A subtle side highlight makes the slide-out edge easy to grab visually.
        c.fill(BASE_WIDTH - 3, 225, BASE_WIDTH - 1, 365, 0x5577CFEA);
    }

    private void rounded(DrawContext c, int x, int y, int w, int h, int radius, int color) {
        int r = Math.min(radius, Math.min(w, h) / 2);
        for (int row = 0; row < h; row++) {
            int inset = 0;
            if (row < r) inset = r - 1 - (int)Math.floor(Math.sqrt(r * r - (r - row - 0.5) * (r - row - 0.5)));
            else if (row >= h - r) {
                int d = row - (h - r);
                inset = r - 1 - (int)Math.floor(Math.sqrt(r * r - (d + 0.5) * (d + 0.5)));
            }
            c.fill(x + inset, y + row, x + w - inset, y + row + 1, color);
        }
    }

    private boolean inside(double x, double y, double left, double top, double right, double bottom) {
        return x >= left && x <= right && y >= top && y <= bottom;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || closing) return true;
        double localX = (mouseX - phoneX) / phoneScale;
        double localY = (mouseY - phoneY) / phoneScale;
        if (!inside(mouseX, mouseY, phoneX, phoneY,
                phoneX + BASE_WIDTH * phoneScale, phoneY + BASE_HEIGHT * phoneScale)) {
            beginClose();
            return true;
        }
        if (inside(localX, localY, 296, 55, 320, 80)) {
            beginClose();
            return true;
        }
        if (inside(localX, localY, 268, 55, 292, 80)) {
            if (requestPending) return true;
            if (VectorPhoneChatStore.clear()) {
                refreshMessages();
                scrollOffset = 0;
                status = "Новый диалог";
                VectorToastHud.show("VECTOR", "История телефонного чата очищена.");
            } else {
                status = "Не удалось очистить историю.";
            }
            return true;
        }
        if (inside(localX, localY, 20, 512, 268, 560)) {
            inputFocused = true;
            return true;
        }
        if (inside(localX, localY, 273, 519, 311, 553)) {
            inputFocused = true;
            sendMessage();
            return true;
        }
        if (inside(localX, localY, 142, 580, 198, 584)) {
            beginClose();
            return true;
        }
        inputFocused = false;
        return true;
    }

    private void sendMessage() {
        if (requestPending || input.isBlank()) return;
        String outgoing = input.trim();
        input = "";
        inputFocused = true;
        String context = VectorPhoneChatStore.buildRecentContext(16, 8000);
        if (!VectorPhoneChatStore.append("user", outgoing)) {
            status = "Не удалось сохранить сообщение.";
            return;
        }
        refreshMessages();
        requestPending = true;
        status = "VECTOR формирует ответ";
        scrollOffset = 0;
        AIService.askPhoneChat(outgoing, context, answer -> {
            MinecraftClient current = MinecraftClient.getInstance();
            if (current != null) current.execute(() -> {
                VectorPhoneChatStore.append("assistant", answer);
                refreshMessages();
                requestPending = false;
                scrollOffset = 0;
                status = "Ответ получен";
            });
        }, error -> {
            MinecraftClient current = MinecraftClient.getInstance();
            if (current != null) current.execute(() -> {
                VectorPhoneChatStore.append("error", "Не удалось получить ответ: " + error);
                refreshMessages();
                requestPending = false;
                scrollOffset = 0;
                status = "Ошибка соединения";
            });
        });
    }

    private void beginClose() {
        if (closing) return;
        closing = true;
        closingAt = System.currentTimeMillis();
        inputFocused = false;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (!inputFocused || Character.isISOControl(chr) || input.length() >= 4000) return true;
        input += chr;
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            beginClose();
            return true;
        }
        if (!inputFocused) return true;
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            sendMessage();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (!input.isEmpty()) input = input.substring(0, input.length() - 1);
            return true;
        }
        if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_A) {
            input = "";
            return true;
        }
        if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_V && client != null) {
            String clipboard = client.keyboard.getClipboard();
            if (clipboard != null) {
                int remaining = 4000 - input.length();
                if (remaining > 0) input += clipboard.replace("\r", "").substring(0,
                        Math.min(remaining, clipboard.replace("\r", "").length()));
            }
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        scrollOffset = MathHelper.clamp(scrollOffset + (float)(verticalAmount * 34.0),
                0f, cachedScrollMaximum);
        return true;
    }

    @Override
    public void close() {
        beginClose();
    }

    private static float easeOutCubic(float value) {
        float inv = 1f - value;
        return 1f - inv * inv * inv;
    }
}
