package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A blocking consent card for a newly generated declarative module.
 * The module remains pending and every permission remains disabled until Accept.
 */
public final class VectorModuleApprovalScreen extends Screen {
    private record Line(String text, int color) {}

    private final Screen parent;
    private final String extensionId;
    private final List<Line> lines = new ArrayList<>();
    private int cardX;
    private int cardY;
    private int cardWidth;
    private int cardHeight;
    private int contentTop;
    private int contentBottom;
    private int contentHeight;
    private float scrollOffset;
    private String title = "Подтверждение модуля";
    private String loadError = "";

    public VectorModuleApprovalScreen(Screen parent, String extensionId) {
        super(Text.literal("Подтверждение модуля VECTOR"));
        this.parent = parent;
        this.extensionId = extensionId;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    protected void init() {
        cardWidth = Math.min(620, width - 28);
        cardHeight = Math.min(570, height - 28);
        cardX = (width - cardWidth) / 2;
        cardY = (height - cardHeight) / 2;
        contentTop = cardY + 112;
        contentBottom = cardY + cardHeight - 62;
        rebuildDetails();
    }

    private void rebuildDetails() {
        lines.clear();
        try {
            if (!VectorExtensionStore.isRegistered(extensionId)
                    || !"pending_approval".equals(VectorExtensionStore.getStatus(extensionId))) {
                loadError = "Этот черновик больше не ожидает подтверждения.";
                addLine(loadError, 0xFFFFA7A7);
                return;
            }
            title = VectorExtensionStore.getDisplayName(extensionId);
            VectorAutomationModuleStore.Rule rule = VectorAutomationModuleStore.loadRule(extensionId);
            addLine("ЧТО БУДЕТ ОТСЛЕЖИВАТЬСЯ", 0xFF78DDF4);
            for (VectorAutomationModuleStore.TriggerCondition trigger : rule.triggers) {
                addLine("• " + describeTrigger(trigger), 0xFFE5EEF4);
            }
            addLine("ЧТО БУДЕТ ДЕЛАТЬ VECTOR", 0xFF78DDF4);
            for (VectorOperationRegistry.OperationCall operation : rule.operations) {
                addLine("• " + describeOperation(operation), 0xFFE5EEF4);
            }
            addLine("ЗАПРАШИВАЕМЫЕ РАЗРЕШЕНИЯ", 0xFFFFD18A);
            Map<String, Boolean> permissions = VectorPermissionStore.getExtensionPermissions(extensionId);
            Map<String, String> descriptions = VectorExtensionStore.getPermissionDescriptions(extensionId);
            if (permissions.isEmpty()) {
                addLine("Модуль не запрашивает дополнительных разрешений.", 0xFFB8CCD9);
            } else {
                for (Map.Entry<String, Boolean> permission : permissions.entrySet()) {
                    addLine("• " + permission.getKey() + " — " + (permission.getValue() ? "уже включено" : "будет включено после принятия"),
                            0xFFFFD18A);
                    String description = descriptions.getOrDefault(permission.getKey(), "Описание не предоставлено.");
                    addLine("  " + description, 0xFFB8CCD9);
                }
            }
            addLine("РЕЖИМ УСЛОВИЙ", 0xFF78DDF4);
            addLine(rule.matchAllTriggers
                    ? "Нужно, чтобы совпали все условия."
                    : "Достаточно совпадения любого одного условия.", 0xFFE5EEF4);
            addLine(rule.fireOnEnter
                    ? "Срабатывает один раз при переходе условий из ложных в истинные."
                    : "Повторная проверка: раз в " + rule.cooldownSeconds + " сек. пока условие совпадает.",
                    0xFFE5EEF4);
            addLine(rule.isChatOnly()
                    ? "Следит за новыми сообщениями после включения. Проверка локальная; текст чата не передаётся ИИ и прошлая история не сканируется."
                    : "Модуль работает на этом клиенте в пределах перечисленных разрешений.",
                    0xFFB8CCD9);
            addLine("Ничего не включится до нажатия «ПРИНЯТЬ». Отказ удалит черновик.", 0xFFB8CCD9);
        } catch (IOException | RuntimeException exception) {
            loadError = exception.getMessage() == null ? "Не удалось прочитать описание модуля." : exception.getMessage();
            addLine("Не удалось проверить модуль: " + loadError, 0xFFFFA7A7);
        }

        int textWidth = cardWidth - 48;
        contentHeight = 0;
        for (Line line : lines) {
            contentHeight += Math.max(1, textRenderer.wrapLines(Text.literal(line.text()), textWidth).size()) * 13;
        }
        scrollOffset = MathHelper.clamp(scrollOffset, 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
    }

    private void addLine(String value, int color) {
        lines.add(new Line(value, color));
    }

    private static String describeTrigger(VectorAutomationModuleStore.TriggerCondition trigger) {
        return switch (trigger.type()) {
            case "hunger_below" -> "уровень голода ниже " + trigger.threshold() + "/20";
            case "health_below" -> "здоровье ниже " + trigger.threshold() + " HP";
            case "health_at_most" -> "здоровье не выше " + trigger.threshold() + " HP";
            case "chat_message_contains" -> "сообщение игрового чата содержит «" + trigger.phrase() + "»";
            case "saturation_below" -> "насыщение ниже " + trigger.threshold();
            default -> trigger.type() + " · порог " + trigger.threshold()
                    + (trigger.itemId() == null ? "" : " · " + trigger.itemId())
                    + (trigger.blockId() == null ? "" : " · " + trigger.blockId())
                    + (trigger.statusEffectId() == null ? "" : " · " + trigger.statusEffectId());
        };
    }

    private static String describeOperation(VectorOperationRegistry.OperationCall operation) {
        return switch (operation.id()) {
            case "player.eat_food" -> "самостоятельно выбрать безопасную еду из инвентаря и есть до полного уровня голода";
            case "hud.notify" -> "показать личное уведомление VECTOR";
            case "hud.actionbar" -> "показать сообщение в action bar";
            case "hud.title" -> "показать заголовок на экране";
            case "hud.subtitle" -> "показать подзаголовок на экране";
            case "chat.send" -> "отправить обычное сообщение в игровой чат: «" + operation.message() + "»";
            case "hud.sound" -> "воспроизвести один из встроенных звуков VECTOR";
            default -> operation.id() + ": " + operation.message();
        };
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        VectorUiStyle.drawBackdrop(context, width, height);
        VectorUiStyle.drawPanel(context, cardX, cardY, cardWidth, cardHeight);
        context.fill(cardX + 18, cardY + 11, cardX + cardWidth - 18, cardY + 14, 0xFF2D819D);
        context.fill(cardX + 18, cardY + 78, cardX + cardWidth - 18, cardY + 79, 0x443F8299);
        context.fill(cardX + cardWidth - 110, cardY + 23, cardX + cardWidth - 24, cardY + 43, 0xFF253F4C);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("НЕ АКТИВЕН"),
                cardX + cardWidth - 67, cardY + 29, 0xFFFFD18A);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("VECTOR · ПРОВЕРКА ДОСТУПА"),
                width / 2, cardY + 22, 0xFF8BE0FF);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(title), width / 2, cardY + 45, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Проверь сценарий и права до включения модуля."),
                width / 2, cardY + 65, 0xFFB8CCD9);

