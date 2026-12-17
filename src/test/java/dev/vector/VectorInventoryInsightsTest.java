package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorInventoryInsightsTest {
    @Test
    void tracksUsefulResourceIdentifiers() {
        assertTrue(VectorInventoryInsights.isTrackedResource("minecraft:diamond"));
        assertTrue(VectorInventoryInsights.isTrackedResource("minecraft:ancient_debris"));
        assertFalse(VectorInventoryInsights.isTrackedResource("minecraft:stone"));
        assertFalse(VectorInventoryInsights.isTrackedResource(null));
    }
}
