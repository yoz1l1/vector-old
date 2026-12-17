package dev.vector;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorStorageMemoryTest {
    @Test
    void searchMatchesDisplayNameAndRegistryId() {
        var entry = new VectorStorageMemory.Entry("chest-1", "chest", "Открытый контейнер",
                "minecraft:overworld", 10, 64, -5, 100L, -1,
                List.of(new VectorStorageMemory.ItemEntry("minecraft:diamond", "Алмаз", 12)));

        assertTrue(VectorStorageMemory.matchesSearch(entry, "алмаз"));
        assertTrue(VectorStorageMemory.matchesSearch(entry, "minecraft:diamond"));
        assertFalse(VectorStorageMemory.matchesSearch(entry, "незерит"));
    }

    @Test
    void entryBoundsAndCopiesItemList() {
        var items = new java.util.ArrayList<VectorStorageMemory.ItemEntry>();
        items.add(new VectorStorageMemory.ItemEntry("minecraft:iron_ingot", "Железный слиток", 150));
        var entry = new VectorStorageMemory.Entry("shulker-1", "shulker", "Шалкер",
                "minecraft:overworld", 0, 64, 0, 100L, 3, items);

        assertEquals(99, entry.items().get(0).count());
        items.clear();
        assertEquals(1, entry.items().size());
    }
}
