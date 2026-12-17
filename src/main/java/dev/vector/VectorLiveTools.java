package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Read-only live views of player, nearby threats, effects and equipment. */
public final class VectorLiveTools {
    private VectorLiveTools() {}

    public record PlayerOverview(float health, float maxHealth, float absorption,
                                 int food, float saturation, int experienceLevel,
                                 int experiencePercent, int x, int y, int z,
                                 String dimension, String biome, String worldTime,
                                 String weather, int occupiedSlots) {}

    public record NearbyThreat(String name, int distance, int x, int y, int z) {}

    public record ActiveEffect(String id, String duration, int amplifier) {}

    public record EquipmentStatus(String name, int remaining, int maximum, int percent) {}

    public static PlayerOverview overview(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) return null;
        var player = client.player;
        BlockPos pos = player.getBlockPos();
        String dimension = client.world.getRegistryKey().getValue().toString();
        String biome = client.world.getBiome(pos).getKey()
                .map(key -> key.getValue().toString()).orElse("unknown");
        long ticks = Math.floorMod(client.world.getTimeOfDay(), 24_000L);
        int minutes = (int) (ticks * 1440L / 24_000L + 360L) % 1440;
        String time = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
        String weather = client.world.isThundering() ? "Гроза"
                : client.world.isRaining() ? "Осадки" : "Ясно";
        int occupied = 0;
        for (int slot = 0; slot < player.getInventory().size(); slot++) {
            ItemStack stack = player.getInventory().getStack(slot);
            if (stack != null && !stack.isEmpty()) occupied++;
        }
        return new PlayerOverview(player.getHealth(), player.getMaxHealth(),
                player.getAbsorptionAmount(), player.getHungerManager().getFoodLevel(),
                player.getHungerManager().getSaturationLevel(), player.experienceLevel,
                Math.round(player.experienceProgress * 100.0f),
                pos.getX(), pos.getY(), pos.getZ(), dimension, biome, time, weather, occupied);
    }

    /** Only hostile entities already present in the client's loaded world are listed. */
    public static List<NearbyThreat> nearbyThreats(MinecraftClient client, double radius, int limit) {
        if (client == null || client.player == null || client.world == null) return List.of();
        double boundedRadius = Math.max(1.0, Math.min(64.0, radius));
        int boundedLimit = Math.max(0, Math.min(20, limit));
        if (boundedLimit == 0) return List.of();

        List<NearbyThreat> threats = new ArrayList<>();
        for (Entity entity : client.world.getOtherEntities(client.player,
                client.player.getBoundingBox().expand(boundedRadius),
                candidate -> candidate instanceof HostileEntity)) {
            double distance = entity.getPos().distanceTo(client.player.getPos());
            BlockPos pos = entity.getBlockPos();
            threats.add(new NearbyThreat(entity.getName().getString(),
                    Math.max(0, (int) Math.round(distance)), pos.getX(), pos.getY(), pos.getZ()));
        }
        threats.sort(Comparator.comparingInt(NearbyThreat::distance)
                .thenComparing(NearbyThreat::name));
        return List.copyOf(threats.subList(0, Math.min(boundedLimit, threats.size())));
    }

    public static List<ActiveEffect> activeEffects(MinecraftClient client, int limit) {
        if (client == null || client.player == null) return List.of();
        int boundedLimit = Math.max(0, Math.min(24, limit));
        List<ActiveEffect> result = new ArrayList<>();
        for (StatusEffectInstance effect : client.player.getStatusEffects()) {
            if (effect == null || result.size() >= boundedLimit) continue;
            var id = Registries.STATUS_EFFECT.getId(effect.getEffectType());
            if (id == null) continue;
            result.add(new ActiveEffect(id.toString(),
                    formatDuration(effect.getDuration()), effect.getAmplifier() + 1));
        }
        return List.copyOf(result);
    }

    public static List<EquipmentStatus> equipment(MinecraftClient client, int limit) {
        if (client == null || client.player == null) return List.of();
        int boundedLimit = Math.max(0, Math.min(20, limit));
        List<EquipmentStatus> result = new ArrayList<>();
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack == null || stack.isEmpty() || !stack.isDamageable()) continue;
            int maximum = stack.getMaxDamage();
            if (maximum <= 0) continue;
            int remaining = Math.max(0, maximum - stack.getDamage());
            result.add(new EquipmentStatus(stack.getName().getString(), remaining, maximum,
                    Math.max(0, Math.min(100, Math.round(remaining * 100.0f / maximum)))));
        }
        result.sort(Comparator.comparingInt(EquipmentStatus::percent)
                .thenComparing(EquipmentStatus::name));
        return List.copyOf(result.subList(0, Math.min(boundedLimit, result.size())));
    }

    static String formatDuration(int ticks) {
        if (ticks < 0) return "∞";
        int seconds = Math.max(0, ticks / 20);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    static String durabilityLabel(int percent) {
        int bounded = Math.max(0, Math.min(100, percent));
        if (bounded <= 10) return "Критично";
        if (bounded <= 30) return "Низкая";
        if (bounded <= 60) return "Средняя";
        return "Хорошая";
    }
}
