package dev.vector;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Local, read-only index of containers observed by the player.
 * It never changes an inventory or sends stored contents anywhere.
 */
public final class VectorStorageMemory {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_ENTRIES = 300;
    private static final int MAX_CONTAINER_ITEMS = 54;
    private static final int MAX_SHULKER_ITEMS = 27;
    private static final long SHULKER_SCAN_INTERVAL_MS = 2_000L;
    private static final long CONTAINER_SCAN_INTERVAL_MS = 1_000L;

    private static Path indexFile;
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static long lastShulkerScanAt;
    private static long lastContainerScanAt;
    private static String lastContainerFingerprint = "";

    private VectorStorageMemory() {}

    public record ItemEntry(String id, String name, int count) {
        public ItemEntry {
            id = safeText(id, 128);
            name = safeText(name, 96);
            count = Math.max(1, Math.min(99, count));
        }
    }

    public record Entry(String key, String type, String title, String dimension,
                        int x, int y, int z, long observedAt, int sourceSlot,
                        List<ItemEntry> items) {
        public Entry {
            key = safeText(key, 256);
            type = "shulker".equals(type) ? "shulker" : "chest";
            title = safeText(title, 96);
            dimension = safeText(dimension, 128);
            observedAt = Math.max(0L, observedAt);
            sourceSlot = Math.max(-1, Math.min(40, sourceSlot));
            items = items == null ? List.of() : List.copyOf(items.subList(0, Math.min(items.size(), MAX_CONTAINER_ITEMS)));
        }

        public int totalItems() {
            int total = 0;
            for (ItemEntry item : items) total += item.count();
            return total;
        }
    }

    public static synchronized void initialize(Path gameDirectory) {
        indexFile = gameDirectory.resolve("vector-data").resolve("storage").resolve("index.json");
        ENTRIES.clear();
        lastShulkerScanAt = 0L;
        lastContainerScanAt = 0L;
        lastContainerFingerprint = "";
        load();
    }

