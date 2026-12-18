package dev.vector;

import java.util.Map;
import java.util.Set;

/**
 * Machine-readable catalogue for the currently supported declarative extension SDK.
 *
 * This is a description and validation contract, not an execution sandbox.
 * Only entries in this catalogue may be accepted by the automation package store.
 */
public final class VectorExtensionSdk {
    public static final int API_VERSION = 1;
    public static final int MIN_COOLDOWN_SECONDS = 30;
    public static final int MAX_COOLDOWN_SECONDS = 3600;
    public static final int MAX_NOTIFICATION_LENGTH = 120;
    public static final int MAX_CHAT_MESSAGE_LENGTH = 256;
    public static final int MAX_CHAT_MONITOR_MESSAGE_LENGTH = 1024;

    public record TriggerDescriptor(String id, String description, int minimumThreshold,
                                    int maximumThreshold, String thresholdUnit,
                                    String requiredPermission, String permissionDescription) {}
    public record ActionDescriptor(String id, String description, int maximumTextLength,
                                   String requiredPermission) {}

    private static final Set<String> BLOCKED_CAPABILITY_IDS = Set.of(
            "player_movement", "camera_control", "auto_aim", "game_exit",
            "nearby_players_read", "player_list_read"
    );

    private static final Map<String, String> READ_CAPABILITIES = Map.of(
            "player_status_read", "Разрешает читать здоровье, еду и насыщение, опыт, воздух, прочность экипировки и состояния самого игрока (земля, спринт, красться, плавание, вода, карабканье, полёт, лава, мокрый). Не включает координаты, инвентарь или данные мира. Требуется явная подписка.",
            "world_info_read", "Разрешает читать время суток, измерение, погоду, биом и категорию и тип уже обнаруженной структуры мира. Требуется явная подписка.",
            "inventory_read", "Разрешает читать номера слотов, ID предметов, количество и выбранный слот хотбара в инвентаре.",
            "player_position_read", "Разрешает читать только собственные целочисленные координаты блока текущего игрока (X/Y/Z), включая высоту Y. Имена и местоположение других игроков недоступны. Требуется явная подписка."
    );

    /** All permission IDs the model may declare in a generated module. */
    private static final Map<String, String> BASE_PERMISSION_CATALOG = Map.of(
            "hud_notify", "Разрешает показывать уведомления VECTOR на HUD.",
            "chat_send", "Разрешает отправлять обычный текст в чат; slash-команды запрещены.",
            "player_status_read", "Разрешает читать здоровье, еду и насыщение, опыт, воздух, прочность экипировки и состояния самого игрока; не включает координаты, инвентарь или данные мира.",
            "world_info_read", "Разрешает читать время, измерение, погоду, биом и тип уже обнаруженной структуры.",
            "inventory_read", "Разрешает читать занятые слоты, ID предметов, количество и выбранный слот хотбара.",
            "player_position_read", "Разрешает читать только собственные целочисленные координаты блока текущего игрока X/Y/Z, включая высоту Y. Данные других игроков недоступны.",
            "status_effects_read", "Разрешает проверять ID активных эффектов, оставшееся время и уровень эффектов зелий текущего игрока. Данные других игроков не читаются.",
            "chat_read", "Разрешает локально проверять текст сообщений, полученных клиентом в игровом чате, по заданным словам и фразам. Текст остаётся на клиенте и не отправляется ИИ-провайдеру."
    );

