package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight, read-only Minecraft player checks that work without an AI provider.
 * These helpers only inspect the local player's state and never change the world.
 */
public final class VectorPlayerAssist {
    private VectorPlayerAssist() {}

    static String classifyRequest(String spokenText) {
        if (spokenText == null || spokenText.isBlank()) return "";
        String value = spokenText.toLowerCase(Locale.ROOT);
        if (containsAny(value, "координат", "где я нахожусь", "где я сейчас", "моя позиция",
                "мою позицию", "местополож", "в каком месте я")) return "position";
        if (containsAny(value, "кто передо мной", "кто стоит передо мной", "кто перед прицелом",
                "кто у прицела", "кто на прицеле", "кто рядом с курсором",
                "игрок передо мной", "игрок у прицела", "кто это передо мной",
                "какой ник у игрока передо мной", "распознай игрока передо мной")) return "nearby_player";
        if (!isStatusQuery(value)) return "";
        if (containsAny(value, "биом")) return "biome";
        if (containsAny(value, "погод", "дожд", "гроз", "снег")) return "weather";
        if (containsAny(value, "игровое время", "время в игре", "время суток",
                "времени в мире", "сколько сейчас времени", "какое сейчас время в мире",
                "который час в игре")) return "time";
        if (containsAny(value, "здоров", "сердц", "хп")) return "health";
        if (isHungerStatusQuestion(value)) return "hunger";
        if (containsAny(value, "опыт", "уровень игрока", "мой уровень", "сколько xp")) return "experience";
        if (containsAny(value, "эффект", "зель", "бафф", "дебафф")) return "effects";
        if (containsAny(value, "прочност", "износ", "сломается", "состояние брони", "состояние инструмента")) return "durability";
        if (containsAny(value, "блок под ног", "что под ногами", "подо мной", "блок подо мной",
                "свет под ногами", "блок прямо под ногами", "под ногами")) return "ground";
        return "";
    }

    static boolean isStatusQuery(String spokenText) {
        if (spokenText == null || spokenText.isBlank()) return false;
        String value = spokenText.toLowerCase(Locale.ROOT);
        if (containsAny(value, "напомин", "оповещ", "предупреж", "следи", "следить",
                "контролируй", "отслеживай", "просил", "попросил", "договаривались",
                "как улучш", "как повыс", "как восстанов", "как леч", "что делать",
                "сделай", "измени", "поменяй", "увелич", "уменьш")) return false;
        return containsAny(value, "сколько", "покажи", "проверь", "посмотри", "текущ",
                "сейчас", "насколько", "какой", "какая", "какое", "каком", "какие", "каких",
                "что за", "есть ли",
                "идёт ли", "идет ли", "где я", "где нахожусь", "моя позиция", "мою позицию",
                "местополож", "в каком месте я", "что под ногами", "подо мной",
                "блок под ногами", "назови", "определи");
    }

    static boolean isHungerStatusQuestion(String spokenText) {
        if (spokenText == null || spokenText.isBlank()) return false;
        String value = spokenText.toLowerCase(Locale.ROOT);

        if (!containsAny(value, "голод", "сытост", "уровень еды")) return false;
        // Requests for advice or automation are not status lookups. In particular,
        // "как быстро спустить голод" must reach the conversational AI, while
        // "следи за голодом" must reach the auto-eating command handler.
        if (containsAny(value, "как", "почему", "что делать", "спуст", "сниз", "пониз",
                "уменьш", "потрат", "убав", "нужн", "чтобы", "хватит", "расход",
                "следи", "следить", "контролируй",
                "отслеживай", "не давай", "поддерживай", "автоматическ",
                "автопоед", "автоед", "съешь", "ешь", "достань", "восполняй",
                "пополни", "покушай")) return false;

        return containsAny(value, "проверь", "покажи", "сколько", "какой",
                "насколько", "уровень", "текущий", "сейчас", "посмотри")
                || value.matches(".*голод\\s*[:=]?\\s*\\d+.*");
    }

    public static boolean tryHandle(MinecraftClient client, String spokenText) {
        if (client == null || client.player == null || client.world == null) return false;
        String type = classifyRequest(spokenText);
        if (type.isEmpty()) return false;
        String answer = switch (type) {
            case "position" -> position(client);
            case "biome" -> biome(client);
            case "weather" -> weather(client);
            case "time" -> worldTime(client);
            case "health" -> health(client);
            case "hunger" -> hunger(client);
            case "experience" -> experience(client);
            case "effects" -> effects(client);
            case "durability" -> durability(client);
            case "ground" -> ground(client);
            case "nearby_player" -> nearbyPlayer(client);
            default -> "";
        };
        if (answer.isBlank()) return false;
        VectorHud.setRequest(spokenText);
        VectorHud.setResponse(answer);
        VectorSessionContext.recordTurn(spokenText, answer);
        return true;
    }

    private static String position(MinecraftClient client) {
        BlockPos pos = client.player.getBlockPos();
        String dimension = client.world.getRegistryKey().getValue().toString();
        return "Твои координаты: X " + pos.getX() + ", Y " + pos.getY() + ", Z " + pos.getZ()
                + ". Измерение: " + dimension + ".";
    }

    private static String biome(MinecraftClient client) {
        String id = client.world.getBiome(client.player.getBlockPos()).getKey()
                .map(key -> key.getValue().toString()).orElse("неизвестный биом");
        return "Сейчас ты находишься в биоме " + id + ".";
    }

    private static String weather(MinecraftClient client) {
        if (client.world.isThundering()) return "Сейчас гроза. Будь внимателен к молниям.";
        if (client.world.isRaining()) return "Сейчас идёт дождь.";
        return "Сейчас осадков нет, погода ясная.";
    }

