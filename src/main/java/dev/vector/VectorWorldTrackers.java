package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.block.CropBlock;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Local world journal: death position, observed dimension transitions, last-known pets,
 * plus bounded nearby farm/villager snapshots. All information comes from the client world.
 */
public final class VectorWorldTrackers {
    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_TRANSITIONS = 30;
    private static final int MAX_PETS = 40;
    private static final long FARM_SCAN_INTERVAL_MS = 5_000L;
    private static final long ENTITY_SCAN_INTERVAL_MS = 2_500L;
    private static final int FARM_RADIUS = 8;
    private static final int FARM_VERTICAL_RADIUS = 2;
    private static final double PET_RADIUS = 48.0;
    private static final double VILLAGER_RADIUS = 24.0;

    private static Path journalFile;
    private static DeathSpot lastDeath;
    private static final List<DimensionTransition> TRANSITIONS = new ArrayList<>();
    private static final Map<String, PetSighting> PETS = new LinkedHashMap<>();
    private static List<VillagerSighting> nearbyVillagers = List.of();
    private static FarmSnapshot farmSnapshot = new FarmSnapshot(0, 0, List.of(), 0L);

    private static String lastDimension = "";
    private static int lastX, lastY, lastZ;
    private static boolean wasDead;
    private static long lastFarmScanAt;
    private static long lastEntityScanAt;

    private VectorWorldTrackers() {}

    public record DeathSpot(String dimension, int x, int y, int z, long observedAt) {}
    public record DimensionTransition(String fromDimension, int fromX, int fromY, int fromZ,
                                       String toDimension, int toX, int toY, int toZ, long observedAt) {}
    public record PetSighting(String id, String name, String type, String dimension,
                              int x, int y, int z, long lastSeenAt) {}
    public record VillagerSighting(String profession, int x, int y, int z, int distance,
                                   int offers) {}
    public record CropCount(String crop, int total, int mature) {}
    public record FarmSnapshot(int total, int mature, List<CropCount> crops, long observedAt) {
        public FarmSnapshot {
            crops = crops == null ? List.of() : List.copyOf(crops);
        }
    }

    public static synchronized void initialize(Path gameDirectory) {
        journalFile = gameDirectory.resolve("vector-data").resolve("world").resolve("journal.json");
        lastDeath = null;
        TRANSITIONS.clear();
        PETS.clear();
        nearbyVillagers = List.of();
        farmSnapshot = new FarmSnapshot(0, 0, List.of(), 0L);
        lastDimension = "";
        wasDead = false;
        lastFarmScanAt = 0L;
        lastEntityScanAt = 0L;
        load();
    }

