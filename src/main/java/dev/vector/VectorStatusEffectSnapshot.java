package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.registry.Registries;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Immutable, bounded status-effect data from the current player only.
 * No source entity, other player's state, or mutable Minecraft objects are retained.
 */
public final class VectorStatusEffectSnapshot {
    public static final int MAX_EFFECTS = 32;
    public static final int MAX_EFFECT_ID_LENGTH = 128;
    public static final int NO_DURATION_DATA = -2;
    public static final int INFINITE_DURATION = -1;
    public static final int NO_AMPLIFIER_DATA = -1;

    /** Duration is in game ticks; amplifier is the zero-based Minecraft effect amplifier. */
    public record EffectData(int durationTicks, int amplifier) {
        public EffectData {
            if (durationTicks < NO_DURATION_DATA || amplifier < NO_AMPLIFIER_DATA || amplifier > 255) {
                throw new IllegalArgumentException("Invalid bounded status-effect details");
            }
        }
    }

    private final Map<String, EffectData> effects;

    /** Compatibility constructor for ID-only snapshots; detail-dependent triggers fail closed. */
    public VectorStatusEffectSnapshot(Set<String> effectIds) {
        this(toUnknownDetails(effectIds));
    }

    public VectorStatusEffectSnapshot(Map<String, EffectData> effects) {
        if (effects == null || effects.size() > MAX_EFFECTS) {
            throw new IllegalArgumentException("effects must contain at most " + MAX_EFFECTS + " entries");
        }
        TreeMap<String, EffectData> validated = new TreeMap<>();
        for (Map.Entry<String, EffectData> entry : effects.entrySet()) {
            String id = entry.getKey();
            if (!VectorExtensionSdk.isValidStatusEffectId(id) || entry.getValue() == null) {
                throw new IllegalArgumentException("Invalid status-effect registry ID or data");
            }
            validated.put(id, entry.getValue());
        }
        this.effects = Map.copyOf(validated);
    }

    private static Map<String, EffectData> toUnknownDetails(Set<String> effectIds) {
        if (effectIds == null || effectIds.size() > MAX_EFFECTS) {
            throw new IllegalArgumentException("effectIds must contain at most " + MAX_EFFECTS + " entries");
        }
        Map<String, EffectData> values = new TreeMap<>();
        for (String id : effectIds) {
            values.put(id, new EffectData(NO_DURATION_DATA, NO_AMPLIFIER_DATA));
        }
        return values;
    }

    /** Compatibility view of exact namespaced active effect IDs. */
    public Set<String> effectIds() {
        return Set.copyOf(effects.keySet());
    }

    /** Returns true only for the exact namespaced status-effect registry ID. */
    public boolean contains(String effectId) {
        return VectorExtensionSdk.isValidStatusEffectId(effectId) && effects.containsKey(effectId);
    }

    /** Remaining game ticks, -1 for infinite, or -2 when unavailable/not active. */
    public int durationTicks(String effectId) {
        EffectData data = effects.get(effectId);
        return data == null ? NO_DURATION_DATA : data.durationTicks();
    }

    /** Human effect level (amplifier + 1), or 0 when unavailable/not active. */
    public int effectLevel(String effectId) {
        EffectData data = effects.get(effectId);
        return data == null || data.amplifier() == NO_AMPLIFIER_DATA ? 0 : data.amplifier() + 1;
    }

    /** Captures active effect ID, remaining duration and amplifier from the current player only. */
    public static VectorStatusEffectSnapshot capture(MinecraftClient client) {
        if (client == null || client.player == null) return null;
        TreeMap<String, EffectData> values = new TreeMap<>();
        for (StatusEffectInstance effect : client.player.getStatusEffects()) {
            if (effect == null) continue;
            var registryId = Registries.STATUS_EFFECT.getId(effect.getEffectType());
            if (registryId == null) continue;
            String id = registryId.toString();
            if (!VectorExtensionSdk.isValidStatusEffectId(id)) continue;
            int duration = effect.getDuration() < 0 ? INFINITE_DURATION : effect.getDuration();
            int amplifier = Math.max(0, Math.min(255, effect.getAmplifier()));
            values.put(id, new EffectData(duration, amplifier));
        }
        // Keep the result deterministic and bounded even with unusually large modded effect sets.
        while (values.size() > MAX_EFFECTS) {
            values.pollLastEntry();
        }
        return new VectorStatusEffectSnapshot(values);
    }
}
