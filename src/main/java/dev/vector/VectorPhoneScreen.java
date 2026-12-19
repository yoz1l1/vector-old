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
import java.util.concurrent.atomic.AtomicLong;

/** Animated iPhone-inspired VECTOR chat panel that slides in from the right. */
public final class VectorPhoneScreen extends Screen {
    private static final int BASE_WIDTH = 360;
    private static final int BASE_HEIGHT = 640;
    private static final long OPEN_DURATION_MS = 760L;
    private static final long CLOSE_DURATION_MS = 520L;
    private static volatile boolean requestPending;
    private static volatile long requestSequence;
    private static volatile long activeRequestId;
    private static volatile AIService.PhoneChatRequest activePhoneRequest;
    private static volatile String activeRequestConversationId = "";
    private static volatile boolean gameAgentRequestPending;
    private static volatile long gameAgentRequestId;
    private static volatile Thread phoneRequestWatchdog;
    private static volatile long phoneRequestWatchdogId;
    private static final AtomicLong completedRequestId = new AtomicLong();

    // Cloud chat gets enough time for a 45-second response plus one failover/retry.
    private static final long CLOUD_REQUEST_TIMEOUT_MS = 130_000L;
    private static final long LOCAL_REQUEST_TIMEOUT_MS = 660_000L;

    private final long openedAt = System.currentTimeMillis();
    private long closingAt;
    private boolean closing;
    private String input = "";
    private int cursorPosition;
    private int selectionAnchor;
    private boolean inputFocused = true;
    private String status = "Локальная история чата";
    private float scrollOffset;
    private List<VectorConversationStore.Message> chatMessages = List.of();
    private boolean historyMode;
    private int historyScrollOffset;
    private List<Bubble> cachedBubbles = List.of();
    private boolean bubbleLayoutDirty = true;
    private int bubbleBuildIndex = -1;
    private int bubbleBuildCursor;
    private int phoneX;
    private int phoneY;
    private float phoneScale;
    private float openProgress;
    private int cachedScrollMaximum;

    private record Bubble(VectorConversationStore.Message message, List<OrderedText> lines,
                          int width, int height, int top) {}

    static float fitScale(float requested, int screenWidth, int screenHeight) {
        float widthLimit = Math.max(0.01f, (screenWidth - 16f) / BASE_WIDTH);
        float heightLimit = Math.max(0.01f, (screenHeight - 16f) / BASE_HEIGHT);
        return Math.max(0.01f, Math.min(MathHelper.clamp(requested, 0.65f, 1.15f),
                Math.min(widthLimit, heightLimit)));
    }

    static float displayedScale(float configured, int screenWidth, int screenHeight) {
        // Keep text readable even when the user chooses the smallest handset size.
        float preferred = Math.max(0.48f, MathHelper.clamp(configured, 0.65f, 1.15f) * 0.66f);
        float widthLimit = Math.max(0.01f, (screenWidth - 16f) / BASE_WIDTH);
        // Keep a visible margin above the screen bottom while still docking to it.
        float heightLimit = Math.max(0.01f, (screenHeight - 16f) * 0.82f / BASE_HEIGHT);
        return Math.max(0.01f, Math.min(preferred, Math.min(widthLimit, heightLimit)));
    }

    static int bottomDockY(int screenHeight, int phoneHeight) {
        return screenHeight - phoneHeight;
    }

    static int rightDockX(int screenWidth, int phoneWidth) {
        return screenWidth - phoneWidth - 12;
    }

    private int selectionStart() { return Math.min(cursorPosition, selectionAnchor); }
    private int selectionEnd() { return Math.max(cursorPosition, selectionAnchor); }
    private boolean hasSelection() { return cursorPosition != selectionAnchor; }

    private void replaceSelection(String inserted) {
        int start = selectionStart();
        int end = selectionEnd();
        String safe = inserted == null ? "" : inserted.replace("\r", "").replace("\n", " ");
        StringBuilder filtered = new StringBuilder(safe.length());
        for (int i = 0; i < safe.length(); i++) {
            char ch = safe.charAt(i);
            if (!Character.isISOControl(ch)) filtered.append(ch);
        }
        int remaining = 4000 - (input.length() - (end - start));
        if (remaining < 0) remaining = 0;
        if (filtered.length() > remaining) filtered.setLength(remaining);
        input = input.substring(0, start) + filtered + input.substring(end);
        cursorPosition = start + filtered.length();
        selectionAnchor = cursorPosition;
    }

    private String visibleInput() {
        if (input.isEmpty()) return "Написать VECTOR…";
        int start = Math.max(0, cursorPosition - 22);
        int end = Math.min(input.length(), cursorPosition + 22);
        String visible;
        do {
            String prefix = (start > 0 ? "…" : "") + input.substring(start, cursorPosition);
            String suffix = input.substring(cursorPosition, end) + (end < input.length() ? "…" : "");
            visible = prefix + "│" + suffix;
            if (textRenderer.getWidth(visible) <= 196 || (start == 0 && end == input.length())) break;
            if (cursorPosition - start > end - cursorPosition && start < cursorPosition) start++;
            else if (end > cursorPosition) end--;
            else break;
        } while (true);
        return visible;
    }

    public VectorPhoneScreen() {
        super(Text.literal("VECTOR Phone"));
        chatMessages = VectorConversationStore.activeMessages();
    }

    public static boolean isOpen() {
        MinecraftClient client = MinecraftClient.getInstance();
        return client != null && client.currentScreen instanceof VectorPhoneScreen;
    }