        context.enableScissor(cardX + 18, contentTop, cardX + cardWidth - 18, contentBottom);
        context.getMatrices().push();
        context.getMatrices().translate(0, -scrollOffset, 0);
        int lineY = contentTop;
        int lineIndex = 0;
        for (Line line : lines) {
            boolean section = line.text().equals("ЧТО БУДЕТ ОТСЛЕЖИВАТЬСЯ")
                    || line.text().equals("ЧТО БУДЕТ ДЕЛАТЬ VECTOR")
                    || line.text().equals("ЗАПРАШИВАЕМЫЕ РАЗРЕШЕНИЯ")
                    || line.text().equals("РЕЖИМ УСЛОВИЙ");
            if (section) {
                context.fill(cardX + 20, lineY - 2, cardX + cardWidth - 20, lineY + 12, 0x55325367);
                context.fill(cardX + 20, lineY - 2, cardX + 22, lineY + 12, 0xFF55C8E6);
            }
            List<OrderedText> wrapped = textRenderer.wrapLines(Text.literal(line.text()), cardWidth - 48);
            for (OrderedText value : wrapped) {
                context.drawText(textRenderer, value, cardX + 24, lineY, line.color(), false);
                lineY += 13;
                lineIndex++;
            }
        }
        context.getMatrices().pop();
        context.disableScissor();

