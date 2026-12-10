package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

/**
 * Immutable, read-only snapshot of the small set of player values exposed by SDK v1.
 * It contains no Minecraft objects, inventories, NBT, world references, or mutable collections.
 */
public record VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent) {
    /** -1 means no damageable item is currently held or equipped. */
    public static final int NO_DURABILITY_DATA = -1;

    public VectorExtensionSnapshot {
        if (foodLevel < 0 || foodLevel > 20) throw new IllegalArgumentException("foodLevel must be 0..20");
        if (!Float.isFinite(health) || health < 0.0f) {
            throw new IllegalArgumentException("health must be finite and non-negative");
        }
        if (lowestEquippedDurabilityPercent != NO_DURABILITY_DATA
                && (lowestEquippedDurabilityPercent < 0 || lowestEquippedDurabilityPercent > 100)) {
            throw new IllegalArgumentException("durability percent must be -1 or 0..100");
        }
    }

    /** Captures only explicitly approved scalar fields on the client thread. */
    static VectorExtensionSnapshot capture(MinecraftClient client) {
        if (client == null || client.player == null) return null;
        int lowestDurability = NO_DURABILITY_DATA;
        lowestDurability = minimumDurability(lowestDurability, client.player.getMainHandStack());
        lowestDurability = minimumDurability(lowestDurability, client.player.getOffHandStack());
        for (ItemStack armorPiece : client.player.getArmorItems()) {
            lowestDurability = minimumDurability(lowestDurability, armorPiece);
        }
        return new VectorExtensionSnapshot(client.player.getHungerManager().getFoodLevel(),
                client.player.getHealth(), lowestDurability);
    }

    /** Evaluates only the three event identifiers registered in SDK v1. */
    public boolean matchesTrigger(String triggerId, int threshold) {
        if (triggerId == null) return false;
        return switch (triggerId) {
            case "hunger_below" -> threshold >= 1 && threshold <= 19 && foodLevel < threshold;
            case "health_below" -> threshold >= 1 && threshold <= 19 && health < threshold;
            case "durability_below" -> threshold >= 1 && threshold <= 99
                    && lowestEquippedDurabilityPercent != NO_DURABILITY_DATA
                    && lowestEquippedDurabilityPercent < threshold;
            default -> false;
        };
    }

    private static int minimumDurability(int currentMinimum, ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.isDamageable()) return currentMinimum;
        int maximum = stack.getMaxDamage();
        if (maximum <= 0) return currentMinimum;
        int remaining = (int) Math.max(0L, Math.min(100L,
                ((long) maximum - stack.getDamage()) * 100L / maximum));
        return currentMinimum == NO_DURABILITY_DATA ? remaining : Math.min(currentMinimum, remaining);
    }
}
