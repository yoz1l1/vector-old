package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Immutable, read-only snapshot of approved scalar player values exposed by SDK v1.
 * It contains no Minecraft objects, inventories, NBT, world references, or mutable collections.
 */
public record VectorExtensionSnapshot(int foodLevel, float health,
                                       int lowestEquippedDurabilityPercent, int experienceLevel,
                                       int airSupply, int worldTime, boolean raining, boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount, boolean onGround, boolean sprinting, boolean sneaking, boolean swimming, boolean touchingWater, boolean climbing, boolean fallFlying, boolean inLava, boolean wet, int inventoryOccupiedSlots, int dimension, int biomeCategory) {
    /** -1 means no damageable item is currently held or equipped. */
    public static final int NO_DURABILITY_DATA = -1;
    /** -1 means experience data was not supplied by a compatibility constructor. */
    public static final int NO_EXPERIENCE_DATA = -1;
    /** -1 means no world time was available when the snapshot was captured. */
    public static final int NO_WORLD_TIME_DATA = -1;
    /** Dimension codes: 0 overworld, 1 nether, 2 end; -1 means unavailable or custom. */
    public static final int NO_DIMENSION_DATA = -1;
    /** -1 means no recognized biome category was available. */
    public static final int NO_BIOME_DATA = -1;

    /** Compatibility constructor for callers that only provide the original SDK v1 fields. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, NO_EXPERIENCE_DATA, 300, NO_WORLD_TIME_DATA, false, false, -1, -1);
    }

    /** Compatibility constructor for callers using the four-field snapshot. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, 300, NO_WORLD_TIME_DATA, false, false, -1);
    }

    /** Compatibility constructor for callers using the five-field player snapshot. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, NO_WORLD_TIME_DATA, false, false, -1);
    }

    /** Compatibility constructor for snapshots that include world time only. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime, false, false, -1);
    }

    /** Compatibility constructor for snapshots that include weather but not inventory selection. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime,
                                   boolean raining, boolean thundering) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                worldTime, raining, thundering, -1, -1);
    }

    /** Compatibility constructor for snapshots that include selected slot but not its item count. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime,
                                   boolean raining, boolean thundering, int selectedHotbarSlot) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                worldTime, raining, thundering, selectedHotbarSlot, -1);
    }

    /** Compatibility constructor for snapshots that include selected stack count but not ground state. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime,
                                   boolean raining, boolean thundering, int selectedHotbarSlot,
                                   int selectedHotbarItemCount) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                worldTime, raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, false);
    }

    /** Compatibility constructor for snapshots that include ground state but not sprint state. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime,
                                   boolean raining, boolean thundering, int selectedHotbarSlot,
                                   int selectedHotbarItemCount, boolean onGround) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                worldTime, raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, false);
    }

    /** Compatibility constructor preserving the sprint-aware snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime,
                                   boolean raining, boolean thundering, int selectedHotbarSlot,
                                   int selectedHotbarItemCount, boolean onGround, boolean sprinting) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                worldTime, raining, thundering, selectedHotbarSlot, selectedHotbarItemCount,
                onGround, sprinting, false, false, false, false);
    }

    /** Compatibility constructor preserving the previous movement-state signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime,
                                   boolean raining, boolean thundering, int selectedHotbarSlot,
                                   int selectedHotbarItemCount, boolean onGround, boolean sprinting,
                                   boolean sneaking, boolean swimming, boolean touchingWater, boolean climbing) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                worldTime, raining, thundering, selectedHotbarSlot, selectedHotbarItemCount,
                onGround, sprinting, sneaking, swimming, touchingWater, climbing, false, false, false);
    }

    /** Compatibility constructor preserving the previous 21-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying,
                                   boolean inLava, boolean wet, int inventoryOccupiedSlots, int dimension) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                inventoryOccupiedSlots, dimension, NO_BIOME_DATA);
    }

    /** Compatibility constructor preserving the previous 20-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying,
                                   boolean inLava, boolean wet, int inventoryOccupiedSlots) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                inventoryOccupiedSlots, NO_DIMENSION_DATA, NO_BIOME_DATA);
    }

    /** Compatibility constructor preserving the previous 19-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying,
                                   boolean inLava, boolean wet) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet, -1, NO_DIMENSION_DATA, NO_BIOME_DATA);
    }

    public VectorExtensionSnapshot {
        if (foodLevel < 0 || foodLevel > 20) throw new IllegalArgumentException("foodLevel must be 0..20");
        if (!Float.isFinite(health) || health < 0.0f) {
            throw new IllegalArgumentException("health must be finite and non-negative");
        }
        if (lowestEquippedDurabilityPercent != NO_DURABILITY_DATA
                && (lowestEquippedDurabilityPercent < 0 || lowestEquippedDurabilityPercent > 100)) {
            throw new IllegalArgumentException("durability percent must be -1 or 0..100");
        }
        if (experienceLevel != NO_EXPERIENCE_DATA && (experienceLevel < 0 || experienceLevel > 21863)) {
            throw new IllegalArgumentException("experienceLevel must be -1 or 0..21863");
        }
        if (airSupply < 0 || airSupply > 300) {
            throw new IllegalArgumentException("airSupply must be 0..300");
        }
        if (worldTime != NO_WORLD_TIME_DATA && (worldTime < 0 || worldTime > 23999)) {
            throw new IllegalArgumentException("worldTime must be -1 or 0..23999");
        }
        if (selectedHotbarSlot != -1 && (selectedHotbarSlot < 0 || selectedHotbarSlot > 8)) {
            throw new IllegalArgumentException("selectedHotbarSlot must be -1 or 0..8");
        }
        if (selectedHotbarItemCount != -1 && (selectedHotbarItemCount < 0 || selectedHotbarItemCount > 99)) {
            throw new IllegalArgumentException("selectedHotbarItemCount must be -1 or 0..99");
        }
        if (selectedHotbarItemCount != -1 && selectedHotbarSlot == -1) {
            throw new IllegalArgumentException("selectedHotbarItemCount requires a selected hotbar slot");
        }
        if (inventoryOccupiedSlots != -1 && (inventoryOccupiedSlots < 0 || inventoryOccupiedSlots > 41)) {
            throw new IllegalArgumentException("inventoryOccupiedSlots must be -1 or 0..41");
        }
        if (dimension != NO_DIMENSION_DATA && (dimension < 0 || dimension > 2)) {
            throw new IllegalArgumentException("dimension must be -1 or 0..2");
        }
        if (biomeCategory != NO_BIOME_DATA && (biomeCategory < 0 || biomeCategory > 12)) {
            throw new IllegalArgumentException("biomeCategory must be -1 or 0..12");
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
        int worldTime = client.world == null ? NO_WORLD_TIME_DATA
                : (int) Math.floorMod(client.world.getTimeOfDay(), 24000L);
        var inventory = client.player.getInventory();
        int dimension = client.world == null ? NO_DIMENSION_DATA
                : client.world.getRegistryKey().equals(World.OVERWORLD) ? 0
                : client.world.getRegistryKey().equals(World.NETHER) ? 1
                : client.world.getRegistryKey().equals(World.END) ? 2 : NO_DIMENSION_DATA;
        int biomeCategory = client.world == null ? NO_BIOME_DATA
                : classifyBiomeId(client.world.getBiome(client.player.getBlockPos()).getKey()
                        .map(key -> key.getValue().toString()).orElse(null));
        int occupiedInventorySlots = 0;
        for (int slot = 0; slot < Math.min(inventory.size(), 41); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack != null && !stack.isEmpty()) occupiedInventorySlots++;
        }
        return new VectorExtensionSnapshot(client.player.getHungerManager().getFoodLevel(),
                client.player.getHealth(), lowestDurability, client.player.experienceLevel,
                client.player.getAir(), worldTime,
                client.world != null && client.world.isRaining(),
                client.world != null && client.world.isThundering(),
                client.player.getInventory().selectedSlot, client.player.getMainHandStack().getCount(), client.player.isOnGround(), client.player.isSprinting(), client.player.isSneaking(),
                client.player.isSwimming(), client.player.isTouchingWater(), client.player.isClimbing(),
                client.player.isFallFlying(), client.player.isInLava(), client.player.isWet(), occupiedInventorySlots, dimension, biomeCategory);
    }

    static int classifyBiomeId(String id) {
        if (id == null || !id.startsWith("minecraft:")) return NO_BIOME_DATA;
        return classifyBiomePath(id.substring("minecraft:".length()));
    }

    /** Maps vanilla biome registry paths to a small, stable category catalog. */
    static int classifyBiomePath(String path) {
        if (path == null) return NO_BIOME_DATA;
        if (path.equals("desert") || path.equals("desert_lakes")) return 0;
        if (path.contains("jungle")) return 1;
        if (path.contains("ocean")) return 2;
        if (path.contains("snow") || path.contains("ice") || path.contains("frozen")
                || path.equals("grove") || path.contains("jagged_peaks") || path.contains("snowy_slopes")) return 3;
        if (path.startsWith("nether_") || path.equals("crimson_forest") || path.equals("warped_forest")
                || path.equals("soul_sand_valley") || path.equals("basalt_deltas")) return 11;
        if (path.equals("the_end") || path.startsWith("end_")) return 12;
        if (path.contains("forest") || path.contains("birch")) return 4;
        if (path.contains("plains")) return 5;
        if (path.contains("savanna")) return 6;
        if (path.contains("swamp")) return 7;
        if (path.contains("badlands")) return 8;
        if (path.contains("taiga")) return 9;
        if (path.equals("mushroom_fields")) return 10;
        return NO_BIOME_DATA;
    }

    /** Evaluates only trigger identifiers registered in the SDK. */
    public boolean matchesTrigger(String triggerId, int threshold) {
        if (triggerId == null) return false;
        return switch (triggerId) {
            case "hunger_below" -> threshold >= 1 && threshold <= 19 && foodLevel < threshold;
            case "health_below" -> threshold >= 1 && threshold <= 19 && health < threshold;
            case "durability_below" -> threshold >= 1 && threshold <= 99
                    && lowestEquippedDurabilityPercent != NO_DURABILITY_DATA
                    && lowestEquippedDurabilityPercent < threshold;
            case "experience_level_below" -> threshold >= 1 && threshold <= 21863
                    && experienceLevel != NO_EXPERIENCE_DATA && experienceLevel < threshold;
            case "air_below" -> threshold >= 1 && threshold <= 299 && airSupply < threshold;
            case "world_time_below" -> threshold >= 1 && threshold <= 23999
                    && worldTime != NO_WORLD_TIME_DATA && worldTime < threshold;
            case "world_dimension" -> threshold >= 0 && threshold <= 2 && dimension == threshold;
            case "biome_category" -> threshold >= 0 && threshold <= 12 && biomeCategory == threshold;
            case "world_time_period" -> worldTime != NO_WORLD_TIME_DATA && threshold >= 0 && threshold <= 3
                    && (threshold == 0 ? worldTime < 1000
                    : threshold == 1 ? worldTime >= 1000 && worldTime < 12000
                    : threshold == 2 ? worldTime >= 12000 && worldTime < 13000
                    : worldTime >= 13000);
            case "weather_raining" -> threshold == 1 && raining;
            case "weather_thundering" -> threshold == 1 && thundering;
            case "weather_clear" -> threshold == 1 && !raining && !thundering;
            case "selected_hotbar_slot" -> threshold >= 0 && threshold <= 8
                    && selectedHotbarSlot != -1 && selectedHotbarSlot == threshold;
            case "selected_hotbar_item_count_below" -> threshold >= 1 && threshold <= 99
                    && selectedHotbarSlot != -1 && selectedHotbarItemCount != -1
                    && selectedHotbarItemCount < threshold;
            case "selected_hotbar_item_empty" -> threshold == 1
                    && selectedHotbarSlot != -1 && selectedHotbarItemCount == 0;
            case "inventory_empty" -> threshold == 1 && inventoryOccupiedSlots == 0;
            case "inventory_occupied_slots_below" -> threshold >= 1 && threshold <= 41
                    && inventoryOccupiedSlots != -1 && inventoryOccupiedSlots < threshold;
            case "player_on_ground" -> threshold == 1 && onGround;
            case "player_sprinting" -> threshold == 1 && sprinting;
            case "player_sneaking" -> threshold == 1 && sneaking;
            case "player_swimming" -> threshold == 1 && swimming;
            case "player_in_water" -> threshold == 1 && touchingWater;
            case "player_climbing" -> threshold == 1 && climbing;
            case "player_fall_flying" -> threshold == 1 && fallFlying;
            case "player_in_lava" -> threshold == 1 && inLava;
            case "player_wet" -> threshold == 1 && wet;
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