    /** Must run from END_CLIENT_TICK. It only observes entities and blocks already loaded locally. */
    public static synchronized void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            lastDimension = "";
            wasDead = false;
            return;
        }

        long now = System.currentTimeMillis();
        String dimension = client.world.getRegistryKey().getValue().toString();
        BlockPos pos = client.player.getBlockPos();
        boolean dead = client.player.getHealth() <= 0.0f;

        if (dead && !wasDead) {
            // Prefer the last live tick position; it is more reliable than a death animation pose.
            String deathDimension = lastDimension.isBlank() ? dimension : lastDimension;
            int deathX = lastDimension.isBlank() ? pos.getX() : lastX;
            int deathY = lastDimension.isBlank() ? pos.getY() : lastY;
            int deathZ = lastDimension.isBlank() ? pos.getZ() : lastZ;
            lastDeath = new DeathSpot(deathDimension, deathX, deathY, deathZ, now);
            save();
        } else if (!dead && !wasDead && !lastDimension.isBlank()
                && !lastDimension.equals(dimension)) {
            TRANSITIONS.add(0, new DimensionTransition(lastDimension, lastX, lastY, lastZ,
                    dimension, pos.getX(), pos.getY(), pos.getZ(), now));
            while (TRANSITIONS.size() > MAX_TRANSITIONS) {
                TRANSITIONS.remove(TRANSITIONS.size() - 1);
            }
            save();
        }

        wasDead = dead;
        lastDimension = dimension;
        lastX = pos.getX();
        lastY = pos.getY();
        lastZ = pos.getZ();

        if (now - lastFarmScanAt >= FARM_SCAN_INTERVAL_MS) {
            lastFarmScanAt = now;
            farmSnapshot = scanFarm(client, now);
        }
        if (now - lastEntityScanAt >= ENTITY_SCAN_INTERVAL_MS) {
            lastEntityScanAt = now;
            scanPets(client, now);
            scanVillagers(client);
        }
    }

    private static FarmSnapshot scanFarm(MinecraftClient client, long now) {
        Map<String, int[]> counts = new LinkedHashMap<>();
        int total = 0;
        int mature = 0;
        BlockPos center = client.player.getBlockPos();
        for (int x = -FARM_RADIUS; x <= FARM_RADIUS; x++) {
            for (int z = -FARM_RADIUS; z <= FARM_RADIUS; z++) {
                for (int y = -FARM_VERTICAL_RADIUS; y <= FARM_VERTICAL_RADIUS; y++) {
                    BlockPos blockPos = center.add(x, y, z);
                    BlockState state = client.world.getBlockState(blockPos);
                    if (!(state.getBlock() instanceof CropBlock crop)) continue;
                    String id = Registries.BLOCK.getId(state.getBlock()).toString();
                    int[] values = counts.computeIfAbsent(id, ignored -> new int[2]);
                    values[0]++;
                    total++;
                    if (crop.isMature(state)) {
                        values[1]++;
                        mature++;
                    }
                }
            }
        }
        List<CropCount> result = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : counts.entrySet()) {
            result.add(new CropCount(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
        }
        result.sort(Comparator.comparingInt(CropCount::total).reversed().thenComparing(CropCount::crop));
        return new FarmSnapshot(total, mature, result, now);
    }

    private static void scanPets(MinecraftClient client, long now) {
        var found = client.world.getEntitiesByClass(TameableEntity.class,
                client.player.getBoundingBox().expand(PET_RADIUS),
                entity -> entity.isTamed() && entity.isOwner(client.player));
        boolean changed = false;
        for (TameableEntity pet : found) {
            String id = pet.getUuidAsString();
            BlockPos pos = pet.getBlockPos();
            String dimension = client.world.getRegistryKey().getValue().toString();
            String type = Registries.ENTITY_TYPE.getId(pet.getType()).toString();
            PetSighting sighting = new PetSighting(id, safe(pet.getName().getString(), 80),
                    type, dimension, pos.getX(), pos.getY(), pos.getZ(), now);
            PetSighting previous = PETS.put(id, sighting);
            if (!sighting.equals(previous)) changed = true;
        }
        if (PETS.size() > MAX_PETS) {
            List<PetSighting> oldest = PETS.values().stream()
                    .sorted(Comparator.comparingLong(PetSighting::lastSeenAt)).toList();
            int excess = PETS.size() - MAX_PETS;
            for (int i = 0; i < excess; i++) PETS.remove(oldest.get(i).id());
            changed = true;
        }
        if (changed) save();
    }

    private static void scanVillagers(MinecraftClient client) {
        var found = client.world.getEntitiesByClass(VillagerEntity.class,
                client.player.getBoundingBox().expand(VILLAGER_RADIUS), entity -> true);
        List<VillagerSighting> result = new ArrayList<>();
        for (VillagerEntity villager : found) {
            BlockPos pos = villager.getBlockPos();
            String profession = Registries.VILLAGER_PROFESSION
                    .getId(villager.getVillagerData().getProfession()).toString();
            int distance = (int) Math.round(villager.getPos().distanceTo(client.player.getPos()));
            int offers = villager.getOffers().size();
            result.add(new VillagerSighting(profession, pos.getX(), pos.getY(), pos.getZ(),
                    distance, offers));
        }
        result.sort(Comparator.comparingInt(VillagerSighting::distance)
                .thenComparing(VillagerSighting::profession));
        nearbyVillagers = List.copyOf(result.subList(0, Math.min(16, result.size())));
    }

    public static synchronized DeathSpot lastDeath() {
        return lastDeath;
    }

    public static synchronized List<DimensionTransition> recentTransitions(int limit) {
        return TRANSITIONS.stream().limit(Math.max(0, Math.min(30, limit))).toList();
    }

    public static synchronized List<PetSighting> recentPets(int limit) {
        return PETS.values().stream()
                .sorted(Comparator.comparingLong(PetSighting::lastSeenAt).reversed())
                .limit(Math.max(0, Math.min(MAX_PETS, limit))).toList();
    }

    public static synchronized List<VillagerSighting> nearbyVillagers() {
        return nearbyVillagers;
    }

    public static synchronized FarmSnapshot farmSnapshot() {
        return farmSnapshot;
    }

    static int overworldToNether(int coordinate) {
        return Math.floorDiv(coordinate, 8);
    }

    static int netherToOverworld(int coordinate) {
        return coordinate * 8;
    }

    static String transitionLabel(DimensionTransition transition) {
        return transition.fromDimension() + " → " + transition.toDimension();
    }

    private static void load() {
        if (journalFile == null || !Files.isRegularFile(journalFile)) return;
        try {
            if (Files.size(journalFile) > 512L * 1024L) throw new IOException("Журнал мира превышает 512 КиБ");
            JsonObject root = JsonParser.parseString(Files.readString(journalFile, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (!root.has("schemaVersion") || root.get("schemaVersion").getAsInt() != SCHEMA_VERSION) {
                throw new IOException("Несовместимая версия журнала мира");
            }
            if (root.has("lastDeath") && root.get("lastDeath").isJsonObject()) {
                JsonObject d = root.getAsJsonObject("lastDeath");
                lastDeath = new DeathSpot(string(d, "dimension", ""), integer(d, "x", 0),
                        integer(d, "y", 0), integer(d, "z", 0), longValue(d, "observedAt", 0));
            }
            if (root.has("transitions") && root.get("transitions").isJsonArray()) {
                for (JsonElement value : root.getAsJsonArray("transitions")) {
                    if (!value.isJsonObject() || TRANSITIONS.size() >= MAX_TRANSITIONS) continue;
                    JsonObject t = value.getAsJsonObject();
                    TRANSITIONS.add(new DimensionTransition(string(t, "fromDimension", ""),
                            integer(t, "fromX", 0), integer(t, "fromY", 0), integer(t, "fromZ", 0),
                            string(t, "toDimension", ""), integer(t, "toX", 0), integer(t, "toY", 0),
                            integer(t, "toZ", 0), longValue(t, "observedAt", 0)));
                }
            }
            if (root.has("pets") && root.get("pets").isJsonArray()) {
                for (JsonElement value : root.getAsJsonArray("pets")) {
                    if (!value.isJsonObject() || PETS.size() >= MAX_PETS) continue;
                    JsonObject p = value.getAsJsonObject();
                    String id = string(p, "id", "");
                    if (id.isBlank()) continue;
                    PETS.put(id, new PetSighting(id, string(p, "name", "Питомец"),
                            string(p, "type", ""), string(p, "dimension", ""),
                            integer(p, "x", 0), integer(p, "y", 0), integer(p, "z", 0),
                            longValue(p, "lastSeenAt", 0)));
                }
            }
        } catch (Exception exception) {
            Path damaged = journalFile.resolveSibling("journal.corrupt-" + System.currentTimeMillis() + ".json");
            try {
                Files.move(journalFile, damaged, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveError) {
                System.err.println("[VECTOR] Не удалось сохранить повреждённый журнал мира: " + moveError.getMessage());
            }
            lastDeath = null;
            TRANSITIONS.clear();
            PETS.clear();
            System.err.println("[VECTOR] Журнал мира повреждён: " + exception.getMessage());
        }
    }

    private static void save() {
        if (journalFile == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);
        if (lastDeath != null) {
            JsonObject d = new JsonObject();
            d.addProperty("dimension", lastDeath.dimension());
            d.addProperty("x", lastDeath.x());
            d.addProperty("y", lastDeath.y());
            d.addProperty("z", lastDeath.z());
            d.addProperty("observedAt", lastDeath.observedAt());
            root.add("lastDeath", d);
        }
        JsonArray transitions = new JsonArray();
        for (DimensionTransition t : TRANSITIONS) {
            JsonObject item = new JsonObject();
            item.addProperty("fromDimension", t.fromDimension());
            item.addProperty("fromX", t.fromX());
            item.addProperty("fromY", t.fromY());
            item.addProperty("fromZ", t.fromZ());
            item.addProperty("toDimension", t.toDimension());
            item.addProperty("toX", t.toX());
            item.addProperty("toY", t.toY());
            item.addProperty("toZ", t.toZ());
            item.addProperty("observedAt", t.observedAt());
            transitions.add(item);
        }
        root.add("transitions", transitions);
        JsonArray pets = new JsonArray();
        for (PetSighting p : PETS.values()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", p.id());
            item.addProperty("name", p.name());
            item.addProperty("type", p.type());
            item.addProperty("dimension", p.dimension());
            item.addProperty("x", p.x());
            item.addProperty("y", p.y());
            item.addProperty("z", p.z());
            item.addProperty("lastSeenAt", p.lastSeenAt());
            pets.add(item);
        }
        root.add("pets", pets);

        Path temporary = journalFile.resolveSibling("journal.json.tmp");
        try {
            Files.createDirectories(journalFile.getParent());
            Files.writeString(temporary, root.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, journalFile, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, journalFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            System.err.println("[VECTOR] Не удалось сохранить журнал мира: " + exception.getMessage());
        }
    }

    private static String string(JsonObject object, String key, String fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.getAsJsonPrimitive(key).isString()) return fallback;
        return safe(object.get(key).getAsString(), 160);
    }

    private static int integer(JsonObject object, String key, int fallback) {
        try { return object.has(key) ? object.get(key).getAsInt() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static long longValue(JsonObject object, String key, long fallback) {
        try { return object.has(key) ? object.get(key).getAsLong() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String safe(String value, int max) {
        if (value == null) return "";
        String clean = value.replace('\n', ' ').replace('\r', ' ').trim();
        return clean.length() <= max ? clean : clean.substring(0, max);
    }
}