    private static String worldTime(MinecraftClient client) {
        long ticks = Math.floorMod(client.world.getTimeOfDay(), 24_000L);
        int totalMinutes = (int) (ticks * 24L * 60L / 24_000L + 6L * 60L) % (24 * 60);
        int hour = totalMinutes / 60;
        int minute = totalMinutes % 60;
        String phase = ticks < 12_000 ? "день" : "ночь";
        return String.format(Locale.ROOT, "Игровое время: %02d:%02d, сейчас %s.", hour, minute, phase);
    }

    private static String health(MinecraftClient client) {
        float current = client.player.getHealth();
        float maximum = client.player.getMaxHealth();
        float absorption = client.player.getAbsorptionAmount();
        return String.format(Locale.ROOT, "Здоровье: %.1f из %.1f сердец.%s",
                current / 2.0f, maximum / 2.0f,
                absorption > 0.0f ? String.format(Locale.ROOT, " Дополнительные сердца: %.1f.", absorption / 2.0f) : "");
    }

    private static String hunger(MinecraftClient client) {
        var manager = client.player.getHungerManager();
        return String.format(Locale.ROOT, "Голод: %d из 20. Насыщение: %.1f.",
                manager.getFoodLevel(), manager.getSaturationLevel());
    }

    private static String experience(MinecraftClient client) {
        return String.format(Locale.ROOT, "Уровень опыта: %d. Полоса опыта заполнена на %d процентов.",
                client.player.experienceLevel, Math.round(client.player.experienceProgress * 100.0f));
    }

    private static String effects(MinecraftClient client) {
        List<String> active = new ArrayList<>();
        for (StatusEffectInstance effect : client.player.getStatusEffects()) {
            if (effect == null) continue;
            var id = Registries.STATUS_EFFECT.getId(effect.getEffectType());
            if (id == null) continue;
            String remaining = effect.getDuration() < 0 ? "без ограничения"
                    : Math.max(0, effect.getDuration() / 20) + " сек.";
            active.add(id + " (" + remaining + ", уровень " + (effect.getAmplifier() + 1) + ")");
            if (active.size() >= 8) break;
        }
        return active.isEmpty() ? "Сейчас на тебе нет активных эффектов."
                : "Активные эффекты: " + String.join("; ", active) + ".";
    }

    private static String durability(MinecraftClient client) {
        List<String> items = new ArrayList<>();
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack == null || stack.isEmpty() || !stack.isDamageable()) continue;
            int max = stack.getMaxDamage();
            if (max <= 0) continue;
            int remaining = Math.max(0, max - stack.getDamage());
            int percent = Math.round(remaining * 100.0f / max);
            items.add(stack.getName().getString() + ": " + percent + "% прочности");
            if (items.size() >= 6) break;
        }
        return items.isEmpty() ? "В инвентаре нет предметов с ограниченной прочностью."
                : "Состояние снаряжения: " + String.join("; ", items) + ".";
    }

    private static String ground(MinecraftClient client) {
        BlockPos below = client.player.getBlockPos().down();
        var state = client.world.getBlockState(below);
        String block = state.getBlock().getName().getString();
        int blockLight = client.world.getLightLevel(LightType.BLOCK, below);
        int skyLight = client.world.getLightLevel(LightType.SKY, below);
        return "Под ногами: " + block + ". Освещённость: блок " + blockLight
                + " из 15, небо " + skyLight + " из 15.";
    }

    /**
     * Reads only a player intersecting the crosshair ray (with a small hitbox margin).
     * A block raycast is checked independently, so a player behind a wall is never returned.
     */
    private static String nearbyPlayer(MinecraftClient client) {
        PlayerEntity viewer = client.player;
        Vec3d start = viewer.getCameraPosVec(1.0F);
        Vec3d direction = viewer.getRotationVec(1.0F).normalize();
        Vec3d end = start.add(direction.multiply(5.0));

        BlockHitResult blockHit = client.world.raycast(new RaycastContext(
                start, end, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, viewer));
        double visibleDistance = blockHit.getType() == HitResult.Type.BLOCK
                ? start.distanceTo(blockHit.getPos()) : 5.0;

        Box searchArea = new Box(start, end).expand(0.4);
        PlayerEntity nearest = null;
        double nearestHitDistance = Double.MAX_VALUE;
        for (Entity entity : client.world.getOtherEntities(viewer, searchArea,
                candidate -> candidate instanceof PlayerEntity && candidate.isAlive()
                        && !candidate.isSpectator())) {
            PlayerEntity candidate = (PlayerEntity) entity;
            var intersection = candidate.getBoundingBox().expand(0.35).raycast(start, end);
            if (intersection.isEmpty()) continue;
            double hitDistance = start.distanceTo(intersection.get());
            if (hitDistance > 5.0 || hitDistance >= visibleDistance - 0.03) continue;
            if (hitDistance < nearestHitDistance) {
                nearest = candidate;
                nearestHitDistance = hitDistance;
            }
        }

        if (nearest == null) {
            return "В пределах пяти блоков по направлению прицела видимых игроков не обнаружено. "
                    + "Через стены я игроков не определяю.";
        }
        return String.format(Locale.ROOT,
                "В прицеле виден игрок «%s», расстояние примерно %.1f блока. Прямая видимость есть.",
                nearest.getName().getString(), nearestHitDistance);
    }

    private static boolean containsAny(String value, String... terms) {
        for (String term : terms) if (value.contains(term)) return true;
        return false;
    }
}
