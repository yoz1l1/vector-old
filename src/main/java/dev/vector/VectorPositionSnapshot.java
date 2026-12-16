package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;

/** Immutable block coordinates; precise floating-point position and entity references are never exposed. */
public record VectorPositionSnapshot(int x, int y, int z) {
    public static final int HORIZONTAL_LIMIT = 30_000_000;
    public static final int MIN_Y = -2048;
    public static final int MAX_Y = 2048;

    public VectorPositionSnapshot {
        if (x < -HORIZONTAL_LIMIT || x > HORIZONTAL_LIMIT
                || z < -HORIZONTAL_LIMIT || z > HORIZONTAL_LIMIT
                || y < MIN_Y || y > MAX_Y) {
            throw new IllegalArgumentException("Player block position out of bounds");
        }
    }

    public static VectorPositionSnapshot capture(MinecraftClient client) {
        if (client == null || client.player == null) return null;
        BlockPos pos = client.player.getBlockPos();
        return new VectorPositionSnapshot(pos.getX(), pos.getY(), pos.getZ());
    }
}
