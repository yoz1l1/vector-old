package dev.vector;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lets the player create reusable named permission sets using only capabilities
 * that are already implemented by VECTOR's closed SDK.
 */
public final class VectorPermissionProfileScreen extends Screen {
    private final Screen parent;
    private final List<String> permissionIds = VectorExtensionSdk.getPermissionCatalog().keySet()
            .stream().sorted().toList();
    private final Map<String, String> descriptions = VectorExtensionSdk.getPermissionCatalog();
    private final Set<String> selectedPermissions = new LinkedHashSet<>();
    private final List<ButtonWidget> permissionButtons = new ArrayList<>();

    private TextFieldWidget nameField;
    private ButtonWidget previousProfileButton;
    private ButtonWidget newProfileButton;
    private ButtonWidget nextProfileButton;
    private ButtonWidget previousModuleButton;
    private ButtonWidget nextModuleButton;
    private ButtonWidget saveButton;
    private ButtonWidget deleteButton;
    private ButtonWidget applyButton;
    private List<VectorPermissionStore.PermissionProfile> profiles = List.of();
    private List<String> moduleIds = List.of();
    private String selectedProfileId;
    private String draftProfileName = "";
    private boolean newProfileDraft;
    private int selectedProfileIndex = -1;
    private int selectedModuleIndex;
    private String statusMessage = "Выбери возможности и сохрани собственный набор.";

    public VectorPermissionProfileScreen(Screen parent) {
        super(Text.literal("Пользовательские разрешения VECTOR"));
        this.parent = parent;
        refreshData();
    }

    private void refreshData() {
        profiles = VectorPermissionStore.getPermissionProfiles();
        moduleIds = VectorPermissionStore.getExtensionIds().stream()
                .filter(VectorExtensionStore::isRegistered).toList();
        if (selectedModuleIndex >= moduleIds.size()) selectedModuleIndex = Math.max(0, moduleIds.size() - 1);
    }

    @Override
    protected void init() {
        refreshData();
        permissionButtons.clear();
        int fieldWidth = Math.min(420, width - 40);
        nameField = new TextFieldWidget(textRenderer, (width - fieldWidth) / 2, 55,
                fieldWidth, 20, Text.literal("Название набора"));
        nameField.setMaxLength(36);
        nameField.setPlaceholder(Text.literal("Например: уведомления и состояние игрока"));
        nameField.setChangedListener(value -> draftProfileName = value);
        addDrawableChild(nameField);

        int center = width / 2;
        previousProfileButton = ButtonWidget.builder(Text.literal("‹"), button -> selectProfile(-1))
                .dimensions(center - 245, 82, 28, 20).build();
        newProfileButton = ButtonWidget.builder(Text.literal("НОВЫЙ"), button -> createNewProfileDraft())
                .dimensions(center - 42, 82, 84, 20).build();
        nextProfileButton = ButtonWidget.builder(Text.literal("›"), button -> selectProfile(1))
                .dimensions(center + 217, 82, 28, 20).build();
        addDrawableChild(previousProfileButton);
        addDrawableChild(newProfileButton);
        addDrawableChild(nextProfileButton);

        previousModuleButton = ButtonWidget.builder(Text.literal("‹"), button -> selectModule(-1))
                .dimensions(center - 245, 106, 28, 20).build();
        nextModuleButton = ButtonWidget.builder(Text.literal("›"), button -> selectModule(1))
                .dimensions(center + 217, 106, 28, 20).build();
        addDrawableChild(previousModuleButton);
        addDrawableChild(nextModuleButton);

        int listWidth = Math.min(620, width - 32);
        int columnGap = 12;
        int columnWidth = (listWidth - columnGap) / 2;
        int listX = (width - listWidth) / 2;
        int listTop = listTop();
        int rowHeight = rowHeight();
        for (int i = 0; i < permissionIds.size(); i++) {
            final String permissionId = permissionIds.get(i);
            int column = i % 2;
            int row = i / 2;
            int px = listX + column * (columnWidth + columnGap);
            int py = listTop + row * rowHeight;
            ButtonWidget toggle = ButtonWidget.builder(permissionLabel(permissionId), button -> {
                if (!selectedPermissions.add(permissionId)) selectedPermissions.remove(permissionId);
                button.setMessage(permissionLabel(permissionId));
                statusMessage = selectedPermissions.size() + " возможностей выбрано.";
            }).dimensions(px, py, columnWidth, 21).build();
            permissionButtons.add(toggle);
            addDrawableChild(toggle);
        }

        int controlsWidth = Math.min(560, width - 32);
        int gap = 8;
        int controlWidth = (controlsWidth - gap * 3) / 4;
        int controlsX = (width - controlsWidth) / 2;
        int controlsY = Math.min(height - 26,
                listTop + ((permissionIds.size() + 1) / 2) * rowHeight + 12);
        saveButton = ButtonWidget.builder(Text.literal("СОХРАНИТЬ"), button -> saveProfile())
                .dimensions(controlsX, controlsY, controlWidth, 22).build();
        deleteButton = ButtonWidget.builder(Text.literal("УДАЛИТЬ"), button -> deleteProfile())
                .dimensions(controlsX + controlWidth + gap, controlsY, controlWidth, 22).build();
        applyButton = ButtonWidget.builder(Text.literal("ПРИМЕНИТЬ"), button -> applyProfile())
                .dimensions(controlsX + (controlWidth + gap) * 2, controlsY, controlWidth, 22).build();
        ButtonWidget backButton = ButtonWidget.builder(Text.literal("НАЗАД"), button -> close())
                .dimensions(controlsX + (controlWidth + gap) * 3, controlsY, controlWidth, 22).build();
        addDrawableChild(saveButton);
        addDrawableChild(deleteButton);
        addDrawableChild(applyButton);
        addDrawableChild(backButton);

        if (newProfileDraft) {
            nameField.setText(draftProfileName);
            updatePermissionLabels();
        } else if (!profiles.isEmpty()) {
            selectedProfileIndex = Math.max(0, selectedProfileIndex);
            selectedProfileIndex = Math.min(selectedProfileIndex, profiles.size() - 1);
            loadProfile(profiles.get(selectedProfileIndex));
        } else {
            selectedProfileIndex = -1;
            selectedProfileId = null;
            nameField.setText("");
            selectedPermissions.clear();
            updatePermissionLabels();
        }
        updateNavigationButtons();
    }

