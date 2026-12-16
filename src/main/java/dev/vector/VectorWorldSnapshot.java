package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;

/**
 * Immutable, bounded world metadata. No mutable Minecraft objects cross the worker boundary.
 * Local block and light values refer only to the block directly beneath the current player.
 */
public record VectorWorldSnapshot(int worldTime, String dimension, boolean raining, boolean thundering,
                                  String blockBelowId, int blockLight, int skyLight) {
    public static final String NO_BLOCK_DATA = "";
    public static final int NO_LIGHT_DATA = -1;

    /** Compatibility constructor for callers that only provide basic world metadata. */
    public VectorWorldSnapshot(int worldTime, String dimension, boolean raining, boolean thundering) {
        this(worldTime, dimension, raining, thundering,
                NO_BLOCK_DATA, NO_LIGHT_DATA, NO_LIGHT_DATA);
    }

    public VectorWorldSnapshot {
        if (worldTime < 0 || worldTime >= 24_000) {
            throw new IllegalArgumentException("worldTime must be 0..23999");
        }
        if (dimension == null || dimension.isBlank() || dimension.length() > 128
                || !dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("dimension must be a bounded registry identifier");
        }
        if (blockBelowId == null || (!blockBelowId.isEmpty()
                && (blockBelowId.length() > 128
                || !blockBelowId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")))) {
            throw new IllegalArgumentException("blockBelowId must be empty or a bounded registry identifier");
        }
        if (!isValidLight(blockLight) || !isValidLight(skyLight)) {
            throw new IllegalArgumentException("light values must be -1 or 0..15");
        }
    }

    private static boolean isValidLight(int value) {
        return value == NO_LIGHT_DATA || (value >= 0 && value <= 15);
    }

    /** Captures world metadata and only the block directly below the current player. */
    public static VectorWorldSnapshot capture(MinecraftClient client) {
        if (client == null || client.world == null || client.player == null) return null;
        int time = (int) Math.floorMod(client.world.getTimeOfDay(), 24_000L);
        String dimension = client.world.getRegistryKey().getValue().toString();
        BlockPos below = client.player.getBlockPos().down();
        String blockBelowId = Registries.BLOCK.getId(
                client.world.getBlockState(below).getBlock()).toString();
        int blockLight = client.world.getLightLevel(LightType.BLOCK, below);
        int skyLight = client.world.getLightLevel(LightType.SKY, below);
        return new VectorWorldSnapshot(time, dimension,
                client.world.isRaining(), client.world.isThundering(),
                blockBelowId, blockLight, skyLight);
    }
}
