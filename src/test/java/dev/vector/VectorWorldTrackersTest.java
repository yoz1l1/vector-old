package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorWorldTrackersTest {
    @Test
    void convertsNetherAndOverworldCoordinatesUsingFloorDivision() {
        assertEquals(12, VectorWorldTrackers.overworldToNether(99));
        assertEquals(-13, VectorWorldTrackers.overworldToNether(-99));
        assertEquals(800, VectorWorldTrackers.netherToOverworld(100));
        assertEquals(-800, VectorWorldTrackers.netherToOverworld(-100));
    }

    @Test
    void transitionLabelNamesBothDimensions() {
        var transition = new VectorWorldTrackers.DimensionTransition(
                "minecraft:overworld", 80, 64, -40,
                "minecraft:the_nether", 10, 70, -5, 123L);
        assertEquals("minecraft:overworld → minecraft:the_nether",
                VectorWorldTrackers.transitionLabel(transition));
    }
}