    private int listTop() { return height < 450 ? 120 : 140; }

    private int rowHeight() { return height < 450 ? 31 : 35; }

    private void createNewProfileDraft() {
        selectedProfileId = null;
        selectedProfileIndex = -1;
        newProfileDraft = true;
        draftProfileName = "";
        selectedPermissions.clear();
        nameField.setText("");
        updatePermissionLabels();
        updateNavigationButtons();
        statusMessage = "Новый набор: введи имя и отметь нужные возможности.";
    }

    private Text permissionLabel(String permissionId) {
        return Text.literal((selectedPermissions.contains(permissionId) ? "✓  " : "○  ") + permissionId);
    }

    private void updatePermissionLabels() {
        for (int i = 0; i < permissionButtons.size() && i < permissionIds.size(); i++) {
            permissionButtons.get(i).setMessage(permissionLabel(permissionIds.get(i)));
        }
    }

    private void loadProfile(VectorPermissionStore.PermissionProfile profile) {
        selectedProfileId = profile.id();
        newProfileDraft = false;
        draftProfileName = profile.name();
        nameField.setText(profile.name());
        selectedPermissions.clear();
        selectedPermissions.addAll(profile.permissionIds());
        updatePermissionLabels();
        statusMessage = "Набор загружен. Измени возможности и сохрани обновление.";
    }

    private void selectProfile(int direction) {
        if (profiles.isEmpty()) return;
        int next = selectedProfileIndex < 0 ? 0
                : Math.floorMod(selectedProfileIndex + direction, profiles.size());
        selectedProfileIndex = next;
        loadProfile(profiles.get(next));
        updateNavigationButtons();
    }

    private void selectModule(int direction) {
        if (moduleIds.isEmpty()) return;
        selectedModuleIndex = Math.floorMod(selectedModuleIndex + direction, moduleIds.size());
        updateNavigationButtons();
    }

    private void updateNavigationButtons() {
        previousProfileButton.active = profiles.size() > 1;
        nextProfileButton.active = profiles.size() > 1;
        newProfileButton.active = profiles.size() < 24;
        previousModuleButton.active = moduleIds.size() > 1;
        nextModuleButton.active = moduleIds.size() > 1;
        deleteButton.active = selectedProfileId != null;
        applyButton.active = selectedProfileId != null && !moduleIds.isEmpty();
    }

    private void saveProfile() {
        String name = nameField.getText().trim();
        if (selectedPermissions.isEmpty()) {
            statusMessage = "Выбери хотя бы одно поддерживаемое разрешение.";
            return;
        }
        if (selectedProfileId == null) {
            String id = VectorPermissionStore.createPermissionProfile(name, selectedPermissions);
            if (id == null) {
                statusMessage = "Не удалось создать набор. Проверь имя, уникальность и число наборов.";
                return;
            }
            refreshData();
            selectedProfileIndex = indexOfProfile(id);
            loadProfile(profiles.get(selectedProfileIndex));
            statusMessage = "Набор «" + name + "» сохранён.";
        } else {
            if (!VectorPermissionStore.updatePermissionProfile(selectedProfileId, name, selectedPermissions)) {
                statusMessage = "Не удалось обновить набор. Имя должно быть уникальным.";
                return;
            }
            refreshData();
            selectedProfileIndex = indexOfProfile(selectedProfileId);
            loadProfile(profiles.get(selectedProfileIndex));
            statusMessage = "Изменения набора сохранены.";
        }
        updateNavigationButtons();
        VectorToastHud.show("VECTOR", statusMessage);
    }