    private static final Map<String, TriggerDescriptor> TRIGGERS = Map.ofEntries(
            Map.entry("chat_message_contains", new TriggerDescriptor("chat_message_contains",
                    "Срабатывает, когда сообщение, полученное в игровом чате, содержит указанную буквальную фразу без учёта регистра и пунктуации.",
                    1, 1, "совпадение с фразой", "chat_read",
                    "Разрешает локально проверять полученные сообщения игрового чата по указанным словам и фразам; текст не передаётся ИИ-провайдеру.")),
            Map.entry("hunger_below", new TriggerDescriptor("hunger_below",
                    "Срабатывает, когда уровень еды игрока ниже порога.", 1, 19, "единиц еды",
                    "player_status_read", "Разрешает читать здоровье, голод и сводку прочности экипировки.")),
            Map.entry("saturation_below", new TriggerDescriptor("saturation_below",
                    "Срабатывает, когда насыщение еды игрока ниже порога.", 1, 20, "единиц насыщения",
                    "player_status_read", "Разрешает читать уровень насыщения еды игрока.")),
            Map.entry("status_effect_active", new TriggerDescriptor("status_effect_active",
                    "Срабатывает, пока у текущего игрока активен указанный эффект зелья.", 1, 1,
                    "значение 1 (активен)", "status_effects_read",
                    "Разрешает читать ID, оставшееся время и уровень эффектов зелий только у текущего игрока.")),
            Map.entry("status_effect_absent", new TriggerDescriptor("status_effect_absent",
                    "Срабатывает, пока у текущего игрока отсутствует указанный эффект зелья.", 1, 1,
                    "значение 1 (отсутствует)", "status_effects_read",
                    "Разрешает читать ID, оставшееся время и уровень эффектов зелий только у текущего игрока.")),
            Map.entry("status_effect_duration_below", new TriggerDescriptor("status_effect_duration_below",
                    "Срабатывает, когда оставшееся время активного эффекта текущего игрока меньше порога.", 1, 72000,
                    "тиков эффекта (20 тиков = 1 секунда)", "status_effects_read",
                    "Разрешает читать ID, оставшееся время и уровень эффектов зелий только у текущего игрока.")),
            Map.entry("status_effect_level_at_least", new TriggerDescriptor("status_effect_level_at_least",
                    "Срабатывает, когда уровень указанного активного эффекта текущего игрока не ниже порога.", 1, 256,
                    "уровней эффекта (усилитель + 1)", "status_effects_read",
                    "Разрешает читать ID, оставшееся время и уровень эффектов зелий только у текущего игрока.")),
            Map.entry("health_below", new TriggerDescriptor("health_below",
                    "Срабатывает, когда здоровье игрока ниже порога.", 1, 19, "единиц здоровья",
                    "player_status_read", "Разрешает читать здоровье, голод и сводку прочности экипировки.")),
            Map.entry("health_at_most", new TriggerDescriptor("health_at_most",
                    "Срабатывает, когда здоровье игрока не превышает порог.", 0, 20, "HP (включительно)",
                    "player_status_read", "Разрешает читать здоровье игрока.")),
            Map.entry("durability_below", new TriggerDescriptor("durability_below",
                    "Срабатывает, когда прочность любого удерживаемого или надетого предмета ниже процента.", 1, 99, "процентов прочности",
                    "player_status_read", "Разрешает читать здоровье, голод и сводку прочности экипировки.")),
            Map.entry("experience_level_below", new TriggerDescriptor("experience_level_below",
                    "Срабатывает, когда уровень опыта игрока ниже порога.", 1, 21863, "уровней опыта",
                    "player_status_read", "Разрешает читать здоровье, голод, уровень опыта, запас воздуха и сводку прочности экипировки.")),
            Map.entry("air_below", new TriggerDescriptor("air_below",
                    "Срабатывает, когда оставшийся запас воздуха игрока ниже порога.", 1, 299, "единиц воздуха",
                    "player_status_read", "Разрешает читать здоровье, голод, опыт, запас воздуха и сводку прочности экипировки.")),
            Map.entry("world_time_below", new TriggerDescriptor("world_time_below",
                    "Срабатывает, когда время текущих суток мира меньше порога (0..23999).", 1, 23999, "тиков времени суток",
                    "world_info_read", "Разрешает читать время суток, измерение и состояние погоды мира.")),
            Map.entry("world_dimension", new TriggerDescriptor("world_dimension",
                    "Срабатывает в выбранном измерении: 0 обычный мир, 1 Незер, 2 Энд.",
                    0, 2, "код измерения (0 обычный мир, 1 Незер, 2 Энд)",
                    "world_info_read", "Разрешает читать измерение мира.")),
            Map.entry("biome_category", new TriggerDescriptor("biome_category",
                    "Срабатывает в выбранной категории биома игрока (0..12).",
                    0, 12, "код категории биома: 0 пустыня, 1 джунгли, 2 океан, 3 снежный, 4 лес, 5 равнины, 6 саванна, 7 болото, 8 бедлендс, 9 тайга, 10 грибные поля, 11 Незер, 12 Энд",
                    "world_info_read", "Разрешает читать биом в позиции игрока.")),
            Map.entry("player_y_below", new TriggerDescriptor("player_y_below",
                    "Срабатывает, когда высота игрока Y ниже заданного значения (-2048..2048).",
                    -2048, 2048, "порог высоты игрока по координате Y",
                    "player_position_read", "Разрешает читать высоту игрока по координате Y.")),
            Map.entry("player_y_above", new TriggerDescriptor("player_y_above",
                    "Срабатывает, когда высота игрока Y выше заданного значения (-2048..2048).",
                    -2048, 2048, "порог высоты игрока по координате Y",
                    "player_position_read", "Разрешает читать высоту игрока по координате Y.")),
            Map.entry("player_x_below", new TriggerDescriptor("player_x_below",
                    "Срабатывает, когда координата блока игрока X ниже порога (-30000001..30000001); значения ±30000001 нужны для включения крайних координат зоны.",
                    -30_000_001, 30_000_001, "порог координаты блока X",
                    "player_position_read", "Разрешает читать координату блока игрока X.")),
            Map.entry("player_x_above", new TriggerDescriptor("player_x_above",
                    "Срабатывает, когда координата блока игрока X выше порога (-30000001..30000001); значения ±30000001 нужны для включения крайних координат зоны.",
                    -30_000_001, 30_000_001, "порог координаты блока X",
                    "player_position_read", "Разрешает читать координату блока игрока X.")),
            Map.entry("player_z_below", new TriggerDescriptor("player_z_below",
                    "Срабатывает, когда координата блока игрока Z ниже порога (-30000001..30000001); значения ±30000001 нужны для включения крайних координат зоны.",
                    -30_000_001, 30_000_001, "порог координаты блока Z",
                    "player_position_read", "Разрешает читать координату блока игрока Z.")),
            Map.entry("player_z_above", new TriggerDescriptor("player_z_above",
                    "Срабатывает, когда координата блока игрока Z выше порога (-30000001..30000001); значения ±30000001 нужны для включения крайних координат зоны.",
                    -30_000_001, 30_000_001, "порог координаты блока Z",
                    "player_position_read", "Разрешает читать координату блока игрока Z.")),
            Map.entry("block_below_is", new TriggerDescriptor("block_below_is",
                    "Срабатывает, когда блок непосредственно под текущим игроком совпадает с registry ID.", 1, 1,
                    "значение 1 (совпадение)", "world_info_read",
                    "Разрешает читать ID одного блока непосредственно под текущим игроком.")),
            Map.entry("block_light_below", new TriggerDescriptor("block_light_below",
                    "Срабатывает, когда уровень блочного света в блоке непосредственно под игроком ниже порога.",
                    1, 15, "уровней блочного света (0..15)", "world_info_read",
                    "Разрешает читать локальные уровни света около текущей позиции игрока.")),
            Map.entry("sky_light_below", new TriggerDescriptor("sky_light_below",
                    "Срабатывает, когда уровень небесного света в блоке непосредственно под игроком ниже порога.",
                    1, 15, "уровней небесного света (0..15)", "world_info_read",
                    "Разрешает читать локальные уровни света около текущей позиции игрока.")),
            Map.entry("structure_category", new TriggerDescriptor("structure_category",
                    "Срабатывает внутри выбранной категории уже обнаруженной структуры (0..16).",
                    0, 16, "код категории структуры: 0 деревня, 1 шахта, 2 аванпост, 3 пустынный храм, 4 иглу, 5 храм джунглей, 6 хижина ведьмы, 7 крепость, 8 океанский монумент, 9 руины океана, 10 затонувший корабль, 11 разрушенный портал, 12 крепость Незера, 13 бастион, 14 город Энда, 15 лесной особняк, 16 древний город",
                    "world_info_read", "Разрешает читать тип структуры в текущем уже загруженном чанке.")),
            Map.entry("world_time_period", new TriggerDescriptor("world_time_period",
                    "Срабатывает в выбранной части суток: 0 рассвет, 1 день, 2 закат, 3 ночь.",
                    0, 3, "код периода суток (0 рассвет, 1 день, 2 закат, 3 ночь)",
                    "world_info_read", "Разрешает читать время суток мира.")),
            Map.entry("weather_raining", new TriggerDescriptor("weather_raining",
                    "Срабатывает, пока в текущем мире идёт дождь или снег.", 1, 1, "значение 1 (включено)",
                    "world_info_read", "Разрешает читать время суток, измерение и состояние погоды мира.")),
            Map.entry("weather_thundering", new TriggerDescriptor("weather_thundering",
                    "Срабатывает, пока в текущем мире гроза.", 1, 1, "значение 1 (включено)",
                    "world_info_read", "Разрешает читать время суток, измерение и состояние погоды мира.")),
            Map.entry("weather_clear", new TriggerDescriptor("weather_clear",
                    "Срабатывает, когда в мире нет дождя и грозы.", 1, 1, "значение 1 (включено)",
                    "world_info_read", "Разрешает читать состояние погоды мира.")),
            Map.entry("selected_hotbar_slot", new TriggerDescriptor("selected_hotbar_slot",
                    "Срабатывает, когда выбран указанный слот хотбара (0..8).", 0, 8, "номер слота хотбара",
                    "inventory_read", "Разрешает читать занятые слоты, ID предметов, количество и выбранный слот хотбара.")),
            Map.entry("selected_hotbar_item_is", new TriggerDescriptor("selected_hotbar_item_is",
                    "Срабатывает, когда в выбранном слоте хотбара находится предмет с точным registry ID.",
                    1, 1, "значение 1 (совпадение)", "inventory_read",
                    "Разрешает читать выбранный слот хотбара и ID предмета.")),
            Map.entry("offhand_item_is", new TriggerDescriptor("offhand_item_is",
                    "Срабатывает, когда во второй руке текущего игрока находится предмет с указанным registry ID.",
                    1, 1, "значение 1 (совпадение)", "inventory_read",
                    "Разрешает читать ID предмета только во второй руке текущего игрока.")),
            Map.entry("armor_item_equipped", new TriggerDescriptor("armor_item_equipped",
                    "Срабатывает, когда текущий игрок носит предмет с указанным registry ID в одном из слотов брони.",
                    1, 1, "значение 1 (совпадение)", "inventory_read",
                    "Разрешает читать ID предметов только в четырёх слотах брони текущего игрока.")),
            Map.entry("selected_hotbar_item_count_below", new TriggerDescriptor("selected_hotbar_item_count_below",
                    "Срабатывает, когда количество предметов в выбранном слоте меньше порога (1..99).",
                    1, 99, "количество предметов в выбранном слоте",
                    "inventory_read", "Разрешает читать занятые слоты, ID предметов, количество и выбранный слот хотбара.")),
            Map.entry("selected_hotbar_item_empty", new TriggerDescriptor("selected_hotbar_item_empty",
                    "Срабатывает, когда выбранный слот хотбара пуст.", 1, 1, "значение 1 (включено)",
                    "inventory_read", "Разрешает читать выбранный слот и количество предметов.")),
            Map.entry("inventory_empty", new TriggerDescriptor("inventory_empty",
                    "Срабатывает, когда все слоты инвентаря пусты.", 1, 1, "значение 1 (включено)",
                    "inventory_read", "Разрешает читать количество занятых слотов инвентаря.")),
            Map.entry("inventory_occupied_slots_below", new TriggerDescriptor("inventory_occupied_slots_below",
                    "Срабатывает, когда число занятых слотов инвентаря меньше порога.", 1, 41,
                    "занятых слотов (из 41)", "inventory_read",
                    "Разрешает читать количество занятых слотов инвентаря.")),
            Map.entry("inventory_item_count_below", new TriggerDescriptor("inventory_item_count_below",
                    "Срабатывает, когда суммарное количество предмета с указанным registry ID в инвентаре ниже порога.",
                    1, VectorInventorySnapshot.MAX_TOTAL_ITEM_COUNT, "предметов по всему инвентарю",
                    "inventory_read", "Разрешает читать ID предметов и количество в собственном инвентаре.")),
            Map.entry("inventory_item_count_at_least", new TriggerDescriptor("inventory_item_count_at_least",
                    "Срабатывает, когда суммарное количество предмета с указанным registry ID в инвентаре не меньше порога.",
                    1, VectorInventorySnapshot.MAX_TOTAL_ITEM_COUNT, "предметов по всему инвентарю",
                    "inventory_read", "Разрешает читать ID предметов и количество в собственном инвентаре.")),
            Map.entry("player_on_ground", new TriggerDescriptor("player_on_ground",
                    "Срабатывает, пока игрок стоит на земле.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать здоровье, голод, опыт, воздух, прочность экипировки и состояние игрока.")),
            Map.entry("player_sprinting", new TriggerDescriptor("player_sprinting",
                    "Срабатывает, пока игрок бежит спринтом.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать здоровье, голод, опыт, воздух, прочность экипировки и состояние игрока.")),
            Map.entry("player_sneaking", new TriggerDescriptor("player_sneaking",
                    "Срабатывает, пока игрок крадётся.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока.")),
            Map.entry("player_swimming", new TriggerDescriptor("player_swimming",
                    "Срабатывает, пока игрок плывёт.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока.")),
            Map.entry("player_in_water", new TriggerDescriptor("player_in_water",
                    "Срабатывает, пока игрок находится в воде.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока.")),
            Map.entry("player_climbing", new TriggerDescriptor("player_climbing",
                    "Срабатывает, пока игрок карабкается по лестнице или лозе.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока.")),
            Map.entry("player_fall_flying", new TriggerDescriptor("player_fall_flying",
                    "Срабатывает, пока игрок планирует на элитрах.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока.")),
            Map.entry("player_in_lava", new TriggerDescriptor("player_in_lava",
                    "Срабатывает, пока игрок находится в лаве.", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока.")),
            Map.entry("player_wet", new TriggerDescriptor("player_wet",
                    "Срабатывает, пока игрок мокрый (в воде или под дождём).", 1, 1, "значение 1 (включено)",
                    "player_status_read", "Разрешает читать состояние игрока."))
    );
    private static final Map<String, ActionDescriptor> ACTIONS = Map.of(
            "notify", new ActionDescriptor("notify",
                    "Показывает игроку короткое текстовое уведомление на HUD; не отправляет сообщение в чат.",
                    MAX_NOTIFICATION_LENGTH, "hud_notify"),
            "chat_send", new ActionDescriptor("chat_send",
                    "Отправляет обычное текстовое сообщение в игровой чат. Slash-команды запрещены.",
                    MAX_CHAT_MESSAGE_LENGTH, "chat_send")
    );

    private VectorExtensionSdk() {}

    public static Set<String> getTriggerIds() {
        return TRIGGERS.keySet();
    }

    public static Set<String> getActionIds() {
        return ACTIONS.keySet();
    }

    public static Set<String> getBlockedCapabilityIds() {
        return BLOCKED_CAPABILITY_IDS;
    }

    public static Map<String, String> getReadCapabilities() {
        return READ_CAPABILITIES;
    }

    public static Map<String, String> getPermissionCatalog() {
        // Operation permissions are derived from the operation registry, so a new
        // safe adapter automatically becomes a visible, default-off permission.
        Map<String, String> catalog = new java.util.LinkedHashMap<>(BASE_PERMISSION_CATALOG);
        catalog.putAll(getTriggerPermissions());
        catalog.putAll(VectorOperationRegistry.getRequiredPermissions());
        return Map.copyOf(catalog);
    }

    public static final int MAX_CHAT_PHRASE_LENGTH = 100;

    /** Whether a trigger needs a literal phrase from the declarative chat matcher. */
    public static boolean requiresChatPhrase(String triggerId) {
        return "chat_message_contains".equals(triggerId);
    }

    /** Normalizes chat text for bounded, literal, locale-independent phrase matching. */
    public static String normalizeChatMatchText(String value) {
        if (value == null || value.isBlank()) return "";
        String withoutFormatting = value.replaceAll("(?i)§[0-9A-FK-OR]", " ");
        return withoutFormatting.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim().replaceAll("\\s+", " ");
    }

    public static boolean isValidChatPhrase(String phrase) {
        if (phrase == null || phrase.length() > MAX_CHAT_PHRASE_LENGTH) return false;
        String normalized = normalizeChatMatchText(phrase);
        return normalized.length() >= 2 && normalized.length() <= MAX_CHAT_PHRASE_LENGTH;
    }

    private static final Set<String> ITEM_ID_TRIGGERS = Set.of(
            "inventory_item_count_below", "inventory_item_count_at_least", "selected_hotbar_item_is",
            "offhand_item_is", "armor_item_equipped"
    );

    private static final Set<String> BLOCK_ID_TRIGGERS = Set.of("block_below_is");
    private static final Set<String> STATUS_EFFECT_ID_TRIGGERS = Set.of(
            "status_effect_active", "status_effect_absent",
            "status_effect_duration_below", "status_effect_level_at_least"
    );
    private static final Set<String> STATUS_EFFECT_SNAPSHOT_TRIGGERS = Set.of(
            "status_effect_active", "status_effect_absent",
            "status_effect_duration_below", "status_effect_level_at_least"
    );
    private static final Set<String> WORLD_SNAPSHOT_TRIGGERS = Set.of(
            "block_below_is", "block_light_below", "sky_light_below"
    );

    /** Whether a declarative trigger must carry a namespaced block registry ID. */
    public static boolean requiresBlockId(String triggerId) {
        return BLOCK_ID_TRIGGERS.contains(triggerId);
    }

    /** Whether a declarative trigger must carry a namespaced status-effect registry ID. */
    public static boolean requiresStatusEffectId(String triggerId) {
        return STATUS_EFFECT_ID_TRIGGERS.contains(triggerId);
    }

    /** Whether a declarative trigger requires the active-status-effect snapshot. */
    public static boolean requiresStatusEffectSnapshot(String triggerId) {
        return STATUS_EFFECT_SNAPSHOT_TRIGGERS.contains(triggerId);
    }

    /** Validates a bounded namespaced status-effect registry identifier. */
    public static boolean isValidStatusEffectId(String effectId) {
        return effectId != null && effectId.length() >= 3
                && effectId.length() <= VectorStatusEffectSnapshot.MAX_EFFECT_ID_LENGTH
                && effectId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    /** Whether a declarative trigger requires the local world snapshot. */
    public static boolean requiresWorldSnapshot(String triggerId) {
        return WORLD_SNAPSHOT_TRIGGERS.contains(triggerId);
    }

    /** Validates a bounded namespaced block registry identifier. */
    public static boolean isValidBlockId(String blockId) {
        return blockId != null && blockId.length() >= 3 && blockId.length() <= 128
                && blockId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    /** Whether a declarative trigger must carry a namespaced item registry ID. */
    public static boolean requiresItemId(String triggerId) {
        return ITEM_ID_TRIGGERS.contains(triggerId);
    }

    /** Validates the bounded registry-ID syntax used by inventory snapshots. */
    public static boolean isValidItemId(String itemId) {
        return itemId != null && itemId.length() >= 3
                && itemId.length() <= VectorInventorySnapshot.MAX_ITEM_ID_LENGTH
                && itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    public static TriggerDescriptor getTrigger(String id) {
        return TRIGGERS.get(id);
    }

    public static ActionDescriptor getAction(String id) {
        return ACTIONS.get(id);
    }

    /** Permission required to evaluate a trigger against live player data. */
    public static String getRequiredPermission(String triggerId) {
        TriggerDescriptor descriptor = TRIGGERS.get(triggerId);
        return descriptor == null ? null : descriptor.requiredPermission();
    }

    public static Map<String, String> getTriggerPermissions() {
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (TriggerDescriptor descriptor : TRIGGERS.values()) {
            result.put(descriptor.requiredPermission(), descriptor.permissionDescription());
        }
        return Map.copyOf(result);
    }

    /**
     * Compact contract for module generation. The full model contract also documents
     * worker capabilities and streaming details which are irrelevant to JSON module
     * generation and can crowd the actual schema out of provider prompt limits.
     */
    public static String getModuleGenerationContract() {
        StringBuilder contract = new StringBuilder(4096);
        contract.append("VECTOR module schema v3. Root keys: displayName (string), cooldownSeconds (integer ")
                .append(MIN_COOLDOWN_SECONDS).append("..").append(MAX_COOLDOWN_SECONDS)
                .append("), triggers (array 1..8), operations (array 1..8), optional matchMode=any|all, optional fireMode=repeat|on_enter. ")
                .append("No other root keys. Each trigger has type (string) and threshold (integer); chat_message_contains also requires phrase (literal text, 2..100 characters); inventory item count, selected hotbar, offhand and armor triggers also require itemId, block_below_is requires blockId, and status-effect triggers require statusEffectId. ")
                .append("Each operation has exactly id and arguments; arguments has exactly message (string). ")
                .append("Extra fields: phrase only for chat_message_contains; itemId only for item checks, blockId only for block_below_is, statusEffectId only for status-effect checks; all IDs are exact namespaced registry IDs. ")
                .append("Do not output permissions: VECTOR infers permissions from triggers/operations and leaves all disabled by default. ")
                .append("Conditions use strict comparison: *_below means current value < threshold; *_above means current value > threshold. matchMode defaults to any. ")
                .append("Russian mapping: health values are HP points on a 0..20 scale, where 2 HP = 1 full heart. «ниже 4 HP» => health_below threshold 4; «ниже 4 сердец» => health_below threshold 8; «4 HP или меньше» => health_at_most threshold 4; «4 сердца или меньше» => health_at_most threshold 8. health_below is strict (<); health_at_most is inclusive (<=). \\n")
                .append("Notification choice: follow the user's requested output exactly. For voice only with no text announcement or toast, use voice.speak. For voice plus a visible private toast, use hud.notify_voice. For text only, use hud.notify. Never add text when the user asked for voice only; never add speech when the user asked for text only. Do not use chat.send unless the user specifically asks for a Minecraft chat message. \\n")
                .append("«следи за набором в полицию/мэрию/больницу» => chat_message_contains triggers with threshold=1 and separate literal phrase values such as «набор в полицию», «набор в мэрию», «приглашаем на работу», «требуются сотрудники». Use matchMode=any for alternatives and fireMode=repeat with cooldownSeconds. This watches messages delivered to the local game chat; chat text stays local and is never sent to the AI provider. Requires chat_read. Do not create chat.send operations. \\n")
                .append("«еда ниже 5» => hunger_below threshold 5; «4 или меньше иконок еды» => hunger_below threshold 9; saturation_below is separate 0..20. \\n")
                .append("«скорость активна/отсутствует» => status_effect_active/status_effect_absent with statusEffectId=minecraft:speed; «скорость меньше 5 секунд» => status_effect_duration_below threshold 100; «сила II или выше» => status_effect_level_at_least threshold 2. \\n")
                .append("«блок под ногами — камень» => block_below_is blockId=minecraft:stone; block_light_below/sky_light_below inspect that block. \\n")
                .append("«выбран алмазный меч» => selected_hotbar_item_is; «факел во второй руке» => offhand_item_is; «на мне элитры» => armor_item_equipped; «алмазов в инвентаре меньше 5» => inventory_item_count_below itemId=minecraft:diamond threshold=5. \\n")
                .append("durability_below threshold 20 means lowest remaining durability; «когда идёт дождь» => weather_raining; «в лаве» => player_in_lava. \\n")
                .append("«здоровье ниже 10 HP И я в Незере» => matchMode all; «когда здоровье падает ниже 10 HP» => fireMode on_enter; «пока ниже» => repeat with cooldownSeconds. \\n")
                .append("Use only listed trigger IDs; if unsupported, return unsupported. \n")
                .append("Supported triggers and allowed threshold ranges:\n");
        for (TriggerDescriptor trigger : TRIGGERS.values().stream()
                .sorted(java.util.Comparator.comparing(TriggerDescriptor::id)).toList()) {
            contract.append("- ").append(trigger.id()).append(" threshold ")
                    .append(trigger.minimumThreshold()).append("..")
                    .append(trigger.maximumThreshold()).append(" ")
                    .append(trigger.thresholdUnit()).append(".\n");
        }
        contract.append("Supported operations:\n");
        for (Map.Entry<String, String> operation : VectorOperationRegistry.getCatalog().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            contract.append("- ").append(operation.getKey()).append(": ")
                    .append(operation.getValue()).append("\n");
        }
        contract.append("Args: hud.notify <= ").append(MAX_NOTIFICATION_LENGTH)
                .append("; chat.send <= ").append(MAX_CHAT_MESSAGE_LENGTH).append(" (no slash); ")
                .append("hud.sound=success|alert|reminder; inventory.select_hotbar_slot=1..9; player.eat_food=until_full. ")
                .append("Each trigger automatically adds its required read permission; each operation adds its own permission. ")
                .append("All permissions are off until the player explicitly enables them. ")
                .append("No Java, scripts, commands, arbitrary game actions, camera/player movement, or reading other players. ")
                .append("If unsupported, return only {\\\"error\\\":\\\"unsupported\\\",\\\"reason\\\":\\\"...\\\"}.");
        return contract.toString();
    }

    /** Contract text embedded into isolated model requests; generated output is still validated separately. */
    public static String getModelContract() {
        return "SDK API version: " + API_VERSION + ". Поддерживаемые события:\n"
                + "chat_message_contains: threshold=1 and a literal phrase of 2..100 characters; requires chat_read. Matching is case-insensitive and ignores punctuation; multiple phrases can be combined with matchMode=any/all. Messages are matched locally and are never sent to the AI provider.\n"
                + "hunger_below: порог 1..19 единиц еды;\n"
                + "saturation_below: порог 1..20 единиц насыщения еды; требуется player_status_read;\n"
                + "status_effect_active/status_effect_absent: threshold=1; status_effect_duration_below: threshold 1..72000 ticks; status_effect_level_at_least: threshold 1..256 (amplifier + 1). All require an exact namespaced statusEffectId and status_effects_read; current player only.\n"
                + "health_below: порог 1..19 единиц здоровья;\n"
                + "health_at_most: порог 0..20 HP включительно;\n"
                + "durability_below: порог 1..99 процентов оставшейся прочности удерживаемого или надетого предмета.\n"
                + "experience_level_below: порог 1..21863 уровней опыта игрока.\n"
                + "air_below: порог 1..299 единиц оставшегося запаса воздуха игрока.\n"
                + "world_time_below: порог 1..23999 тиков времени суток; для него требуется world_info_read.\n"
                + "block_below_is: threshold=1 and blockId is a namespaced block registry ID; compares only the block directly under the current player; requires world_info_read.\n"
                + "Example: block_below_is with blockId=minecraft:stone and threshold=1 checks exactly the block directly below the current player.\n"
                + "block_light_below/sky_light_below: threshold 1..15; compare block light or sky light at the block directly under the current player; -1 means unavailable; requires world_info_read.\n"
                + "world_dimension: порог 0 обычный мир (minecraft:overworld), 1 Незер (minecraft:the_nether), 2 Энд (minecraft:the_end); пользовательские измерения не совпадают; требуется world_info_read.\n"
                + "biome_category: порог 0 пустыня, 1 джунгли, 2 океан, 3 снежный биом, 4 лес, 5 равнины, 6 саванна, 7 болото, 8 бедлендс, 9 тайга, 10 грибные поля, 11 биомы Незера, 12 биомы Энда; неизвестные/пользовательские биомы не совпадают; требуется world_info_read.\n"
                + "player_y_below: порог -2048..2048 — срабатывает, когда координата Y игрока строго ниже порога; требуется player_position_read.\n"
                + "player_y_above: порог -2048..2048 — срабатывает, когда координата Y игрока строго выше порога; требуется player_position_read.\n"
                + "player_x_below/player_x_above: порог координаты блока X в диапазоне -30000001..30000001; сравнение строгое; требуется player_position_read.\n"
                + "player_z_below/player_z_above: порог координаты блока Z в диапазоне -30000001..30000001; сравнение строгое; требуется player_position_read.\n"
                + "structure_category: порог 0 деревня, 1 шахта, 2 аванпост, 3 пустынный храм, 4 иглу, 5 храм джунглей, 6 хижина ведьмы, 7 крепость, 8 океанский монумент, 9 руины океана, 10 затонувший корабль, 11 разрушенный портал, 12 крепость Незера, 13 бастион, 14 город Энда, 15 лесной особняк, 16 древний город; проверяются только уже загруженные чанки без поиска и генерации; требуется world_info_read.\n"
                + "world_time_period: порог 0 рассвет (0..999), 1 день (1000..11999), 2 закат (12000..12999), 3 ночь (13000..23999); требуется world_info_read.\n"
                + "weather_raining: порог 1 (включено), пока идёт дождь или снег; требуется world_info_read.\n"
                + "weather_thundering: порог 1 (включено), пока идёт гроза; требуется world_info_read.\n"
                + "weather_clear: порог 1 (включено), когда нет дождя и грозы; требуется world_info_read.\n"
                + "selected_hotbar_slot: порог 0..8 — номер выбранного слота хотбара; требуется inventory_read.\n"
                + "selected_hotbar_item_count_below: порог 1..99 — количество предметов в выбранном слоте меньше порога; требуется inventory_read.\n"
                + "selected_hotbar_item_is: threshold=1 and itemId is an exact namespaced item ID; checks the active hotbar slot; requires inventory_read;\n"
                + "selected_hotbar_item_empty: порог 1 (включено), когда выбранный слот хотбара пуст; требуется inventory_read.\n"
                + "inventory_empty: порог 1 (включено), когда все слоты инвентаря пусты; требуется inventory_read.\n"
                + "inventory_occupied_slots_below: порог 1..41 — число занятых слотов меньше порога; требуется inventory_read.\n"
                + "inventory_item_count_below/inventory_item_count_at_least: itemId is a namespaced item registry ID (for example minecraft:diamond); threshold 1..4059 counts matching items across all occupied slots of the current player inventory; requires inventory_read;\n"
                + "offhand_item_is: threshold=1 and exact itemId in the current player's offhand slot; requires inventory_read.\\n"
                + "armor_item_equipped: threshold=1 and exact itemId in one of the current player's four armor slots; requires inventory_read.\\n"
                + "player_on_ground: порог 1 (включено), пока игрок стоит на земле; требуется player_status_read.\n"
                + "player_sprinting: порог 1 (включено), пока игрок движется спринтом; требуется player_status_read.\n"
                + "player_sneaking: порог 1 (включено), пока игрок крадётся; требуется player_status_read.\n"
                + "player_swimming: порог 1 (включено), пока игрок плывёт; требуется player_status_read.\n"
                + "player_in_water: порог 1 (включено), пока игрок находится в воде; требуется player_status_read.\n"
                + "player_climbing: порог 1 (включено), пока игрок карабкается; требуется player_status_read.\n"
                + "player_fall_flying: порог 1 (включено), пока игрок планирует на элитрах; требуется player_status_read.\n"
                + "player_in_lava: порог 1 (включено), пока игрок находится в лаве; требуется player_status_read.\n"
                + "player_wet: порог 1 (включено), пока игрок мокрый (вода или дождь); требуется player_status_read.\n"


                + "Действие notify: HUD-уведомление до " + MAX_NOTIFICATION_LENGTH
                + " символов, требует отдельного разрешения hud_notify.\n"
                + "Действие chat_send: обычное сообщение в игровой чат до " + MAX_CHAT_MESSAGE_LENGTH
                + " символов, требует отдельного разрешения chat_send; сообщения, начинающиеся с '/', запрещены.\n"
                + "cooldownSeconds: " + MIN_COOLDOWN_SECONDS + ".." + MAX_COOLDOWN_SECONDS + ". "
                + "Read capability player_position_read: после явной подписки position_snapshot_subscribe=subscribe worker получает position_snapshot не чаще двух раз в секунду ТОЛЬКО с собственными целочисленными координатами блока текущего игрока x, y, z. Имена, список и координаты других игроков недоступны. Точные дробные координаты, направление взгляда, скорость и управление игроком не предоставляются. Для остановки используется unsubscribe; отзыв разрешения прекращает передачу.\n"
                + "Read capability inventory_read: после явной подписки inventory_snapshot_subscribe=subscribe worker получает событие inventory_snapshot не чаще одного раза в секунду. Снимок содержит только занятые слоты, номер слота, registry ID предмета, количество (1..99) и selectedSlot (0..8); NBT, компоненты, названия, ItemStack и изменяемые объекты не передаются. Требуется отдельное разрешение inventory_read; для остановки используется unsubscribe, отзыв разрешения прекращает передачу.\n"
                + "Read capability world_info_read: after explicit world_snapshot_subscribe, world_snapshot contains worldTime (0..23999), dimension, raining (boolean), thundering (boolean), blockBelowId, blockLight, skyLight, biomeCategory (-1..12) and structureCategory (-1..16). Structure lookup is limited to already loaded chunks; no nearby entities/players are scanned. Requires world_info_read; unsubscribe or permission revocation stops delivery.\n"
                + "player_snapshot is sent only after explicit player_snapshot_subscribe and player_status_read. It contains foodLevel (0..20), foodSaturation (-1 or 0..20), health, lowestEquippedDurabilityPercent (0..100 or -1), experienceLevel (-1 or 0..21863), airSupply (-1 or 0..300), onGround, sprinting, sneaking, swimming, touchingWater, climbing, fallFlying, inLava and wet. It contains no coordinates, inventory fields, world metadata, effects, Minecraft objects or mutable references.\n"
                + "Снимок world_snapshot и snapshot игрока не передаются worker автоматически: worker должен отправить capability_request с capability=world_snapshot_subscribe или player_snapshot_subscribe и message=subscribe. Каждый поток требует отдельного активного разрешения; unsubscribe или отзыв разрешения прекращает передачу.\n"
                + "Read capability player_position_read: position_snapshot_subscribe передаёт не чаще двух раз в секунду ТОЛЬКО собственные целочисленные координаты блока текущего игрока x, y, z. Имена, список и координаты других игроков, точные дробные координаты, направление взгляда, скорость и управление игроком недоступны.\n"
                + "Read capability inventory_read: inventory_snapshot_subscribe передаёт не чаще одного раза в секунду только занятые слоты, номер слота, registry ID предмета, количество и selectedSlot; NBT, компоненты, названия, ItemStack и изменяемые объекты не передаются.\n"
                + "Запрещённые возможности: player_movement, camera_control, auto_aim, game_exit, nearby_players_read, player_list_read. Управление передвижением, камерой, автонаведение, выход из игры и чтение списка/имён/координат других игроков не предоставляются.\n"
                + "Поле permissions НЕ включается в JSON schema v3: VECTOR автоматически выводит разрешения из triggers и operations; все разрешения выключены по умолчанию. Не добавляй поле permissions в корневой JSON.\n"
                + "Каталог декларативных операций: " + VectorOperationRegistry.getCatalog() + ". "
                + "Модуль schema v3 может содержать массив triggers (1..8 условий); matchMode=any запускает операции при любом условии, matchMode=all требует выполнения всех. "
                + "fireMode=repeat (по умолчанию) допускает повторные срабатывания с cooldownSeconds; fireMode=on_enter запускает одну попытку при переходе из ложных условий в истинные. "
                + "Модуль может содержать массив operations (1..8 элементов); каждый элемент имеет вид "
                + "{id: \"hud.notify\", arguments: {message: \"текст\"}}. "
                + "Поддерживаются hud.notify (hud_notify), chat.send (chat_send, без slash-команд), "
                + "hud.actionbar (hud_actionbar), hud.title (hud_title), hud.subtitle (hud_subtitle), "
                + "hud.sound (hud_sound, arguments.message строго success, alert или reminder; только три встроенных звука Minecraft). "
                + "Все операции проверяют разрешение непосредственно перед выполнением. Неизвестные ID отклоняются. "
                + "Другие события, действия, slash-команды, Java-код и произвольный доступ к Minecraft API не поддерживаются.";
    }
}