        if (contentHeight > contentBottom - contentTop) {
            String scroll = Math.round(scrollOffset) + " / " + (contentHeight - (contentBottom - contentTop));
            context.drawText(textRenderer, Text.literal("Прокрутка · " + scroll),
                    cardX + 22, contentBottom + 5, 0xFF829BAC, false);
        }

        int buttonY = cardY + cardHeight - 42;
        int buttonWidth = (cardWidth - 54) / 2;
        drawButton(context, cardX + 18, buttonY, buttonWidth, 28, "ПРИНЯТЬ И ВКЛЮЧИТЬ", 0xFF246B56, mouseX, mouseY);
        drawButton(context, cardX + 36 + buttonWidth, buttonY, buttonWidth, 28, "ОТКЛОНИТЬ", 0xFF713E49, mouseX, mouseY);
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawButton(DrawContext context, int x, int y, int w, int h,
                            String label, int color, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        int fill = hover ? 0xFF000000 | ((color & 0x00FEFEFE) << 0) : color;
        context.fill(x, y, x + w, y + h, 0xFF657C8B);
        context.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(label),
                x + w / 2, y + 10, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return true;
        int buttonY = cardY + cardHeight - 42;
        int buttonWidth = (cardWidth - 54) / 2;
        if (mouseY >= buttonY && mouseY <= buttonY + 28) {
            if (mouseX >= cardX + 18 && mouseX <= cardX + 18 + buttonWidth) {
                accept();
                return true;
            }
            if (mouseX >= cardX + 36 + buttonWidth && mouseX <= cardX + cardWidth - 18) {
                reject();
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX >= cardX + 18 && mouseX <= cardX + cardWidth - 18
                && mouseY >= contentTop && mouseY <= contentBottom) {
            scrollOffset = MathHelper.clamp(scrollOffset - (float) (verticalAmount * 24.0),
                    0, Math.max(0, contentHeight - (contentBottom - contentTop)));
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            reject();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void accept() {
        if (!loadError.isBlank()) {
            VectorToastHud.show("VECTOR", "Модуль не прошёл проверку. Он не будет включён.");
            return;
        }
        if (!VectorExtensionStore.approveExtensionWithConsent(extensionId)) {
            VectorToastHud.show("VECTOR", "Не удалось включить модуль или сохранить разрешения. Проверь журнал.");
            return;
        }
        VectorToastHud.show("VECTOR", "Модуль «" + title + "» включён с подтверждёнными разрешениями.");
        returnToParent();
    }

    private void reject() {
        boolean removed = VectorExtensionStore.isRegistered(extensionId)
                && "pending_approval".equals(VectorExtensionStore.getStatus(extensionId))
                && VectorExtensionStore.uninstallExtension(extensionId);
        VectorToastHud.show("VECTOR", removed
                ? "Модуль отклонён. Его разрешения не были выданы."
                : "Черновик уже закрыт или не удалось удалить его.");
        returnToParent();
    }

    private void returnToParent() {
        if (client != null && client.currentScreen == this) {
            client.setScreen(parent);
        }
    }
}