    private void deleteProfile() {
        if (selectedProfileId == null) return;
        String deletedName = nameField.getText();
        if (!VectorPermissionStore.deletePermissionProfile(selectedProfileId)) {
            statusMessage = "Не удалось удалить набор разрешений.";
            return;
        }
        refreshData();
        selectedProfileId = null;
        selectedProfileIndex = -1;
        selectedPermissions.clear();
        nameField.setText("");
        updatePermissionLabels();
        if (!profiles.isEmpty()) {
            selectedProfileIndex = 0;
            loadProfile(profiles.get(0));
        }
        updateNavigationButtons();
        statusMessage = "Набор «" + deletedName + "» удалён. Уже выданные права модулей не изменились.";
        VectorToastHud.show("VECTOR", statusMessage);
    }

    private int indexOfProfile(String id) {
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).id().equals(id)) return i;
        }
        return -1;
    }

    private void applyProfile() {
        if (selectedProfileId == null || moduleIds.isEmpty()) return;
        VectorPermissionStore.PermissionProfile saved = VectorPermissionStore.getPermissionProfile(selectedProfileId);
        if (saved == null || !saved.name().equals(nameField.getText().trim())
                || !Set.copyOf(saved.permissionIds()).equals(Set.copyOf(selectedPermissions))) {
            statusMessage = "Сначала сохрани изменения набора, затем применяй его к модулю.";
            return;
        }
        String extensionId = moduleIds.get(selectedModuleIndex);
        int granted = VectorPermissionStore.applyPermissionProfile(selectedProfileId, extensionId);
        if (granted < 0) {
            statusMessage = "Сначала одобри и включи выбранный модуль во вкладке МОДУЛИ.";
        } else if (granted == 0) {
            statusMessage = "У набора нет новых разрешений, запрошенных этим модулем.";
        } else {
            statusMessage = "Выдано разрешений: " + granted + ". Только совпадающие с запросом модуля.";
        }
        VectorToastHud.show("VECTOR", statusMessage);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        VectorUiStyle.drawBackdrop(context, width, height);
        int panelWidth = Math.min(700, width - 24);
        int panelLeft = (width - panelWidth) / 2;
        VectorUiStyle.drawPanel(context, panelLeft, 8, panelWidth, height - 16);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("МОИ НАБОРЫ РАЗРЕШЕНИЙ"),
                width / 2, 16, 0xFF8BE0FF);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Собирай собственные наборы из возможностей, которые VECTOR уже умеет выполнять."),
                width / 2, 32, 0xFFE0EAF0);

        String profileLabel = profiles.isEmpty() ? "Нет сохранённых наборов"
                : "НАБОР " + (selectedProfileIndex + 1) + "/" + profiles.size()
                + " · " + profiles.get(selectedProfileIndex).name();
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(profileLabel),
                width / 2, 77, 0xFFB8CCD9);

        String moduleLabel = moduleIds.isEmpty() ? "Модулей пока нет"
                : "МОДУЛЬ: " + VectorExtensionStore.getDisplayName(moduleIds.get(selectedModuleIndex))
                + " · " + VectorExtensionStore.getStatus(moduleIds.get(selectedModuleIndex)).toUpperCase(java.util.Locale.ROOT);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(moduleLabel),
                width / 2, 101, 0xFFB8CCD9);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal(textRenderer.trimToWidth(statusMessage, width - 32)),
                width / 2, 126, 0xFF8BE0FF);

        int listWidth = Math.min(620, width - 32);
        int columnGap = 12;
        int columnWidth = (listWidth - columnGap) / 2;
        int listX = (width - listWidth) / 2;
        int listTop = listTop();
        int rowHeight = rowHeight();
        for (int i = 0; i < permissionIds.size(); i++) {
            String permissionId = permissionIds.get(i);
            int column = i % 2;
            int row = i / 2;
            int px = listX + column * (columnWidth + columnGap);
            int py = listTop + row * rowHeight;
            VectorUiStyle.drawCard(context, px, py, columnWidth, rowHeight - 2,
                    selectedPermissions.contains(permissionId));
            String description = descriptions.getOrDefault(permissionId, "");
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(description, columnWidth - 8)),
                    px + 4, py + 23, 0xFF91A9B8, false);
        }
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Набор включает только права, которые модуль уже запросил."),
                width / 2, Math.min(height - 18, listTop + ((permissionIds.size() + 1) / 2) * rowHeight + 4),
                0xFFFFD18A);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
