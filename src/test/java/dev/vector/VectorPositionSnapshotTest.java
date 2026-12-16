package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorPositionSnapshotTest {
    @Test
    void acceptsValidBlockCoordinates() {
        var snapshot = new VectorPositionSnapshot(120, 64, -300);
        assertEquals(120, snapshot.x());
        assertEquals(64, snapshot.y());
        assertEquals(-300, snapshot.z());
    }

    @Test
    void rejectsCoordinatesOutsideMinecraftWorldBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> new VectorPositionSnapshot(30_000_001, 64, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorPositionSnapshot(0, 2049, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorPositionSnapshot(0, 64, -30_000_001));
    }
}