    /** Called from the client tick; it observes only screens and shulkers already in the player's inventory. */
    public static synchronized void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            lastContainerFingerprint = "";
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastShulkerScanAt >= SHULKER_SCAN_INTERVAL_MS) {
            lastShulkerScanAt = now;
            scanPlayerShulkers(client);
        }

        boolean openedContainer = client.currentScreen instanceof GenericContainerScreen
                && client.player.currentScreenHandler != client.player.playerScreenHandler;
        if (!openedContainer) {
            lastContainerFingerprint = "";
            return;
        }
        if (now - lastContainerScanAt < CONTAINER_SCAN_INTERVAL_MS) return;
        lastContainerScanAt = now;
        captureOpenContainer(client);
    }

    private static void captureOpenContainer(MinecraftClient client) {
        var handler = client.player.currentScreenHandler;
        // Generic chest and shulker handlers contain 36 player slots after the container slots.
        int containerSlotCount = handler.slots.size() - 36;
        if (containerSlotCount < 27 || containerSlotCount > MAX_CONTAINER_ITEMS) return;

        List<ItemEntry> items = new ArrayList<>();
        StringBuilder fingerprint = new StringBuilder();
        for (int i = 0; i < Math.min(containerSlotCount, MAX_CONTAINER_ITEMS); i++) {
            ItemStack stack = handler.slots.get(i).getStack();
            if (stack == null || stack.isEmpty()) continue;
            String id = Registries.ITEM.getId(stack.getItem()).toString();
            String name = stack.getName().getString();
            int count = Math.min(99, stack.getCount());
            items.add(new ItemEntry(id, name, count));
            fingerprint.append(i).append(':').append(id).append(':').append(count).append(';');
        }

        BlockPos pos = client.player.getBlockPos();
        String dimension = client.world.getRegistryKey().getValue().toString();
        String key = "chest|" + dimension + "|" + pos.getX() + "|" + pos.getY() + "|" + pos.getZ()
                + "|" + handler.syncId;
        String currentFingerprint = key + "|" + fingerprint;
        if (currentFingerprint.equals(lastContainerFingerprint)) return;
        lastContainerFingerprint = currentFingerprint;

        upsert(new Entry(key, "chest", "Открытый контейнер", dimension,
                pos.getX(), pos.getY(), pos.getZ(), System.currentTimeMillis(), -1, items));
    }

    private static void scanPlayerShulkers(MinecraftClient client) {
        var inventory = client.player.getInventory();
        int size = Math.min(36, inventory.size());
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack == null || stack.isEmpty()
                    || !(stack.getItem() instanceof BlockItem blockItem)
                    || !(blockItem.getBlock() instanceof ShulkerBoxBlock)) {
                continue;
            }

            List<ItemEntry> contents = readShulkerContents(stack);
            String dimension = client.world.getRegistryKey().getValue().toString();
            BlockPos pos = client.player.getBlockPos();
            String key = "shulker|" + dimension + "|slot|" + slot;
            upsert(new Entry(key, "shulker", stack.getName().getString(), dimension,
                    pos.getX(), pos.getY(), pos.getZ(), System.currentTimeMillis(), slot, contents));
        }
    }

    private static List<ItemEntry> readShulkerContents(ItemStack stack) {
        List<ItemEntry> result = new ArrayList<>();
        NbtCompound blockEntityTag = stack.getSubNbt("BlockEntityTag");
        if (blockEntityTag == null) return result;
        NbtList storedItems = blockEntityTag.getList("Items", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < storedItems.size() && result.size() < MAX_SHULKER_ITEMS; i++) {
            NbtCompound stored = storedItems.getCompound(i);
            String rawId = stored.getString("id");
            Identifier id = Identifier.tryParse(rawId);
            int count = Byte.toUnsignedInt(stored.getByte("Count"));
            if (id == null || count <= 0) continue;
            Item item = Registries.ITEM.get(id);
            if (item == null || item == net.minecraft.item.Items.AIR) continue;
            result.add(new ItemEntry(id.toString(), item.getName().getString(), count));
        }
        return result;
    }

    private static void upsert(Entry entry) {
        int existingIndex = -1;
        for (int i = 0; i < ENTRIES.size(); i++) {
            if (ENTRIES.get(i).key().equals(entry.key())) {
                existingIndex = i;
                break;
            }
        }
        if (existingIndex >= 0) {
            Entry old = ENTRIES.get(existingIndex);
            if (sameContents(old, entry)) return;
            ENTRIES.remove(existingIndex);
        }
        ENTRIES.add(0, entry);
        while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.remove(ENTRIES.size() - 1);
        save();
    }

    private static boolean sameContents(Entry left, Entry right) {
        return left.type().equals(right.type()) && left.title().equals(right.title())
                && left.dimension().equals(right.dimension()) && left.x() == right.x()
                && left.y() == right.y() && left.z() == right.z()
                && left.sourceSlot() == right.sourceSlot() && left.items().equals(right.items());
    }

    public static synchronized List<Entry> recent(String type, int limit) {
        int boundedLimit = Math.max(0, Math.min(100, limit));
        return ENTRIES.stream()
                .filter(entry -> type == null || type.isBlank() || type.equals(entry.type()))
                .sorted(Comparator.comparingLong(Entry::observedAt).reversed())
                .limit(boundedLimit)
                .toList();
    }

    public static synchronized List<Entry> search(String query, int limit) {
        if (query == null || query.isBlank()) return List.of();
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return ENTRIES.stream()
                .filter(entry -> matchesSearch(entry, needle))
                .sorted(Comparator.comparingLong(Entry::observedAt).reversed())
                .limit(Math.max(0, Math.min(100, limit)))
                .toList();
    }

    static boolean matchesSearch(Entry entry, String query) {
        if (entry == null || query == null || query.isBlank()) return false;
        String needle = query.toLowerCase(Locale.ROOT);
        if (entry.title().toLowerCase(Locale.ROOT).contains(needle)) return true;
        for (ItemEntry item : entry.items()) {
            if (item.id().toLowerCase(Locale.ROOT).contains(needle)
                    || item.name().toLowerCase(Locale.ROOT).contains(needle)) return true;
        }
        return false;
    }

    public static synchronized int count(String type) {
        return (int) ENTRIES.stream()
                .filter(entry -> type == null || type.isBlank() || type.equals(entry.type()))
                .count();
    }

    private static void load() {
        if (indexFile == null || !Files.isRegularFile(indexFile)) return;
        try {
            if (Files.size(indexFile) > 4L * 1024L * 1024L) {
                throw new IOException("Индекс хранилища превышает 4 МиБ");
            }
            JsonObject root = JsonParser.parseString(Files.readString(indexFile, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!root.has("schemaVersion") || root.get("schemaVersion").getAsInt() != SCHEMA_VERSION
                    || !root.has("entries") || !root.get("entries").isJsonArray()) {
                throw new IOException("Несовместимая структура индекса хранилища");
            }
            for (JsonElement value : root.getAsJsonArray("entries")) {
                if (!value.isJsonObject() || ENTRIES.size() >= MAX_ENTRIES) continue;
                JsonObject object = value.getAsJsonObject();
                String type = string(object, "type", "chest");
                if (!"chest".equals(type) && !"shulker".equals(type)) continue;
                List<ItemEntry> items = new ArrayList<>();
                JsonArray array = object.has("items") && object.get("items").isJsonArray()
                        ? object.getAsJsonArray("items") : new JsonArray();
                for (JsonElement itemValue : array) {
                    if (!itemValue.isJsonObject() || items.size() >= MAX_CONTAINER_ITEMS) continue;
                    JsonObject item = itemValue.getAsJsonObject();
                    String id = string(item, "id", "");
                    if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) continue;
                    items.add(new ItemEntry(id, string(item, "name", id),
                            Math.max(1, Math.min(99, integer(item, "count", 1)))));
                }
                ENTRIES.add(new Entry(string(object, "key", ""),
                        type, string(object, "title", "Контейнер"),
                        string(object, "dimension", "minecraft:overworld"),
                        integer(object, "x", 0), integer(object, "y", 0), integer(object, "z", 0),
                        Math.max(0L, longValue(object, "observedAt", 0L)),
                        integer(object, "sourceSlot", -1), items));
            }
        } catch (Exception exception) {
            Path damaged = indexFile.resolveSibling("index.corrupt-" + System.currentTimeMillis() + ".json");
            try {
                Files.move(indexFile, damaged, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveError) {
                System.err.println("[VECTOR] Не удалось сохранить повреждённый индекс: " + moveError.getMessage());
            }
            ENTRIES.clear();
            System.err.println("[VECTOR] Индекс хранилища повреждён: " + exception.getMessage());
        }
    }

    private static void save() {
        if (indexFile == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);
        JsonArray entries = new JsonArray();
        for (Entry entry : ENTRIES) {
            JsonObject object = new JsonObject();
            object.addProperty("key", entry.key());
            object.addProperty("type", entry.type());
            object.addProperty("title", entry.title());
            object.addProperty("dimension", entry.dimension());
            object.addProperty("x", entry.x());
            object.addProperty("y", entry.y());
            object.addProperty("z", entry.z());
            object.addProperty("observedAt", entry.observedAt());
            object.addProperty("sourceSlot", entry.sourceSlot());
            JsonArray items = new JsonArray();
            for (ItemEntry item : entry.items()) {
                JsonObject itemObject = new JsonObject();
                itemObject.addProperty("id", item.id());
                itemObject.addProperty("name", item.name());
                itemObject.addProperty("count", item.count());
                items.add(itemObject);
            }
            object.add("items", items);
            entries.add(object);
        }
        root.add("entries", entries);

        Path temporary = indexFile.resolveSibling("index.json.tmp");
        try {
            Files.createDirectories(indexFile.getParent());
            Files.writeString(temporary, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, indexFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, indexFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            System.err.println("[VECTOR] Не удалось сохранить индекс хранилища: " + exception.getMessage());
        }
    }

    private static String string(JsonObject object, String key, String fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.getAsJsonPrimitive(key).isString()) return fallback;
        return safeText(object.get(key).getAsString(), 256);
    }

    private static int integer(JsonObject object, String key, int fallback) {
        try { return object.has(key) ? object.get(key).getAsInt() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static long longValue(JsonObject object, String key, long fallback) {
        try { return object.has(key) ? object.get(key).getAsLong() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String safeText(String value, int max) {
        if (value == null) return "";
        String clean = value.replace('\n', ' ').replace('\r', ' ').trim();
        return clean.length() <= max ? clean : clean.substring(0, max);
    }
}
