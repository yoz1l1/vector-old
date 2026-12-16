package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.World;

import java.util.Map;
import java.util.List;
import java.util.Comparator;

/**
 * Immutable internal scalar snapshot used by the local rule evaluator.
 * It combines player, world, inventory summary and own-position fields; extension callbacks
 * must use a permission-redacted view before exposing it across a capability boundary.
 * It contains no Minecraft objects, NBT, world references, or mutable collections.
 */
public record VectorExtensionSnapshot(int foodLevel, float health,
                                       int lowestEquippedDurabilityPercent, int experienceLevel,
                                       int airSupply, int worldTime, boolean raining, boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount, boolean onGround, boolean sprinting, boolean sneaking, boolean swimming, boolean touchingWater, boolean climbing, boolean fallFlying, boolean inLava, boolean wet, int inventoryOccupiedSlots, int dimension, int biomeCategory, int structureCategory, int playerY, int playerX, int playerZ, float foodSaturation) {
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
    /** -1 means structure data is unavailable in the currently loaded client chunks. */
    public static final int NO_STRUCTURE_DATA = -1;
    /** Sentinel used when a compatibility snapshot does not contain player height. */
    public static final int NO_PLAYER_Y_DATA = Integer.MIN_VALUE;
    /** Sentinel used when a compatibility snapshot does not contain horizontal coordinates. */
    public static final int NO_PLAYER_XZ_DATA = Integer.MIN_VALUE;
    /** -1 means food saturation was unavailable in a compatibility snapshot. */
    public static final float NO_SATURATION_DATA = -1.0f;

    private static final Map<String, Integer> STRUCTURE_CATEGORIES = Map.ofEntries(
            Map.entry("village_plains", 0), Map.entry("village_desert", 0),
            Map.entry("village_savanna", 0), Map.entry("village_snowy", 0),
            Map.entry("village_taiga", 0),
            Map.entry("mineshaft", 1), Map.entry("mineshaft_mesa", 1),
            Map.entry("pillager_outpost", 2), Map.entry("desert_pyramid", 3),
            Map.entry("igloo", 4), Map.entry("jungle_pyramid", 5),
            Map.entry("swamp_hut", 6), Map.entry("stronghold", 7),
            Map.entry("monument", 8), Map.entry("ocean_ruin_cold", 9),
            Map.entry("ocean_ruin_warm", 9), Map.entry("shipwreck", 10),
            Map.entry("ruined_portal", 11), Map.entry("ruined_portal_desert", 11),
            Map.entry("ruined_portal_jungle", 11), Map.entry("ruined_portal_mountain", 11),
            Map.entry("ruined_portal_ocean", 11), Map.entry("ruined_portal_swamp", 11),
            Map.entry("ruined_portal_nether", 11), Map.entry("fortress", 12),
            Map.entry("bastion_remnant", 13), Map.entry("end_city", 14),
            Map.entry("woodland_mansion", 15), Map.entry("ancient_city", 16)
    );

    // Map.ofEntries does not promise iteration order. Prefer the lowest stable category
    // code when multiple recognized structures overlap at the player's position.
    private static final List<Map.Entry<String, Integer>> ORDERED_STRUCTURE_CATEGORIES =
            STRUCTURE_CATEGORIES.entrySet().stream()
                    .sorted(Comparator.comparingInt((Map.Entry<String, Integer> entry) -> entry.getValue())
                            .thenComparing(Map.Entry::getKey))
                    .toList();

    // Structure metadata is stable while the player remains in the same block.
    // Cache only positive results so newly loaded referenced chunks can turn an
    // earlier unavailable result into a recognized structure without stale negatives.
    private static World cachedStructureWorld;
    private static int cachedStructureX;
    private static int cachedStructureY;
    private static int cachedStructureZ;
    private static int cachedStructureCategory = NO_STRUCTURE_DATA;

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
                inventoryOccupiedSlots, dimension, NO_BIOME_DATA, NO_STRUCTURE_DATA, NO_PLAYER_Y_DATA);
    }

    /** Compatibility constructor preserving the previous canonical 22-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying, boolean inLava,
                                   boolean wet, int inventoryOccupiedSlots, int dimension, int biomeCategory) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                inventoryOccupiedSlots, dimension, biomeCategory, NO_STRUCTURE_DATA, NO_PLAYER_Y_DATA);
    }

    /** Compatibility constructor preserving the previous canonical 24-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying, boolean inLava,
                                   boolean wet, int inventoryOccupiedSlots, int dimension, int biomeCategory,
                                   int structureCategory, int playerY) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                inventoryOccupiedSlots, dimension, biomeCategory, structureCategory, playerY,
                NO_PLAYER_XZ_DATA, NO_PLAYER_XZ_DATA);
    }

    /** Compatibility constructor preserving the previous canonical 23-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying, boolean inLava,
                                   boolean wet, int inventoryOccupiedSlots, int dimension, int biomeCategory,
                                   int structureCategory) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                inventoryOccupiedSlots, dimension, biomeCategory, structureCategory, NO_PLAYER_Y_DATA);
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

    /** Compatibility constructor preserving the previous 26-field snapshot signature. */
    public VectorExtensionSnapshot(int foodLevel, float health, int lowestEquippedDurabilityPercent,
                                   int experienceLevel, int airSupply, int worldTime, boolean raining,
                                   boolean thundering, int selectedHotbarSlot, int selectedHotbarItemCount,
                                   boolean onGround, boolean sprinting, boolean sneaking, boolean swimming,
                                   boolean touchingWater, boolean climbing, boolean fallFlying, boolean inLava,
                                   boolean wet, int inventoryOccupiedSlots, int dimension, int biomeCategory,
                                   int structureCategory, int playerY, int playerX, int playerZ) {
        this(foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply, worldTime,
                raining, thundering, selectedHotbarSlot, selectedHotbarItemCount, onGround, sprinting,
                sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                inventoryOccupiedSlots, dimension, biomeCategory, structureCategory, playerY,
                playerX, playerZ, NO_SATURATION_DATA);
    }

    public VectorExtensionSnapshot {
        if (foodLevel < 0 || foodLevel > 20) throw new IllegalArgumentException("foodLevel must be 0..20");
        if (foodSaturation != NO_SATURATION_DATA
                && (!Float.isFinite(foodSaturation) || foodSaturation < 0.0f || foodSaturation > 20.0f)) {
            throw new IllegalArgumentException("foodSaturation must be -1 or 0..20");
        }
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
        if (structureCategory != NO_STRUCTURE_DATA && (structureCategory < 0 || structureCategory > 16)) {
            throw new IllegalArgumentException("structureCategory must be -1 or 0..16");
        }
        if (playerY != NO_PLAYER_Y_DATA && (playerY < -2048 || playerY > 2048)) {
            throw new IllegalArgumentException("playerY must be unavailable or within -2048..2048");
        }
        if ((playerX != NO_PLAYER_XZ_DATA && (playerX < -30_000_000 || playerX > 30_000_000))
                || (playerZ != NO_PLAYER_XZ_DATA && (playerZ < -30_000_000 || playerZ > 30_000_000))) {
            throw new IllegalArgumentException("player X/Z must be unavailable or within world border coordinates");
        }
    }

    /**
     * Returns only fields authorized by player_status_read.
     * World, position and inventory values remain unavailable until their own
     * independent permissions and snapshot subscriptions are granted.
     */
    VectorExtensionSnapshot forPlayerStatusRead() {
        return new VectorExtensionSnapshot(
                foodLevel, health, lowestEquippedDurabilityPercent, experienceLevel, airSupply,
                NO_WORLD_TIME_DATA, false, false, -1, -1,
                onGround, sprinting, sneaking, swimming, touchingWater, climbing, fallFlying, inLava, wet,
                -1, NO_DIMENSION_DATA, NO_BIOME_DATA, NO_STRUCTURE_DATA,
                NO_PLAYER_Y_DATA, NO_PLAYER_XZ_DATA, NO_PLAYER_XZ_DATA, foodSaturation);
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
        int structureCategory = client.world == null ? NO_STRUCTURE_DATA
                : detectStructureCategory(client, client.player.getBlockPos());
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
                client.player.isFallFlying(), client.player.isInLava(), client.player.isWet(), occupiedInventorySlots,
                dimension, biomeCategory, structureCategory, client.player.getBlockY(),
                client.player.getBlockX(), client.player.getBlockZ(),
                client.player.getHungerManager().getSaturationLevel());
    }


    /**
     * Reads structure metadata only from already-loaded client chunks. The lookup never
     * requests a chunk, searches a radius, or causes terrain/structure generation.
     */
    static int detectStructureCategory(MinecraftClient client, BlockPos pos) {
        if (client == null) return NO_STRUCTURE_DATA;
        if (client.world == null) {
            cachedStructureWorld = null;
            cachedStructureCategory = NO_STRUCTURE_DATA;
            return NO_STRUCTURE_DATA;
        }
        if (pos == null) return NO_STRUCTURE_DATA;

        World world = client.world;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();

        // The client world can become available before all dynamic registries are
        // attached (notably during integrated-server/world startup). Structure
        // detection is optional metadata, so a missing registry must never crash
        // the client tick or prevent the player from entering a world.
        Registry<Structure> structureRegistry;
        try {
            structureRegistry = world.getRegistryManager().get(RegistryKeys.STRUCTURE);
        } catch (IllegalStateException registryNotReady) {
            cachedStructureWorld = null;
            cachedStructureCategory = NO_STRUCTURE_DATA;
            return NO_STRUCTURE_DATA;
        }
        if (structureRegistry == null) return NO_STRUCTURE_DATA;

        if (cachedStructureWorld == world && cachedStructureX == x
                && cachedStructureY == y && cachedStructureZ == z
                && cachedStructureCategory != NO_STRUCTURE_DATA) {
            return cachedStructureCategory;
        }

        WorldChunk currentChunk = world.getChunkManager().getWorldChunk(x >> 4, z >> 4, false);
        if (currentChunk == null) return NO_STRUCTURE_DATA;

        for (var entry : ORDERED_STRUCTURE_CATEGORIES) {
            Structure structure = structureRegistry.get(new Identifier("minecraft", entry.getKey()));
            if (structure == null) continue;
            if (containsStructurePiece(currentChunk.getStructureStart(structure), pos)) {
                return cacheStructureCategory(world, x, y, z, entry.getValue());
            }
            for (long reference : currentChunk.getStructureReferences(structure)) {
                int startX = ChunkPos.getPackedX(reference);
                int startZ = ChunkPos.getPackedZ(reference);
                WorldChunk startChunk = world.getChunkManager().getWorldChunk(startX, startZ, false);
                if (startChunk == null) continue;
                if (containsStructurePiece(startChunk.getStructureStart(structure), pos)) {
                    return cacheStructureCategory(world, x, y, z, entry.getValue());
                }
            }
        }
        return NO_STRUCTURE_DATA;
    }

    private static int cacheStructureCategory(World world, int x, int y, int z, int category) {
        cachedStructureWorld = world;
        cachedStructureX = x;
        cachedStructureY = y;
        cachedStructureZ = z;
        cachedStructureCategory = category;
        return category;
    }

    private static boolean containsStructurePiece(StructureStart start, BlockPos pos) {
        if (start == null || !start.hasChildren()) return false;
        for (StructurePiece piece : start.getChildren()) {
            if (piece.getBoundingBox().contains(pos)) return true;
        }
        return false;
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
            case "saturation_below" -> threshold >= 1 && threshold <= 20
                    && foodSaturation != NO_SATURATION_DATA && foodSaturation < threshold;
            case "health_below" -> threshold >= 1 && threshold <= 19 && health < threshold;
            case "health_at_most" -> threshold >= 0 && threshold <= 20 && health <= threshold;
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
            case "structure_category" -> threshold >= 0 && threshold <= 16 && structureCategory == threshold;
            case "player_y_below" -> threshold >= -2048 && threshold <= 2048
                    && playerY != NO_PLAYER_Y_DATA && playerY < threshold;
            case "player_y_above" -> threshold >= -2048 && threshold <= 2048
                    && playerY != NO_PLAYER_Y_DATA && playerY > threshold;
            case "player_x_below" -> threshold >= -30_000_001 && threshold <= 30_000_001
                    && playerX != NO_PLAYER_XZ_DATA && playerX < threshold;
            case "player_x_above" -> threshold >= -30_000_001 && threshold <= 30_000_001
                    && playerX != NO_PLAYER_XZ_DATA && playerX > threshold;
            case "player_z_below" -> threshold >= -30_000_001 && threshold <= 30_000_001
                    && playerZ != NO_PLAYER_XZ_DATA && playerZ < threshold;
            case "player_z_above" -> threshold >= -30_000_001 && threshold <= 30_000_001
                    && playerZ != NO_PLAYER_XZ_DATA && playerZ > threshold;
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
