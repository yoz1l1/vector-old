package dev.vector;

import net.minecraft.client.MinecraftClient;

/**
 * Immutable, bounded world metadata. No mutable Minecraft objects cross the worker boundary.
 */
public record VectorWorldSnapshot(int worldTime, String dimension, boolean raining, boolean thundering) {
    public VectorWorldSnapshot {
        if (worldTime < 0 || worldTime >= 24_000) {
            throw new IllegalArgumentException("worldTime must be 0..23999");
        }
        if (dimension == null || dimension.isBlank() || dimension.length() > 128
                || !dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("dimension must be a bounded registry identifier");
        }
    }

    /** Captures only scalar world metadata on the Minecraft client thread. */
    public static VectorWorldSnapshot capture(MinecraftClient client) {
        if (client == null || client.world == null) return null;
        int time = (int) Math.floorMod(client.world.getTimeOfDay(), 24_000L);
        String dimension = client.world.getRegistryKey().getValue().toString();
        return new VectorWorldSnapshot(time, dimension,
                client.world.isRaining(), client.world.isThundering());
    }
}
