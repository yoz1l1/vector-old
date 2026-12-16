package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.registry.Registries;

import java.util.Set;
import java.util.TreeSet;

/**
 * Immutable, bounded list of active status-effect registry IDs on the current player.
 * It carries no duration, amplifier, source entity, or other player's information.
 */
public record VectorStatusEffectSnapshot(Set<String> effectIds) {
    public static final int MAX_EFFECTS = 32;
    public static final int MAX_EFFECT_ID_LENGTH = 128;

    public VectorStatusEffectSnapshot {
        if (effectIds == null || effectIds.size() > MAX_EFFECTS) {
            throw new IllegalArgumentException("effectIds must contain at most " + MAX_EFFECTS + " entries");
        }
        TreeSet<String> validated = new TreeSet<>();
        for (String id : effectIds) {
            if (!VectorExtensionSdk.isValidStatusEffectId(id)) {
                throw new IllegalArgumentException("Invalid status-effect registry ID");
            }
            validated.add(id);
        }
        effectIds = Set.copyOf(validated);
    }

    /** Returns true only for the exact namespaced status-effect registry ID. */
    public boolean contains(String effectId) {
        return VectorExtensionSdk.isValidStatusEffectId(effectId) && effectIds.contains(effectId);
    }

    /** Captures active effect IDs from the current player only, on the client thread. */
    public static VectorStatusEffectSnapshot capture(MinecraftClient client) {
        if (client == null || client.player == null) return null;
        TreeSet<String> ids = new TreeSet<>();
        for (StatusEffectInstance effect : client.player.getStatusEffects()) {
            if (effect == null) continue;
            String id = Registries.STATUS_EFFECT.getId(effect.getEffectType()).toString();
            if (VectorExtensionSdk.isValidStatusEffectId(id)) {
                ids.add(id);
            }
        }
        // Keep the result deterministic and bounded even with unusually large modded effect sets.
        while (ids.size() > MAX_EFFECTS) {
            ids.pollLast();
        }
        return new VectorStatusEffectSnapshot(ids);
    }
}
