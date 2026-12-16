package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorWorldSnapshotTest {
    @Test
    void acceptsBoundedWorldMetadata() {
        var snapshot = new VectorWorldSnapshot(
                23_999, "minecraft:the_nether", true, false);
        assertEquals(23_999, snapshot.worldTime());
        assertEquals("minecraft:the_nether", snapshot.dimension());
        assertTrue(snapshot.raining());
        assertFalse(snapshot.thundering());
    }

    @Test
    void exposesOnlyTheBlockDirectlyBelowPlayerAndBoundedLightValues() {
        var snapshot = new VectorWorldSnapshot(
                12_000, "minecraft:overworld", false, false,
                "minecraft:stone", 4, 12, 5, 16);
        assertEquals("minecraft:stone", snapshot.blockBelowId());
        assertEquals(4, snapshot.blockLight());
        assertEquals(12, snapshot.skyLight());
        assertEquals(5, snapshot.biomeCategory());
        assertEquals(16, snapshot.structureCategory());
    }

    @Test
    void legacyWorldSnapshotMarksLocalBlockAndLightAsUnavailable() {
        var snapshot = new VectorWorldSnapshot(
                6_000, "minecraft:overworld", false, false);
        assertEquals(VectorWorldSnapshot.NO_BLOCK_DATA, snapshot.blockBelowId());
        assertEquals(VectorWorldSnapshot.NO_LIGHT_DATA, snapshot.blockLight());
        assertEquals(VectorWorldSnapshot.NO_LIGHT_DATA, snapshot.skyLight());
        assertEquals(VectorWorldSnapshot.NO_BIOME_DATA, snapshot.biomeCategory());
        assertEquals(VectorWorldSnapshot.NO_STRUCTURE_DATA, snapshot.structureCategory());
    }

    @Test
    void rejectsInvalidLocalBlockAndLightValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:overworld",
                        false, false, "../../outside", 4, 12));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:overworld",
                        false, false, "minecraft:stone", 16, 12));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:overworld",
                        false, false, "minecraft:stone", 4, -2));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:overworld",
                        false, false, "minecraft:stone", 4, 12, 13, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:overworld",
                        false, false, "minecraft:stone", 4, 12, 0, 17));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:overworld",
                        false, false, null, 4, 12));
    }

    @Test
    void rejectsInvalidTimeAndDimension() {
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(24_000, "minecraft:overworld", false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(-1, "minecraft:overworld", false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "../../outside", false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorWorldSnapshot(100, "minecraft:" + "x".repeat(130), false, false));
    }
}
