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

    public record TriggerDescriptor(String id, String description, int minimumThreshold,
                                    int maximumThreshold, String thresholdUnit) {}
    public record ActionDescriptor(String id, String description, int maximumTextLength,
                                   String requiredPermission) {}

    private static final Map<String, TriggerDescriptor> TRIGGERS = Map.of(
            "hunger_below", new TriggerDescriptor("hunger_below",
                    "Срабатывает, когда уровень еды игрока ниже порога.", 1, 19, "единиц еды"),
            "health_below", new TriggerDescriptor("health_below",
                    "Срабатывает, когда здоровье игрока ниже порога.", 1, 19, "единиц здоровья"),
            "durability_below", new TriggerDescriptor("durability_below",
                    "Срабатывает, когда прочность любого удерживаемого или надетого предмета ниже процента.", 1, 99, "процентов прочности")
    );
    private static final Map<String, ActionDescriptor> ACTIONS = Map.of(
            "notify", new ActionDescriptor("notify",
                    "Показывает игроку короткое текстовое уведомление; не меняет игровой мир.",
                    MAX_NOTIFICATION_LENGTH, "hud_notify")
    );

    private VectorExtensionSdk() {}

    public static Set<String> getTriggerIds() {
        return TRIGGERS.keySet();
    }

    public static Set<String> getActionIds() {
        return ACTIONS.keySet();
    }

    public static TriggerDescriptor getTrigger(String id) {
        return TRIGGERS.get(id);
    }

    public static ActionDescriptor getAction(String id) {
        return ACTIONS.get(id);
    }

    /** Contract text embedded into isolated model requests; generated output is still validated separately. */
    public static String getModelContract() {
        return "SDK API version: " + API_VERSION + ". Поддерживаемые события:\n"
                + "hunger_below: порог 1..19 единиц еды;\n"
                + "health_below: порог 1..19 единиц здоровья;\n"
                + "durability_below: порог 1..99 процентов оставшейся прочности удерживаемого или надетого предмета.\n"
                + "Единственное действие notify: короткое уведомление до " + MAX_NOTIFICATION_LENGTH
                + " символов, требует отдельного разрешения hud_notify.\n"
                + "cooldownSeconds: " + MIN_COOLDOWN_SECONDS + ".." + MAX_COOLDOWN_SECONDS + ". "
                + "Данные события доступны только через неизменяемый снимок: foodLevel (0..20), health (неотрицательное число), "
                + "lowestEquippedDurabilityPercent (0..100 или -1, если нет предметов с прочностью). "
                + "Снимок не содержит Minecraft-объектов, инвентаря, NBT, мира, сущностей или ссылок на изменяемые данные. "
                + "Он читается хостом на клиентском потоке и передаётся только как значения. Worker получает событие player_snapshot не чаще двух раз в секунду и только при активном разрешении player_status_read; отзыв разрешения немедленно прекращает доставку. "
                + "Доверенное расширение может подписаться на событие снимка через SDK, только если в манифесте объявлено и пользователем выдано разрешение player_status_read; подписка снимается при отключении расширения. "
                + "Другие события, действия, команды, Java-код и доступ к Minecraft API не поддерживаются.";
    }
}
