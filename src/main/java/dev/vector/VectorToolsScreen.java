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
import java.util.Objects;

/** Launcher for the built-in VECTOR gameplay tools. */
public final class VectorToolsScreen extends Screen {
    private enum Page { HOME, CHESTS, SHULKERS, SEARCH, PLAYER, THREATS, EQUIPMENT, EFFECTS, FARMS, VILLAGERS, PETS, PORTALS, DEATH, RESOURCES, MODEL, REMINDERS }
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());

    private Page page = Page.HOME;
    private String searchQuery = "";
    private int selectedModelIndex;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private final long openedAt = System.currentTimeMillis();
    private List<VectorInventoryInsights.ResourceCount> cachedResources = List.of();
    private List<ItemStack> cachedModelStacks = List.of();
    private List<VectorInventoryInsights.EnchantmentInfo> cachedEnchantments = List.of();
    private List<VectorStorageMemory.Entry> cachedSearchMatches = List.of();
    private String cachedSearchQuery;
    private int ticksSinceCacheRefresh;
    private boolean inventoryCachesInitialized;
    private VectorLiveTools.PlayerOverview cachedPlayerOverview;
    private List<VectorLiveTools.NearbyThreat> cachedThreats = List.of();
    private List<VectorLiveTools.EquipmentStatus> cachedEquipment = List.of();
    private List<VectorLiveTools.ActiveEffect> cachedEffects = List.of();
    private int ticksSinceLiveRefresh;
    private boolean liveCachesInitialized;

    public VectorToolsScreen() {
        super(Text.literal("VECTOR Tools"));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        ticksSinceCacheRefresh++;
        if (!inventoryCachesInitialized || ticksSinceCacheRefresh >= 10) {
            ticksSinceCacheRefresh = 0;
            if (page == Page.RESOURCES || page == Page.MODEL) refreshInventoryCaches();
        }
        if (isLiveSnapshotPage()) {
            ticksSinceLiveRefresh++;
            if (!liveCachesInitialized || ticksSinceLiveRefresh >= 10) {
                ticksSinceLiveRefresh = 0;
                refreshLiveCache();
            }
        } else {
            liveCachesInitialized = false;
            ticksSinceLiveRefresh = 0;
        }
        if (page == Page.SEARCH && !Objects.equals(cachedSearchQuery, searchQuery)) refreshSearchCache();
    }

    private void refreshInventoryCaches() {
        cachedResources = VectorInventoryInsights.resources(client);
        cachedModelStacks = VectorInventoryInsights.inventoryStacks(client, 30);
        selectedModelIndex = Math.max(0, Math.min(selectedModelIndex, Math.max(0, cachedModelStacks.size() - 1)));
        cachedEnchantments = cachedModelStacks.isEmpty() ? List.of()
                : VectorInventoryInsights.enchantments(cachedModelStacks.get(selectedModelIndex));
        inventoryCachesInitialized = true;
    }

    private boolean isLiveSnapshotPage() {
        return page == Page.PLAYER || page == Page.THREATS
                || page == Page.EQUIPMENT || page == Page.EFFECTS;
    }

    private void refreshLiveCache() {
        switch (page) {
            case PLAYER -> cachedPlayerOverview = VectorLiveTools.overview(client);
            case THREATS -> cachedThreats = VectorLiveTools.nearbyThreats(client, 24.0, 8);
            case EQUIPMENT -> cachedEquipment = VectorLiveTools.equipment(client, 8);
            case EFFECTS -> cachedEffects = VectorLiveTools.activeEffects(client, 10);
            default -> { }
        }
        liveCachesInitialized = true;
    }

    private void ensureLiveCache() {
        if (!liveCachesInitialized) refreshLiveCache();
    }

    private void refreshSearchCache() {
        cachedSearchMatches = VectorStorageMemory.search(searchQuery, 7);
        cachedSearchQuery = searchQuery;
    }

    private void ensureInventoryCaches() {
        if (!inventoryCachesInitialized) refreshInventoryCaches();
    }

    private void ensureSearchCache() {
        if (!Objects.equals(cachedSearchQuery, searchQuery)) refreshSearchCache();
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
            case PLAYER -> renderPlayer(context);
            case THREATS -> renderThreats(context);
            case EQUIPMENT -> renderEquipment(context);
            case EFFECTS -> renderEffects(context);
            case FARMS -> renderFarms(context);
            case VILLAGERS -> renderVillagers(context);
            case PETS -> renderPets(context);
            case PORTALS -> renderPortals(context);
            case DEATH -> renderDeath(context);
            case RESOURCES -> renderResources(context);
            case MODEL -> renderModelBrowser(context);
            case REMINDERS -> renderReminders(context);
        }

        context.drawText(textRenderer, Text.literal("O  ·  ОТКРЫТЬ / K  ·  ОСНОВНОЕ МЕНЮ"),
                panelX + panelWidth - 230, panelY + panelHeight - 22, 0xFF718A9B, false);
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawNavigation(DrawContext context) {
        int x = panelX + 18;
        int y = panelY + 67;
        int width = 168;
        String[] labels = {"ОБЗОР", "СУНДУКИ", "ШАЛКЕРЫ", "ПОИСК", "ИГРОК", "ОПАСНОСТИ", "ЭКИПИРОВКА", "ЭФФЕКТЫ", "ФЕРМЫ", "ЖИТЕЛИ", "ПИТОМЦЫ", "ПОРТАЛЫ", "ПОСЛЕДНЯЯ СМЕРТЬ", "РЕСУРСЫ", "3D-ПРЕДПРОСМОТР", "НАПОМИНАНИЯ"};
        Page[] pages = Page.values();
        for (int i = 0; i < pages.length; i++) {
            int rowY = y + i * 20;
            boolean selected = page == pages[i];
            drawRounded(context, x, rowY, width, 18, selected ? 0xFF21475D : 0x66304759);
            if (selected) drawRounded(context, x + 2, rowY + 2, 3, 14, 0xFF65DDF8);
            context.drawText(textRenderer, Text.literal(labels[i]), x + 11, rowY + 5,
                    selected ? 0xFFFFFFFF : 0xFFB7C9D6, selected);
        }
        drawRounded(context, panelX + 198, panelY + 72, 1, panelHeight - 110, 0x665C7B8E);
    }

    private void renderPlayer(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        ensureLiveCache();
        VectorLiveTools.PlayerOverview player = cachedPlayerOverview;
        context.drawText(textRenderer, Text.literal("СОСТОЯНИЕ ИГРОКА"), x, y, 0xFF8BE0FF, false);
        if (player == null) {
            context.drawText(textRenderer, Text.literal("Зайди в мир, чтобы получить локальную сводку."), x, y + 40, 0xFFD3E0E8, false);
            return;
        }
        drawMetric(context, x, y + 32, "ЗДОРОВЬЕ", String.format(java.util.Locale.ROOT, "%.1f / %.1f", player.health() / 2.0f, player.maxHealth() / 2.0f));
        drawMetric(context, x + 258, y + 32, "ГОЛОД", player.food() + " / 20");
        drawMetric(context, x, y + 104, "ОПЫТ", player.experienceLevel() + " ур. · " + player.experiencePercent() + "%");
        drawMetric(context, x + 258, y + 104, "ИНВЕНТАРЬ", player.occupiedSlots() + " занятых слотов");
        drawMetric(context, x, y + 176, "ПОГОДА / ВРЕМЯ", player.weather() + " · " + player.worldTime());
        drawMetric(context, x + 258, y + 176, "ИЗМЕРЕНИЕ", player.dimension());
        drawMetric(context, x, y + 248, "БИОМ", player.biome());
        drawMetric(context, x + 258, y + 248, "КООРДИНАТЫ", player.x() + " " + player.y() + " " + player.z());
        context.drawText(textRenderer, Text.literal("Всё обновляется из текущего клиентского мира; команды серверу не отправляются."),
                x, y + 302, 0xFF718A9B, false);
    }

    private void drawMetric(DrawContext context, int x, int y, String label, String value) {
        drawRounded(context, x, y, 246, 60, 0xAA1B2B39);
        context.drawText(textRenderer, Text.literal(label), x + 10, y + 9, 0xFF7FCDE0, false);
        context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(value, 224)),
                x + 10, y + 31, 0xFFEAF4F9, true);
    }

    private void renderThreats(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("БЛИЖАЙШИЕ ВРАЖДЕБНЫЕ МОБЫ"), x, y, 0xFFFFB58A, false);
        context.drawText(textRenderer, Text.literal("Радиус 24 блока · только уже загруженные сущности"),
                x, y + 16, 0xFF91A9B8, false);
        ensureLiveCache();
        List<VectorLiveTools.NearbyThreat> threats = cachedThreats;
        if (threats.isEmpty()) {
            context.drawText(textRenderer, Text.literal("В радиусе сканирования угроз не обнаружено."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < threats.size(); i++) {
            VectorLiveTools.NearbyThreat threat = threats.get(i);
            int rowY = y + 42 + i * 34;
            drawRounded(context, x, rowY, 516, 29, 0x992C2630);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(threat.name(), 210)),
                    x + 10, rowY + 10, 0xFFFFE9DE, false);
            context.drawText(textRenderer, Text.literal(threat.distance() + " блок. · "
                            + threat.x() + " " + threat.y() + " " + threat.z()),
                    x + 255, rowY + 10, 0xFFB9C8D3, false);
        }
    }

    private void renderEquipment(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("СОСТОЯНИЕ ЭКИПИРОВКИ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Предметы с ограниченной прочностью · сначала самые изношенные"),
                x, y + 16, 0xFF91A9B8, false);
        ensureLiveCache();
        List<VectorLiveTools.EquipmentStatus> equipment = cachedEquipment;
        if (equipment.isEmpty()) {
            context.drawText(textRenderer, Text.literal("В инвентаре нет изнашиваемых предметов."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < equipment.size(); i++) {
            VectorLiveTools.EquipmentStatus item = equipment.get(i);
            int rowY = y + 42 + i * 34;
            drawRounded(context, x, rowY, 516, 29, 0x9920303E);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(item.name(), 210)),
                    x + 10, rowY + 10, 0xFFEAF4F9, false);
            context.drawText(textRenderer, Text.literal(item.percent() + "% · " 
                            + VectorLiveTools.durabilityLabel(item.percent()) + " · "
                            + item.remaining() + " / " + item.maximum()),
                    x + 255, rowY + 10, item.percent() <= 10 ? 0xFFFF8D8D : 0xFFB8D8E7, false);
        }
    }

    private void renderEffects(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("АКТИВНЫЕ ЭФФЕКТЫ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Оставшееся время и уровень эффекта"),
                x, y + 16, 0xFF91A9B8, false);
        ensureLiveCache();
        List<VectorLiveTools.ActiveEffect> effects = cachedEffects;
        if (effects.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Сейчас активных эффектов нет."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < effects.size(); i++) {
            VectorLiveTools.ActiveEffect effect = effects.get(i);
            int rowY = y + 42 + i * 28;
            drawRounded(context, x, rowY, 516, 24, 0x9920303E);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(effect.id(), 330)),
                    x + 10, rowY + 8, 0xFFEAF4F9, false);
            context.drawText(textRenderer, Text.literal(effect.duration() + " · ур. " + effect.amplifier()),
                    x + 390, rowY + 8, 0xFF69D8F1, false);
        }
    }

    private void renderFarms(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        VectorWorldTrackers.FarmSnapshot farm = VectorWorldTrackers.farmSnapshot();
        context.drawText(textRenderer, Text.literal("МОНИТОР ФЕРМ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Радиус 8 блоков вокруг игрока · сканирование раз в 5 секунд"),
                x, y + 16, 0xFF91A9B8, false);
        drawMetric(context, x, y + 40, "ВСЕГО РАСТЕНИЙ", String.valueOf(farm.total()));
        drawMetric(context, x + 258, y + 40, "ГОТОВЫ К СБОРУ", String.valueOf(farm.mature()));
        if (farm.crops().isEmpty()) {
            context.drawText(textRenderer, Text.literal("Посевы не обнаружены в радиусе сканирования."),
                    x, y + 128, 0xFFB9E7C5, false);
            return;
        }
        context.drawText(textRenderer, Text.literal("КУЛЬТУРЫ"), x, y + 120, 0xFF8BE0FF, false);
        for (int i = 0; i < Math.min(7, farm.crops().size()); i++) {
            VectorWorldTrackers.CropCount crop = farm.crops().get(i);
            int rowY = y + 142 + i * 30;
            drawRounded(context, x, rowY, 516, 25, 0x9920303E);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(crop.crop(), 300)),
                    x + 10, rowY + 8, 0xFFEAF4F9, false);
            context.drawText(textRenderer, Text.literal(crop.mature() + " готово / " + crop.total() + " всего"),
                    x + 350, rowY + 8, 0xFF69D8F1, false);
        }
    }

    private void renderVillagers(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("СПРАВОЧНИК ЖИТЕЛЕЙ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Жители в пределах 24 блоков · только загруженные сущности"),
                x, y + 16, 0xFF91A9B8, false);
        List<VectorWorldTrackers.VillagerSighting> villagers = VectorWorldTrackers.nearbyVillagers();
        if (villagers.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Рядом жители не обнаружены."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < Math.min(8, villagers.size()); i++) {
            VectorWorldTrackers.VillagerSighting villager = villagers.get(i);
            int rowY = y + 42 + i * 34;
            drawRounded(context, x, rowY, 516, 29, 0x9920303E);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(villager.profession(), 190)),
                    x + 10, rowY + 10, 0xFFEAF4F9, false);
            context.drawText(textRenderer, Text.literal(villager.distance() + " блок. · "
                    + villager.offers() + " сделок · " + villager.x() + " " + villager.y() + " " + villager.z()),
                    x + 205, rowY + 10, 0xFF8FA8B9, false);
        }
    }

    private void renderPets(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("ПОСЛЕДНЕЕ МЕСТО ПИТОМЦЕВ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Запоминаются приручённые питомцы владельца, замеченные рядом."),
                x, y + 16, 0xFF91A9B8, false);
        List<VectorWorldTrackers.PetSighting> pets = VectorWorldTrackers.recentPets(8);
        if (pets.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Питомцы пока не встречались рядом с игроком."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < pets.size(); i++) {
            VectorWorldTrackers.PetSighting pet = pets.get(i);
            int rowY = y + 42 + i * 34;
            drawRounded(context, x, rowY, 516, 29, 0x9920303E);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(pet.name(), 140)),
                    x + 10, rowY + 10, 0xFFEAF4F9, false);
            String place = pet.dimension() + " · " + pet.x() + " " + pet.y() + " " + pet.z();
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(place, 255)),
                    x + 160, rowY + 10, 0xFF8FA8B9, false);
            context.drawText(textRenderer, Text.literal(TIME_FORMAT.format(Instant.ofEpochMilli(pet.lastSeenAt()))),
                    x + 440, rowY + 10, 0xFF69D8F1, false);
        }
    }

    private void renderPortals(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("ЖУРНАЛ ПЕРЕХОДОВ МЕЖДУ ИЗМЕРЕНИЯМИ"),
                x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Записывает координаты до и после смены измерения; не утверждает, что это всегда портал."),
                x, y + 16, 0xFF91A9B8, false);
        List<VectorWorldTrackers.DimensionTransition> transitions = VectorWorldTrackers.recentTransitions(7);
        if (transitions.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Переходов пока нет."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < transitions.size(); i++) {
            VectorWorldTrackers.DimensionTransition transition = transitions.get(i);
            int rowY = y + 42 + i * 40;
            drawRounded(context, x, rowY, 516, 35, 0x9920303E);
            context.drawText(textRenderer, Text.literal(VectorWorldTrackers.transitionLabel(transition)),
                    x + 10, rowY + 5, 0xFFEAF4F9, false);
            String from = transition.fromX() + " " + transition.fromY() + " " + transition.fromZ();
            String to = transition.toX() + " " + transition.toY() + " " + transition.toZ();
            context.drawText(textRenderer, Text.literal("Вход: " + from + "   Выход: " + to),
                    x + 10, rowY + 20, 0xFF8FA8B9, false);
        }
    }

    private void renderDeath(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("ПОСЛЕДНЯЯ ТОЧКА СМЕРТИ"), x, y, 0xFFFFA0A0, false);
        context.drawText(textRenderer, Text.literal("Локальная запись последнего замеченного момента смерти."),
                x, y + 16, 0xFF91A9B8, false);
        VectorWorldTrackers.DeathSpot death = VectorWorldTrackers.lastDeath();
        if (death == null) {
            context.drawText(textRenderer, Text.literal("Записей пока нет."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        drawMetric(context, x, y + 44, "ИЗМЕРЕНИЕ", death.dimension());
        drawMetric(context, x + 258, y + 44, "КООРДИНАТЫ", death.x() + " " + death.y() + " " + death.z());
        context.drawText(textRenderer, Text.literal("Дата: " + TIME_FORMAT.format(Instant.ofEpochMilli(death.observedAt()))),
                x, y + 126, 0xFFEAF4F9, false);
        context.drawText(textRenderer, Text.literal("Эта запись не телепортирует игрока и не отправляет команды."),
                x, y + 148, 0xFF718A9B, false);
    }

    private void renderResources(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("РЕСУРСЫ В ИНВЕНТАРЕ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Сводка по рудам, слиткам и ценным материалам · без сканирования мира"),
                x, y + 16, 0xFF91A9B8, false);
        ensureInventoryCaches();
        List<VectorInventoryInsights.ResourceCount> resources = cachedResources;
        if (resources.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Отслеживаемые ресурсы пока не найдены в инвентаре."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        for (int i = 0; i < Math.min(10, resources.size()); i++) {
            VectorInventoryInsights.ResourceCount resource = resources.get(i);
            int rowY = y + 42 + i * 27;
            drawRounded(context, x, rowY, 516, 23, 0x9920303E);
            context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(resource.name(), 360)),
                    x + 10, rowY + 7, 0xFFEAF4F9, false);
            context.drawText(textRenderer, Text.literal("× " + resource.count()),
                    x + 440, rowY + 7, 0xFF69D8F1, true);
        }
    }

    private void renderModelBrowser(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("ПРЕДПРОСМОТР МОДЕЛЕЙ ПРЕДМЕТОВ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Выбери предмет из инвентаря — справа отобразится его модель и зачарования."),
                x, y + 16, 0xFF91A9B8, false);

        ensureInventoryCaches();
        List<ItemStack> stacks = cachedModelStacks;
        if (stacks.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Инвентарь пуст."),
                    x, y + 58, 0xFFB9E7C5, false);
            return;
        }
        selectedModelIndex = Math.max(0, Math.min(selectedModelIndex, stacks.size() - 1));
        for (int i = 0; i < stacks.size(); i++) {
            int column = i % 6;
            int row = i / 6;
            int tileX = x + column * 42;
            int tileY = y + 42 + row * 42;
            boolean selected = i == selectedModelIndex;
            drawRounded(context, tileX, tileY, 37, 37, selected ? 0xFF3D7894 : 0xAA1B2B39);
            context.drawItem(stacks.get(i), tileX + 10, tileY + 8);
            if (stacks.get(i).getCount() > 1) {
                context.drawText(textRenderer, Text.literal(String.valueOf(stacks.get(i).getCount())),
                        tileX + 25, tileY + 27, 0xFFEAF4F9, true);
            }
        }

        ItemStack selected = stacks.get(selectedModelIndex);
        int previewX = x + 272;
        int previewY = y + 58;
        drawRounded(context, previewX, previewY, 214, 104, 0xAA1B2B39);
        context.getMatrices().push();
        context.getMatrices().translate(previewX + 36, previewY + 42, 0.0);
        context.getMatrices().scale(2.5f, 2.5f, 1.0f);
        context.getMatrices().translate(-(previewX + 8), -(previewY + 14), 0.0);
        context.drawItem(selected, previewX + 8, previewY + 14);
        context.getMatrices().pop();

        context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(selected.getName().getString(), 142)),
                previewX + 82, previewY + 18, 0xFFEAF4F9, true);
        String itemId = net.minecraft.registry.Registries.ITEM.getId(selected.getItem()).toString();
        context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(itemId, 128)),
                previewX + 82, previewY + 34, 0xFF8FA8B9, false);
        if (selected.isDamageable() && selected.getMaxDamage() > 0) {
            int remaining = Math.max(0, selected.getMaxDamage() - selected.getDamage());
            int percent = Math.round(remaining * 100.0f / selected.getMaxDamage());
            context.drawText(textRenderer, Text.literal("Прочность: " + percent + "%"),
                    previewX + 82, previewY + 50, percent <= 10 ? 0xFFFF8D8D : 0xFF69D8F1, false);
        }

        List<VectorInventoryInsights.EnchantmentInfo> enchantments = cachedEnchantments;
        context.drawText(textRenderer, Text.literal("ЗАЧАРОВАНИЯ"), previewX, previewY + 118, 0xFF8BE0FF, false);
        if (enchantments.isEmpty()) {
            context.drawText(textRenderer, Text.literal("Нет зачарований."),
                    previewX, previewY + 136, 0xFF91A9B8, false);
        } else {
            for (int i = 0; i < Math.min(5, enchantments.size()); i++) {
                var enchantment = enchantments.get(i);
                context.drawText(textRenderer,
                        Text.literal(textRenderer.trimToWidth(enchantment.name() + " " + enchantment.level(), 205)),
                        previewX, previewY + 136 + i * 14, 0xFFEAF4F9, false);
            }
        }
    }

    private void renderReminders(DrawContext context) {
        int x = panelX + 220;
        int y = panelY + 86;
        context.drawText(textRenderer, Text.literal("УМНЫЕ НАПОМИНАНИЯ"), x, y, 0xFF8BE0FF, false);
        context.drawText(textRenderer, Text.literal("Нажимай на строки, чтобы включить или выключить уведомления."),
                x, y + 16, 0xFF91A9B8, false);
        drawReminderRow(context, x, y + 44, "Низкое здоровье",
                "Предупреждать, если остаётся 3 сердца или меньше.",
                VectorReminderManager.lowHealthEnabled());
        drawReminderRow(context, x, y + 104, "Мало еды",
                "Предупреждать, если запас голода не выше 6.",
                VectorReminderManager.lowFoodEnabled());
        drawReminderRow(context, x, y + 164, "Износ экипировки",
                "Предупреждать, если прочность предмета падает до 10%.",
                VectorReminderManager.lowDurabilityEnabled());
        drawReminderRow(context, x, y + 224, "Автоматически восполнять голод",
                "Порог: ниже " + VectorConfig.autoEatThreshold + "/20 · ест до полного насыщения.",
                VectorConfig.autoEatEnabled);
        drawRounded(context, x, y + 276, 516, 34, 0xAA1B2B39);
        context.drawText(textRenderer, Text.literal("ПОРОГ АВТОПОЕДАНИЯ"), x + 12, y + 287,
                0xFF8BE0FF, false);
        drawRounded(context, x + 290, y + 279, 34, 27, 0xFF254559);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("−"), x + 307, y + 288, 0xFFEAF4F9);
        context.drawText(textRenderer, Text.literal(VectorConfig.autoEatThreshold + " / 20"),
                x + 337, y + 288, 0xFFEAF4F9, true);
        drawRounded(context, x + 390, y + 279, 34, 27, 0xFF254559);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("+"), x + 407, y + 288, 0xFFEAF4F9);
        context.drawText(textRenderer, Text.literal("Срабатывает строго ниже порога."),
                x, y + 315, 0xFF718A9B, false);
    }

    private void drawReminderRow(DrawContext context, int x, int y, String title,
                                 String description, boolean enabled) {
        drawRounded(context, x, y, 516, 48, enabled ? 0xAA24483D : 0xAA1B2B39);
        context.drawText(textRenderer, Text.literal(title), x + 12, y + 8,
                enabled ? 0xFF9DE7B5 : 0xFFEAF4F9, true);
        context.drawText(textRenderer, Text.literal(textRenderer.trimToWidth(description, 390)),
                x + 12, y + 27, 0xFF91A9B8, false);
        context.drawText(textRenderer, Text.literal(enabled ? "ВКЛ" : "ВЫКЛ"),
                x + 454, y + 17, enabled ? 0xFF9DE7B5 : 0xFF91A9B8, true);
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
        ensureSearchCache();
        List<VectorStorageMemory.Entry> matches = cachedSearchMatches;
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
            int rowY = navY + i * 20;
            if (mouseX >= navX && mouseX <= navX + 168 && mouseY >= rowY && mouseY <= rowY + 18) {
                page = Page.values()[i];
                if (isLiveSnapshotPage()) {
                    liveCachesInitialized = false;
                    ticksSinceLiveRefresh = 10;
                }
                if (page == Page.RESOURCES || page == Page.MODEL) {
                    inventoryCachesInitialized = false;
                    ticksSinceCacheRefresh = 10;
                }
                if (page == Page.SEARCH) cachedSearchQuery = null;
                return true;
            }
        }
        if (page == Page.MODEL) {
            ensureInventoryCaches();
            List<ItemStack> stacks = cachedModelStacks;
            for (int i = 0; i < stacks.size(); i++) {
                int column = i % 6;
                int row = i / 6;
                int tileX = panelX + 220 + column * 42;
                int tileY = panelY + 86 + 42 + row * 42;
                if (inside(mouseX, mouseY, tileX, tileY, tileX + 37, tileY + 37)) {
                    selectedModelIndex = i;
                    cachedEnchantments = VectorInventoryInsights.enchantments(cachedModelStacks.get(i));
                    return true;
                }
            }
            return true;
        }
        if (page == Page.REMINDERS) {
            int x = panelX + 220;
            int y = panelY + 86;
            if (inside(mouseX, mouseY, x, y + 44, x + 516, y + 92)) {
                VectorReminderManager.toggleLowHealth();
                return true;
            }
            if (inside(mouseX, mouseY, x, y + 104, x + 516, y + 152)) {
                VectorReminderManager.toggleLowFood();
                return true;
            }
            if (inside(mouseX, mouseY, x, y + 164, x + 516, y + 212)) {
                VectorReminderManager.toggleLowDurability();
                return true;
            }
            if (inside(mouseX, mouseY, x, y + 224, x + 516, y + 272)) {
                VectorConfig.autoEatEnabled = !VectorConfig.autoEatEnabled;
                VectorConfig.save();
                return true;
            }
            if (inside(mouseX, mouseY, x + 290, y + 279, x + 324, y + 306)) {
                VectorConfig.autoEatThreshold = Math.max(1, VectorConfig.autoEatThreshold - 1);
                VectorConfig.save();
                return true;
            }
            if (inside(mouseX, mouseY, x + 390, y + 279, x + 424, y + 306)) {
                VectorConfig.autoEatThreshold = Math.min(20, VectorConfig.autoEatThreshold + 1);
                VectorConfig.save();
                return true;
            }
            return true;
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
                refreshSearchCache();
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
            refreshSearchCache();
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
