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