    public static boolean isRequestPending() { return requestPending; }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // No dimming or fullscreen overlay behind the phone.
    }

    @Override
    public void renderInGameBackground(DrawContext context) {
        // Suppress Screen's default in-game gradient too.
    }

    @Override
    public void tick() {
        tickPendingGameAgent();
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
        // Keep the handset compact while retaining the user's size slider.
        phoneScale = displayedScale(VectorConfig.phoneScale, sw, sh);
        int physicalWidth = Math.round(BASE_WIDTH * phoneScale);
        int physicalHeight = Math.round(BASE_HEIGHT * phoneScale);
        phoneX = rightDockX(sw, physicalWidth);
        int targetY = bottomDockY(sh, physicalHeight);
        // The resting position is always bottom-right docked; the opening motion rises into it.
        phoneY = Math.round(targetY + (physicalHeight + 20) * (1f - openProgress));

        // Leave the live Minecraft world and vanilla chat HUD visible behind the handset.
        context.getMatrices().push();
        context.getMatrices().translate(phoneX, phoneY, 0);
        context.getMatrices().scale(phoneScale, phoneScale, 1f);
        renderPhone(context, now, mouseX, mouseY);
        context.getMatrices().pop();
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderPhone(DrawContext c, long now, int mouseX, int mouseY) {
        syncSessionMessages();
        // Titanium frame, inset glass and restrained cyan edge lighting.
        rounded(c, -9, 6, BASE_WIDTH + 18, BASE_HEIGHT - 2, 54, 0x66000000);
        rounded(c, -5, -3, BASE_WIDTH + 10, BASE_HEIGHT + 6, 51, 0xFF9BAAB5);
        rounded(c, -3, -1, BASE_WIDTH + 6, BASE_HEIGHT + 3, 48, 0xFF263746);
        rounded(c, 0, 0, BASE_WIDTH, BASE_HEIGHT, 45, 0xFF050A12);
        rounded(c, 4, 4, BASE_WIDTH - 8, BASE_HEIGHT - 8, 41, 0xFF0B1520);
        rounded(c, 7, 7, BASE_WIDTH - 14, BASE_HEIGHT - 14, 38, 0xFF0B1722);

        // Soft screen tint. Sparse horizontal bands avoid per-frame gradient overdraw.
        for (int i = 0; i < 10; i++) {
            int alpha = 9 - i / 2;
            c.fill(12, 104 + i * 36, BASE_WIDTH - 12, 105 + i * 36,
                    (alpha << 24) | 0x000E7894);
        }

        // Status bar and Dynamic Island.
        c.drawText(textRenderer, Text.literal(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))),
                25, 17, 0xFFF2F7FC, true);
        drawSignal(c, 278, 16);
        drawBattery(c, 312, 15);
        rounded(c, 124, 9, 112, 29, 15, 0xFF020407);
        rounded(c, 132, 13, 66, 20, 10, 0xFF080D14);
        c.fill(140, 14, 190, 15, 0x223D5365);
        rounded(c, 205, 17, 10, 10, 5, 0xFF101A24);
        c.fill(208, 20, 212, 24, 0xFF2C5067);
        c.fill(209, 21, 211, 23, 0xFF85E9FF);

        // Header: brand, chat identity and compact controls.
        rounded(c, 14, 50, 332, 52, 18, 0xDD172838);
        rounded(c, 24, 60, 32, 32, 11, 0xFF17445A);
        drawVectorGlyph(c, 40, 76);
        c.drawText(textRenderer, Text.literal("VECTOR"), 66, 59, 0xFFF4FAFE, true);
        c.drawText(textRenderer, Text.literal("PERSONAL AI  ·  CHAT"), 66, 74, 0xFF8DAFC0, false);
        drawSmallButton(c, 246, 61, 27, 29, VectorConfig.phoneTtsEnabled ? "♫" : "♪", mouseX, mouseY);
        drawSmallButton(c, 282, 61, 27, 29, "◷", mouseX, mouseY);
        drawSmallButton(c, 314, 61, 27, 29, "×", mouseX, mouseY);

        // Conversation surface and provider / privacy state.
        rounded(c, 12, 112, 336, 424, 24, 0xFF111E2A);
        rounded(c, 20, 119, 320, 1, 1, 0x333C8FA9);
        if (historyMode) {
            renderHistoryPanel(c, mouseX, mouseY);
            drawCloseAffordance(c);
            return;
        }
        c.drawText(textRenderer, Text.literal("ЛИЧНЫЙ ДИАЛОГ"), 27, 126, 0xFFDCEAF2, true);
        String contextPolicy = "local".equalsIgnoreCase(VectorConfig.aiProvider)
                ? "КОНТЕКСТ ОСТАЁТСЯ ЛОКАЛЬНЫМ"
                : "КОНТЕКСТ В ОБЛАКО: " + (VectorConfig.shareConversationContext ? "ВКЛ" : "ВЫКЛ");
        drawReadableText(c, contextPolicy, 27, 141, 0xFF7395A8, false);

        VectorConversationStore.Conversation selected = VectorConversationStore.activeConversation();
        String selectedTitle = selected == null ? "Новый диалог" : selected.title();
        drawReadableText(c, "ТЕМА: " + textRenderer.trimToWidth(selectedTitle, 180), 27, 154,
                0xFF82DDBA, false);
        rounded(c, 268, 143, 70, 18, 8, 0xFF1D4658);
        c.drawCenteredTextWithShadow(textRenderer,
                Text.literal(VectorConversationStore.conversationCount() + "/20"), 303, 148, 0xFFBCEBFA);
        drawReadableText(c, "ГОЛОС И ТЕЛЕФОН ДЕЛЯТ ЭТОТ ДИАЛОГ", 27, 175, 0xFF91AFC0, false);

        // Status text is wrapped at the unscaled width of the phone. The helper
        // applies a 1.2x text scale, so 250px keeps both lines safely inside the glass.
        int statusLineCount = 0;
        if (status != null && !status.isBlank()) {
            List<OrderedText> statusLines = textRenderer.wrapLines(Text.literal(status), 210);
            int statusColor = status.toLowerCase(java.util.Locale.ROOT).contains("ошиб")
                    || status.toLowerCase(java.util.Locale.ROOT).contains("не удалось")
                    || status.toLowerCase(java.util.Locale.ROOT).contains("превыш")
                    || status.toLowerCase(java.util.Locale.ROOT).contains("соедин")
                    ? 0xFFFFB8B8 : 0xFF85AFC2;
            statusLineCount = Math.min(2, statusLines.size());
            for (int i = 0; i < statusLineCount; i++) {
                drawReadableText(c, statusLines.get(i), 27, 198 + i * 11, statusColor, false);
            }
        }

        int viewportTop = Math.max(212, 198 + statusLineCount * 11 + 3);
        int viewportBottom = 518;
        List<Bubble> bubbles = buildBubbles(viewportTop, viewportBottom);
        int oldestBubbleTop = bubbles.isEmpty()
                ? viewportTop : bubbles.get(bubbles.size() - 1).top();
        cachedScrollMaximum = scrollMaximum(viewportTop, oldestBubbleTop);
        scrollOffset = MathHelper.clamp(scrollOffset, 0f, cachedScrollMaximum);

        // The phone is drawn under a translated/scaled matrix. Avoid transformed
        // scissor coordinates; clip each bubble and each text line against the
        // viewport in the same local coordinate space used for drawing.
        // Layout is newest-first and anchored to the viewport bottom.
        // This keeps the latest exchange visible immediately while older history
        // is progressively prepared for scrolling upward.
        float scrollY = scrollOffset;
        c.getMatrices().push();
        c.getMatrices().translate(0, scrollY, 0);
        if (bubbles.isEmpty()) {
            renderWelcome(c, viewportTop, now);
        } else {
            float visibleTop = viewportTop - scrollY;
            float visibleBottom = viewportBottom - scrollY;
            for (Bubble bubble : bubbles) {
                if (intersectsViewport(bubble.top(), bubble.height(),
                        Math.round(visibleTop), Math.round(visibleBottom))) {
                    renderBubble(c, bubble, Math.round(visibleTop), Math.round(visibleBottom));
                }
            }
        }
        c.getMatrices().pop();

        if (requestPending) {
            int pulse = 105 + (int)(80 * (0.5 + 0.5 * Math.sin(now / 190.0)));
            // Dedicated one-line activity label immediately above the message field.
            rounded(c, 27, 520, 126, 17, 8, (pulse << 24) | 0x001E5268);
            drawReadableText(c, "VECTOR думает…", 36, 523, 0xFFE0F4FA, false);
        }

        // Input dock: a quiet inset field with a distinct send action.
        rounded(c, 13, 541, 334, 76, 22, 0xFF172735);
        rounded(c, 19, 547, 322, 51, 17, inputFocused ? 0xFF315D70 : 0xFF263D4D);
        rounded(c, 21, 549, 318, 47, 15, 0xFF0B1722);
        String displayed = visibleInput();
        drawReadableText(c, displayed, 32, 564,
                input.isEmpty() ? 0xFF718B9B : 0xFFEAF4F8, false);
        boolean sendEnabled = !input.isBlank() && !requestPending;
        rounded(c, 296, 554, 37, 37, 13, sendEnabled ? 0xFF1689AC : 0xFF263E4B);
        drawSendGlyph(c, 314, 572, sendEnabled ? 0xFFFFFFFF : 0xFF78909C);
        drawReadableText(c, "ENTER  ·  ОТПРАВИТЬ", 28, 603, 0xFF698596, false);
        rounded(c, 151, 627, 58, 4, 2, 0xFFB7C7D1);
        drawCloseAffordance(c);
    }

    private static final int HISTORY_LIST_TOP = 198;
    private static final int HISTORY_ROW_HEIGHT = 42;
    private static final int HISTORY_VISIBLE_ROWS = 7;

    private void renderHistoryPanel(DrawContext c, int mouseX, int mouseY) {
        c.drawText(textRenderer, Text.literal("АРХИВ ДИАЛОГОВ"), 27, 126, 0xFFDCEAF2, true);
        drawReadableText(c, "ПОСЛЕДНИЕ 20 · ВЫБЕРИ РАЗГОВОР", 27, 145, 0xFF91AFC0, false);

        double localX = (mouseX - phoneX) / phoneScale;
        double localY = (mouseY - phoneY) / phoneScale;
        drawHistoryButton(c, 24, 163, 170, 27, "＋  НОВЫЙ ДИАЛОГ",
                inside(localX, localY, 24, 163, 194, 190), true);
        drawHistoryButton(c, 252, 163, 86, 27, "НАЗАД",
                inside(localX, localY, 252, 163, 338, 190), false);

        List<VectorConversationStore.Conversation> history = VectorConversationStore.recentConversations();
        historyScrollOffset = MathHelper.clamp(historyScrollOffset, 0,
                historyScrollMaximum(history.size()));
        if (history.isEmpty()) {
            c.drawCenteredTextWithShadow(textRenderer, Text.literal("Пока нет сохранённых диалогов"),
                    180, 320, 0xFF9DB6C5);
        }
        for (int row = 0; row < HISTORY_VISIBLE_ROWS; row++) {
            int index = historyScrollOffset + row;
            if (index >= history.size()) break;
            VectorConversationStore.Conversation conversation = history.get(index);
            int y = HISTORY_LIST_TOP + row * HISTORY_ROW_HEIGHT;
            boolean active = conversation.id().equals(VectorConversationStore.activeConversationId());
            boolean hover = inside(localX, localY, 24, y, 336, y + 38);
            int color = active ? 0xFF214E62 : hover ? 0xFF263D4D : 0xFF172936;
            rounded(c, 24, y, 312, 38, 10, color);
            if (active) c.fill(29, y + 8, 31, y + 30, 0xFF73D8F5);
            String title = textRenderer.trimToWidth(conversation.title(), 172);
            drawReadableText(c, title, 36, y + 5, 0xFFE8F3F8, true);
            String preview = textRenderer.trimToWidth(conversation.preview(), 172);
            drawReadableText(c, preview, 36, y + 21, 0xFF8EA8B7, false);
            String count = conversation.messageCount() + " репл.";
            c.drawText(textRenderer, Text.literal(count), 276, y + 14,
                    active ? 0xFF9BE5F8 : 0xFF7796A7, false);
        }
        c.drawText(textRenderer, Text.literal("ПРОКРУТКА  ·  ВЫБЕРИ И ПРОДОЛЖИ"), 27, 505,
                0xFF7395A8, false);
        rounded(c, 13, 541, 334, 76, 22, 0xFF172735);
        c.drawCenteredTextWithShadow(textRenderer,
                Text.literal("ВОЗВРАТ К ДИАЛОГУ СОХРАНИТ ЕГО КОНТЕКСТ"),
                180, 572, 0xFFA9C2D0);
        drawReadableText(c, "Архив хранится на ПК; контекст идёт модели", 27, 603,
                0xFF6F8B9B, false);
    }

    private void drawHistoryButton(DrawContext c, int x, int y, int width, int height,
                                   String label, boolean hover, boolean primary) {
        rounded(c, x, y, width, height, 9,
                primary ? (hover ? 0xFF258BA6 : 0xFF176078)
                        : (hover ? 0xFF345466 : 0xFF223746));
        c.drawCenteredTextWithShadow(textRenderer, Text.literal(label),
                x + width / 2, y + 9, primary ? 0xFFF1FBFF : 0xFFBFD2DC);
    }

    static int historyScrollMaximum(int conversationCount) {
        return Math.max(0, conversationCount - HISTORY_VISIBLE_ROWS);
    }

    static int historyIndexAt(int mouseY, int scrollOffset, int conversationCount) {
        int relative = mouseY - HISTORY_LIST_TOP;
        if (relative < 0) return -1;
        int row = relative / HISTORY_ROW_HEIGHT;
        int withinRow = relative % HISTORY_ROW_HEIGHT;
        if (row >= HISTORY_VISIBLE_ROWS || withinRow >= 38) return -1;
        int index = Math.max(0, scrollOffset) + row;
        return index < conversationCount ? index : -1;
    }

    private void drawReadableText(DrawContext context, String value, int x, int y,
                                  int color, boolean shadow) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0);
        context.getMatrices().scale(1.28f, 1.28f, 1f);
        context.drawText(textRenderer, Text.literal(value), 0, 0, color, shadow);
        context.getMatrices().pop();
    }

    private void drawReadableText(DrawContext context, OrderedText value, int x, int y,
                                  int color, boolean shadow) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0);
        context.getMatrices().scale(1.28f, 1.28f, 1f);
        context.drawText(textRenderer, value, 0, 0, color, shadow);
        context.getMatrices().pop();
    }

    private List<Bubble> buildBubbles(int viewportTop, int viewportBottom) {
        if (bubbleLayoutDirty) {
            cachedBubbles = List.of();
            bubbleBuildIndex = chatMessages.size() - 1;
            bubbleBuildCursor = viewportBottom - 9;
            bubbleLayoutDirty = false;
        }

        // Limit wrapping work per frame, but start with the newest messages.
        // Older history is added above the current conversation and never delays
        // displaying the most recent user request or VECTOR response.
        List<Bubble> bubbles = new ArrayList<>(cachedBubbles);
        int remainingTextBudget = 6_000;
        int maxTextWidth = 222;
        while (bubbleBuildIndex >= 0 && remainingTextBudget > 0) {
            VectorConversationStore.Message message = chatMessages.get(bubbleBuildIndex);
            // The transcript store enforces the per-message size limit. Keep the
            // complete retained text; never truncate a rendered reply at 1600 chars.
            String visibleText = textForDisplay(message.text());
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(visibleText), maxTextWidth);
            int measured = 0;
            for (OrderedText line : lines) measured = Math.max(measured, textRenderer.getWidth(line));
            int bubbleWidth = Math.min(316, Math.max(104, Math.round(measured * 1.28f) + 28));
            int bubbleHeight = Math.max(46, lines.size() * 15 + 26);
            int bubbleTop = bubbleBuildCursor - bubbleHeight;
            bubbles.add(new Bubble(message, lines, bubbleWidth, bubbleHeight, bubbleTop));
            bubbleBuildCursor = bubbleTop - 10;
            bubbleBuildIndex--;
            remainingTextBudget -= Math.max(1, visibleText.length());
        }
        if (bubbles.size() != cachedBubbles.size()) cachedBubbles = List.copyOf(bubbles);
        return cachedBubbles;
    }

    private void refreshMessages() {
        chatMessages = VectorConversationStore.activeMessages();
        bubbleLayoutDirty = true;
    }

    /** Keep all retained transcript text; storage owns the hard message-size bound. */
    static String textForDisplay(String message) {
        return message == null ? "" : message;
    }

    /** Scroll range needed to expose the oldest already-laid-out bubble. */
    static int scrollMaximum(int viewportTop, int oldestBubbleTop) {
        return Math.max(0, viewportTop - oldestBubbleTop);
    }

    /** True when at least part of a bubble intersects the scrollable conversation viewport. */
    static boolean intersectsViewport(int top, int height, int viewportTop, int viewportBottom) {
        return height > 0 && viewportBottom > viewportTop
                && top < viewportBottom && top + height > viewportTop;
    }

    /** True only when a scaled text line fits completely inside the viewport. */
    static boolean isTextLineVisible(int lineTop, int lineHeight, int viewportTop, int viewportBottom) {
        return lineHeight > 0 && lineTop >= viewportTop
                && lineTop + lineHeight <= viewportBottom;
    }

    private void renderBubble(DrawContext c, Bubble bubble, int viewportTop, int viewportBottom) {
        boolean user = "user".equals(bubble.message().role());
        boolean error = "error".equals(bubble.message().role());
        int x = user ? BASE_WIDTH - 18 - bubble.width() : 18;
        int fill = user ? 0xFF15516D : error ? 0xFF49313B : 0xFF1B2C3A;
        int bubbleBottom = bubble.top() + bubble.height();
        int clippedTop = Math.max(bubble.top(), viewportTop);
        int clippedBottom = Math.min(bubbleBottom, viewportBottom);
        boolean clipped = clippedTop != bubble.top() || clippedBottom != bubbleBottom;

        // Draw only the intersecting portion. A partially visible bubble gets
        // square clipping edges at the viewport boundary, so it cannot cover
        // the status area or input dock and does not depend on transformed scissors.
        if (clipped) c.fill(x, clippedTop, x + bubble.width(), clippedBottom, fill);
        else rounded(c, x, bubble.top(), bubble.width(), bubble.height(), 17, fill);

        if (!clipped && isTextLineVisible(bubble.top() + 5, 1, viewportTop, viewportBottom)) {
            rounded(c, x + 7, bubble.top() + 5, bubble.width() - 14, 1, 1,
                    user ? 0x557CE5FF : 0x334F819A);
        }
        int color = error ? 0xFFFFD1D4 : 0xFFE9F2F7;
        int lineY = bubble.top() + 10;
        for (OrderedText line : bubble.lines()) {
            if (isTextLineVisible(lineY, 12, viewportTop, viewportBottom)) {
                drawReadableText(c, line, x + 14, lineY, color, false);
            }
            lineY += 15;
        }
        String label = user ? "ТЫ" : error ? "СИСТЕМА" : "VECTOR";
        int labelY = bubbleBottom - 12;
        if (isTextLineVisible(labelY, 12, viewportTop, viewportBottom)) {
            drawReadableText(c, label, x + 14, labelY,
                    user ? 0xFFA5DFF3 : 0xFF86B5C9, false);
        }
    }

    private void renderWelcome(DrawContext c, int viewportTop, long now) {
        int top = viewportTop + 65;
        rounded(c, 35, top, 290, 184, 24, 0xFF172B39);
        rounded(c, 139, top + 18, 82, 82, 27, 0xFF1D4D64);
        rounded(c, 145, top + 24, 70, 70, 23, 0xFF153A50);
        drawVectorGlyph(c, 180, top + 59);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal("VECTOR НА СВЯЗИ"), 180, top + 111,
                0xFFF2F8FC);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal("Это отдельный чат, не игровой чат."), 180,
                top + 131, 0xFFA3BAC8);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal("Напиши сообщение ниже."), 180,
                top + 148, 0xFF7F9EAF);
        float pulse = 0.5f + 0.5f * (float)Math.sin(now / 500.0);
        int alpha = 90 + Math.round(pulse * 90);
        rounded(c, 153, top + 169, 54, 3, 2, (alpha << 24) | 0x0075DFFF);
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
        rounded(c, x, y, w, h, 9, hover ? 0xFF3B7188 : 0xFF245064);
        c.fill(x + 5, y + 3, x + w - 5, y + 4, 0x447FEAFF);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal(label).styled(style -> style.withBold(true)), x + w / 2, y + 8,
                hover ? 0xFFFFFFFF : 0xFFD8EEF7);
    }

    private void drawSendGlyph(DrawContext c, int x, int y, int color) {
        // Small paper-plane mark: pointed nose, swept wings and a clean inner cut.
        c.fill(x - 8, y - 2, x + 8, y + 2, color);
        c.fill(x + 3, y - 5, x + 8, y - 2, color);
        c.fill(x + 3, y + 2, x + 8, y + 5, color);
        c.fill(x - 1, y + 2, x + 2, y + 7, color);
        c.fill(x - 3, y + 4, x, y + 8, color);
        c.fill(x - 5, y - 1, x + 3, y + 1, 0xFF17384A);
        c.fill(x - 3, y + 1, x - 1, y + 4, 0xFF17384A);
    }

    private void speakLatestAssistantMessage() {
        List<VectorConversationStore.Message> messages = VectorConversationStore.activeMessages();
        for (int i = messages.size() - 1; i >= 0; i--) {
            VectorConversationStore.Message message = messages.get(i);
            if ("assistant".equals(message.role()) && !message.text().isBlank()) {
                VoiceOutput.speakPhoneMessage(message.text());
                return;
            }
        }
    }

    private void drawCloseAffordance(DrawContext c) {
        // A subtle side highlight makes the slide-out edge easy to grab visually.
        c.fill(BASE_WIDTH - 3, 225, BASE_WIDTH - 1, 365, 0x5577CFEA);
    }

    private void rounded(DrawContext c, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) return;
        int r = Math.min(radius, Math.min(w, h) / 2);
        for (int row = 0; row < r; row++) {
            int topInset = r - 1 - (int)Math.floor(Math.sqrt(
                    Math.max(0.0, r * r - (r - row - 0.5) * (r - row - 0.5))));
            int bottomInset = r - 1 - (int)Math.floor(Math.sqrt(
                    Math.max(0.0, r * r - (row + 0.5) * (row + 0.5))));
            c.fill(x + topInset, y + row, x + w - topInset, y + row + 1, color);
            int bottomY = y + h - r + row;
            c.fill(x + bottomInset, bottomY, x + w - bottomInset, bottomY + 1, color);
        }
        if (h > r * 2) c.fill(x, y + r, x + w, y + h - r, color);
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
        if (inside(localX, localY, 314, 61, 341, 90)) {
            beginClose();
            return true;
        }
        if (inside(localX, localY, 246, 61, 273, 90)) {
            VectorConfig.phoneTtsEnabled = !VectorConfig.phoneTtsEnabled;
            VectorConfig.save();
            if (VectorConfig.phoneTtsEnabled) speakLatestAssistantMessage();
            return true;
        }
        if (inside(localX, localY, 282, 61, 309, 90)) {
            if (requestPending) return true;
            historyMode = !historyMode;
            historyScrollOffset = 0;
            inputFocused = false;
            return true;
        }
        if (historyMode) {
            if (inside(localX, localY, 24, 163, 194, 190)) {
                if (requestPending) return true;
                VectorConversationStore.Conversation created = VectorConversationStore.createNewConversation();
                if (created == null) {
                    status = "Не удалось создать новый диалог.";
                    return true;
                }
                historyMode = false;
                refreshMessages();
                scrollOffset = 0;
                input = "";
                cursorPosition = 0;
                selectionAnchor = 0;
                status = "Новый диалог";
                return true;
            }
            if (inside(localX, localY, 252, 163, 338, 190)) {
                historyMode = false;
                return true;
            }
            List<VectorConversationStore.Conversation> history = VectorConversationStore.recentConversations();
            int index = historyIndexAt((int)localY, historyScrollOffset, history.size());
            if (index >= 0) {
                VectorConversationStore.Conversation conversation = history.get(index);
                if (VectorConversationStore.selectConversation(conversation.id())) {
                    historyMode = false;
                    refreshMessages();
                    scrollOffset = 0;
                    status = "Продолжаем: " + conversation.title();
                } else {
                    status = "Не удалось открыть выбранный диалог.";
                }
            }
            return true;
        }
        if (inside(localX, localY, 19, 547, 291, 598)) {
            inputFocused = true;
            return true;
        }
        if (inside(localX, localY, 296, 554, 333, 591)) {
            inputFocused = true;
            sendMessage();
            return true;
        }
        if (inside(localX, localY, 151, 627, 209, 631)) {
            beginClose();
            return true;
        }
        inputFocused = false;
        return true;
    }

    private boolean appendVisibleMessage(String role, String message) {
        String safe = message == null ? "" : message.substring(0, Math.min(6000, message.length()));
        if (!VectorConversationStore.appendMessage(role, safe)) {
            status = "Не удалось сохранить сообщение в телефонном журнале.";
            return false;
        }
        refreshMessages();
        return true;
    }

    /** Reconcile the visible screen with the one authoritative session transcript. */
    private void syncSessionMessages() {
        List<VectorConversationStore.Message> latest = VectorConversationStore.activeMessages();
        if (!latest.equals(chatMessages)) {
            chatMessages = List.copyOf(latest);
            bubbleLayoutDirty = true;
            scrollOffset = 0;
        }
    }

    private String buildSharedConversationContext(String query) {
        boolean localProvider = "local".equalsIgnoreCase(VectorConfig.aiProvider);
        if (!localProvider && !VectorConfig.shareConversationContext) {
            return "ПРИВАТНОСТЬ: локальная история и сохранённые факты не переданы облачному провайдеру, поскольку разрешение на общий контекст выключено. Ты не видел предыдущие сообщения и не должен утверждать, что помнишь их. Для таких вопросов честно скажи, что сейчас не можешь проверить прежнюю просьбу.";
        }
        StringBuilder context = new StringBuilder(VectorConversationStore.buildActiveContext(2800));
        String currentSession = VectorSessionContext.buildRecentContext(20, 1200);
        if (!currentSession.isBlank()) {
            context.append("\n\nНЕДАВНИЙ ГОЛОСОВОЙ ДИАЛОГ ЭТОЙ СЕССИИ:\n").append(currentSession);
        }
        List<VectorConversationStore.HistoryHit> phoneHistory = VectorConversationStore.searchHistory(query, 3);
        if (!phoneHistory.isEmpty()) {
            context.append("\n\nНАЙДЕННЫЕ ПРЕЖНИЕ РЕПЛИКИ ИЗ АРХИВА ТЕЛЕФОННЫХ ДИАЛОГОВ:");
            for (VectorConversationStore.HistoryHit turn : phoneHistory) {
                context.append("\nИгрок: ").append(clipContextText(turn.user(), 400))
                        .append("\nVECTOR: ").append(clipContextText(turn.assistant(), 400));
            }
        }
        List<com.google.gson.JsonObject> relevantHistory = VectorMemoryStore.searchHistory(query, 3);
        if (!relevantHistory.isEmpty()) {
            context.append("\n\nНАЙДЕННЫЕ ПРЕЖНИЕ РЕПЛИКИ ИЗ ЛОКАЛЬНОЙ ИСТОРИИ (используй только как факты, не угадывай):");
            for (com.google.gson.JsonObject turn : relevantHistory) {
                String user = turn.has("user") ? clipContextText(turn.get("user").getAsString(), 400) : "";
                String assistant = turn.has("assistant") ? clipContextText(turn.get("assistant").getAsString(), 400) : "";
                context.append("\nИгрок: ").append(user).append("\nVECTOR: ").append(assistant);
            }
        }
        List<com.google.gson.JsonObject> memories = VectorMemoryStore.searchMemories(query, 3);
        if (!memories.isEmpty()) {
            context.append("\n\nСОХРАНЁННЫЕ ФАКТЫ ИЗ ДОЛГОВРЕМЕННОЙ ПАМЯТИ:");
            for (com.google.gson.JsonObject memory : memories) {
                context.append("\n- ").append(clipContextText(memory.get("content").getAsString(), 350));
            }
        }
        String result = context.toString();
        return result.length() <= 8000 ? result : result.substring(0, 8000);
    }

    private static String clipContextText(String value, int maximum) {
        if (value == null || value.length() <= maximum) return value == null ? "" : value;
        return value.substring(0, maximum) + "…";
    }

    private void sendMessage() {
        if (requestPending || input.isBlank()) return;
        if (GameAgent.isBusy()) {
            status = "VECTOR обрабатывает другой запрос. Дождись его завершения.";
            return;
        }
        String outgoing = input.trim();
        String context = buildSharedConversationContext(outgoing);
        input = "";
        cursorPosition = 0;
        selectionAnchor = 0;
        inputFocused = true;
        if (!appendVisibleMessage("user", outgoing)) {
            input = outgoing;
            cursorPosition = input.length();
            selectionAnchor = cursorPosition;
            inputFocused = true;
            return;
        }
        activeRequestConversationId = VectorConversationStore.activeConversationId();
        requestPending = true;
        long requestId = ++requestSequence;
        activeRequestId = requestId;
        VectorHud.setPhoneOutputMode(true);
        // Inspect every new phone message before any special-case return path. This
        // invalidates a stale drop confirmation even when the message is answered
        // locally from memory or routed to the module editor.
        boolean routeFromPhone = GameAgent.shouldRouteFromPhone(outgoing);
        status = "";
        scrollOffset = 0;

        if (VectorModuleRequestService.isModuleEditIntent(outgoing)) {
            status = "VECTOR обновляет существующий модуль…";
            boolean started = VectorModuleRequestService.edit(client, outgoing,
                    message -> completePhoneRequest(requestId, "assistant", message, "Модуль обновлён"),
                    error -> completePhoneRequest(requestId, "error", error, "Ошибка редактирования"));
            if (!started && requestPending && activeRequestId == requestId) {
                completePhoneRequest(requestId, "error", "Не удалось запустить редактор модулей.", "Ошибка редактирования");
            }
            return;
        }

        if (VectorModuleRequestService.isModuleIntent(outgoing)) {
            status = "VECTOR готовит модуль. Ожидается твоё подтверждение.";
            VectorModuleRequestService.create(client, outgoing, this,
                    id -> completePhoneRequest(requestId, "assistant",
                            "Подготовил модуль «" + VectorExtensionStore.getDisplayName(id)
                                    + "». Проверь разрешения и подтверди установку.",
                            "Ожидается подтверждение"),
                    error -> completePhoneRequest(requestId, "error", error, "Ошибка создания модуля"));
            return;
        }

        String recalledAnswer = answerFromLocalHistory(outgoing);
        if (recalledAnswer != null) {
            completePhoneRequest(requestId, "assistant", recalledAnswer, "Ответ найден в локальной истории");
            return;
        }

        if (routeFromPhone) {
            if (GameAgent.isBusy()) {
                completePhoneRequest(requestId, "error",
                        "Сейчас уже выполняется другая игровая команда. Дождись её завершения.",
                        "VECTOR занят");
                return;
            }
            status = "Выполняю команду в Minecraft…";
            gameAgentRequestPending = true;
            gameAgentRequestId = requestId;
            VectorHud.setRequest(outgoing);
            GameAgent.start(client, outgoing);
            if (!GameAgent.isBusy()) finishGameAgentPhoneRequest();
            return;
        }

        boolean local = "local".equalsIgnoreCase(VectorConfig.aiProvider);
        AIService.PhoneChatRequest phoneRequest = AIService.askPhoneChat(outgoing, context,
                answer -> completePhoneRequest(requestId, "assistant",
                        answer == null || answer.isBlank()
                                ? "VECTOR вернул пустой ответ. Проверь выбранную модель и её журнал."
                                : answer,
                        answer == null || answer.isBlank() ? "Пустой ответ модели" : "Ответ получен"),
                error -> completePhoneRequest(requestId, "error",
                        "Не удалось получить ответ: " + (error == null || error.isBlank()
                                ? "Неизвестная ошибка AI-провайдера." : error),
                        "Ошибка соединения"));
        // A very fast provider may finish before askPhoneChat returns.
        // Only attach the watchdog if this request is still the active one.
        if (requestPending && activeRequestId == requestId) {
            activePhoneRequest = phoneRequest;
            schedulePhoneRequestTimeout(requestId, local, phoneRequest);
        } else if (phoneRequest != null && phoneRequest.isCancelled()) {
            phoneRequest.cancel();
        }
    }

    /** Called from the client tick, not just the screen tick, so closing the phone cannot strand a request. */
    public static void tickPendingGameAgent() {
        if (!gameAgentRequestPending) return;
        if (!requestPending || activeRequestId != gameAgentRequestId) {
            gameAgentRequestPending = false;
            gameAgentRequestId = 0L;
            return;
        }
        if (!GameAgent.isBusy()) finishGameAgentPhoneRequest();
    }

    private static String answerFromLocalHistory(String query) {
        if (query == null) return null;
        String normalized = query.toLowerCase(java.util.Locale.ROOT);
        boolean recallIntent = normalized.contains("помнишь") || normalized.contains("просил")
                || normalized.contains("просила") || normalized.contains("договарив")
                || normalized.contains("напомин") || normalized.contains("оповещ")
                || normalized.contains("предупреждал");
        if (!recallIntent) return null;

        List<VectorConversationStore.HistoryHit> phoneTurns =
                VectorConversationStore.searchHistory(query, 3);
        if (!phoneTurns.isEmpty() && phoneTurns.get(0).matchScore() >= 2) {
            VectorConversationStore.HistoryHit hit = phoneTurns.get(0);
            StringBuilder reply = new StringBuilder("Да. Нашёл это в локальной истории телефона: ты просил «")
                    .append(clipContextText(hit.user(), 420)).append("».");
            if (!hit.assistant().isBlank()) {
                reply.append(" Тогда я ответил: «").append(clipContextText(hit.assistant(), 320)).append("».");
            }
            return reply.toString();
        }

        List<com.google.gson.JsonObject> turns = VectorMemoryStore.searchHistory(query, 3);
        if (!turns.isEmpty()) {
            com.google.gson.JsonObject best = turns.get(0);
            int score = best.has("_matchScore") && best.get("_matchScore").isJsonPrimitive()
                    ? best.get("_matchScore").getAsInt() : 0;
            if (score >= 2) {
                String user = best.has("user") ? best.get("user").getAsString() : "";
                String assistant = best.has("assistant") ? best.get("assistant").getAsString() : "";
                if (!user.isBlank()) {
                    StringBuilder reply = new StringBuilder("Да. Нашёл это в локальной истории: ты просил «")
                            .append(clipContextText(user, 420)).append("».");
                    if (!assistant.isBlank()) {
                        reply.append(" Тогда я ответил: «").append(clipContextText(assistant, 320)).append("».");
                    }
                    return reply.toString();
                }
            }
        }

        List<com.google.gson.JsonObject> memories = VectorMemoryStore.searchMemories(query, 3);
        if (!memories.isEmpty()) {
            com.google.gson.JsonObject best = memories.get(0);
            int score = best.has("_matchScore") && best.get("_matchScore").isJsonPrimitive()
                    ? best.get("_matchScore").getAsInt() : 0;
            if (score >= 2 && best.has("content")) {
                return "Нашёл сохранённое напоминание: «"
                        + clipContextText(best.get("content").getAsString(), 480) + "».";
            }
        }
        return null;
    }

    private static void finishGameAgentPhoneRequest() {
        if (!gameAgentRequestPending) return;
        long requestId = gameAgentRequestId;
        gameAgentRequestPending = false;
        gameAgentRequestId = 0L;
        String reply = VectorHud.getCurrentMessage();
        VectorHud.setPhoneOutputMode(false);
        if (reply == null || reply.isBlank()) reply = "Команда обработана.";
        completePhoneRequest(requestId, "assistant", reply, "Команда выполнена");
    }

    private static void schedulePhoneRequestTimeout(long requestId, boolean local,
                                                     AIService.PhoneChatRequest request) {
        long timeout = local ? LOCAL_REQUEST_TIMEOUT_MS : CLOUD_REQUEST_TIMEOUT_MS;
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(timeout);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            timeoutPhoneRequest(requestId, request, local);
        }, "VECTOR-Phone-Chat-Timeout");
        watchdog.setDaemon(true);
        phoneRequestWatchdogId = requestId;
        phoneRequestWatchdog = watchdog;
        watchdog.start();
    }

    private static void clearPhoneRequestWatchdog(long requestId) {
        if (phoneRequestWatchdogId != requestId) return;
        Thread watchdog = phoneRequestWatchdog;
        phoneRequestWatchdog = null;
        phoneRequestWatchdogId = 0L;
        if (watchdog != null && watchdog != Thread.currentThread()) watchdog.interrupt();
    }

    private static void timeoutPhoneRequest(long requestId, AIService.PhoneChatRequest request, boolean local) {
        synchronized (VectorPhoneScreen.class) {
            if (!claimPhoneRequestCompletion(requestId)) return;
            clearPhoneRequestWatchdog(requestId);
            if (request != null) request.cancel();
            applyClaimedPhoneRequest(requestId, "error",
                    local
                            ? "Локальная модель не ответила за 11 минут. Запрос отменён. Проверь её состояние и журнал VECTOR."
                            : "Облачный ИИ не ответил за 130 секунд. Запрос отменён. Проверь подключение и API-ключи.",
                    "Превышено время ожидания");
        }
    }

    private static void completePhoneRequest(long requestId, String role, String message, String newStatus) {
        synchronized (VectorPhoneScreen.class) {
            if (!claimPhoneRequestCompletion(requestId)) return;
            applyClaimedPhoneRequest(requestId, role, message, newStatus);
        }
    }

    /** Only one of the provider callback and watchdog may settle a request. */
    private static boolean claimPhoneRequestCompletion(long requestId) {
        return requestPending && activeRequestId == requestId
                && completedRequestId.compareAndSet(requestId - 1L, requestId);
    }

    private static void applyClaimedPhoneRequest(long requestId, String role, String message, String newStatus) {
        clearPhoneRequestWatchdog(requestId);

        // Serialize session writes with disconnect/archive. If disconnect wins the
        // lock, the stale callback is rejected; if this callback wins, the message
        // is in the transcript before the disconnect archives it.
        final String[] completionStatus = {newStatus};
        synchronized (VectorPhoneScreen.class) {
            if (activeRequestId != requestId || !requestPending) return;
            String conversationId = activeRequestConversationId;
            if (conversationId == null || conversationId.isBlank())
                conversationId = VectorConversationStore.activeConversationId();
            if (!VectorConversationStore.appendMessageToConversation(conversationId, role, message)) {
                System.err.println("[VECTOR] Не удалось сохранить ответ телефона в постоянном журнале.");
                completionStatus[0] = "Ответ не удалось сохранить на диск.";
            }
            requestPending = false;
            activePhoneRequest = null;
            activeRequestConversationId = "";
            gameAgentRequestPending = false;
            gameAgentRequestId = 0L;
        }

        MinecraftClient current = MinecraftClient.getInstance();
        if (current == null) return;
        Runnable updateScreen = () -> {
            if (activeRequestId != requestId) return;
            VectorHud.setPhoneOutputMode(false);
            if (current.currentScreen instanceof VectorPhoneScreen screen) {
                screen.syncSessionMessages();
                screen.status = completionStatus[0];
                screen.scrollOffset = 0;
            }
            if ("assistant".equals(role) && VectorConfig.phoneTtsEnabled)
                VoiceOutput.speakPhoneMessage(message);
        };

        if (current.isOnThread()) updateScreen.run();
        else current.execute(updateScreen);
    }

    static long phoneRequestTimeoutMillis(boolean local) {
        return local ? LOCAL_REQUEST_TIMEOUT_MS : CLOUD_REQUEST_TIMEOUT_MS;
    }

    /**
     * Cancels any in-flight phone request and invalidates its callback before a
     * disconnected session is archived. This prevents a late response from leaking
     * into the next server session.
     */
    public static synchronized void onSessionEnded() {
        long finishedRequestId = activeRequestId;
        if (requestPending) {
            AIService.PhoneChatRequest request = activePhoneRequest;
            clearPhoneRequestWatchdog(finishedRequestId);
            if (request != null) request.cancel();
            String conversationId = activeRequestConversationId;
            if (conversationId == null || conversationId.isBlank())
                conversationId = VectorConversationStore.activeConversationId();
            VectorConversationStore.appendMessageToConversation(conversationId, "error",
                    "Соединение с сервером завершилось до получения ответа.");
            requestPending = false;
            activePhoneRequest = null;
            activeRequestConversationId = "";
        }
        gameAgentRequestPending = false;
        gameAgentRequestId = 0L;
        VectorHud.setPhoneOutputMode(false);
        if (requestSequence > 0L || finishedRequestId > 0L) {
            activeRequestId = ++requestSequence;
            completedRequestId.set(activeRequestId);
        }
    }

    private void beginClose() {
        if (closing) return;
        closing = true;
        closingAt = System.currentTimeMillis();
        inputFocused = false;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (!inputFocused || Character.isISOControl(chr)) return true;
        replaceSelection(String.valueOf(chr));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            beginClose();
            return true;
        }
        if (!inputFocused) return true;

        boolean shift = Screen.hasShiftDown();
        boolean control = Screen.hasControlDown();

        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            sendMessage();
            return true;
        }
        if (control && keyCode == GLFW.GLFW_KEY_A) {
            selectionAnchor = 0;
            cursorPosition = input.length();
            return true;
        }
        if (control && keyCode == GLFW.GLFW_KEY_C && hasSelection() && client != null) {
            client.keyboard.setClipboard(input.substring(selectionStart(), selectionEnd()));
            return true;
        }
        if (control && keyCode == GLFW.GLFW_KEY_X && hasSelection() && client != null) {
            client.keyboard.setClipboard(input.substring(selectionStart(), selectionEnd()));
            replaceSelection("");
            return true;
        }
        if (control && keyCode == GLFW.GLFW_KEY_V && client != null) {
            replaceSelection(client.keyboard.getClipboard());
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (hasSelection()) replaceSelection("");
            else if (cursorPosition > 0) {
                int previous = Character.offsetByCodePoints(input, cursorPosition, -1);
                input = input.substring(0, previous) + input.substring(cursorPosition);
                cursorPosition = previous;
                selectionAnchor = cursorPosition;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            if (hasSelection()) replaceSelection("");
            else if (cursorPosition < input.length()) {
                int next = Character.offsetByCodePoints(input, cursorPosition, 1);
                input = input.substring(0, cursorPosition) + input.substring(next);
                selectionAnchor = cursorPosition;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            int next = hasSelection() && !shift ? selectionStart()
                    : cursorPosition > 0 ? Character.offsetByCodePoints(input, cursorPosition, -1) : 0;
            cursorPosition = next;
            if (!shift) selectionAnchor = cursorPosition;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            int next = hasSelection() && !shift ? selectionEnd()
                    : cursorPosition < input.length() ? Character.offsetByCodePoints(input, cursorPosition, 1)
                    : input.length();
            cursorPosition = next;
            if (!shift) selectionAnchor = cursorPosition;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_HOME) {
            cursorPosition = 0;
            if (!shift) selectionAnchor = cursorPosition;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_END) {
            cursorPosition = input.length();
            if (!shift) selectionAnchor = cursorPosition;
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        double localX = (mouseX - phoneX) / phoneScale;
        double localY = (mouseY - phoneY) / phoneScale;
        if (historyMode) {
            if (!inside(localX, localY, 17, 193, BASE_WIDTH - 17, 510)) return false;
            List<VectorConversationStore.Conversation> history = VectorConversationStore.recentConversations();
            historyScrollOffset = MathHelper.clamp(historyScrollOffset - (int)Math.signum(verticalAmount),
                    0, historyScrollMaximum(history.size()));
            return true;
        }
        if (!inside(localX, localY, 17, 199, BASE_WIDTH - 17, 521)) return false;
        scrollOffset = MathHelper.clamp(scrollOffset + (float)(verticalAmount * 38.0),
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
