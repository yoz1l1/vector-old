package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorAutoEatManagerTest {
    @Test
    void onlyTriggersBelowConfiguredThreshold() {
        assertTrue(VectorAutoEatManager.shouldTrigger(3, 4));
        assertFalse(VectorAutoEatManager.shouldTrigger(4, 4));
        assertFalse(VectorAutoEatManager.shouldTrigger(20, 4));
        assertFalse(VectorAutoEatManager.shouldTrigger(-1, 4));
    }

    @Test
    void clampsThresholdToValidHungerRange() {
        assertEquals(1, VectorAutoEatManager.clampThreshold(-2));
        assertEquals(4, VectorAutoEatManager.clampThreshold(4));
        assertEquals(20, VectorAutoEatManager.clampThreshold(99));
    }

    @Test
    void parsesThresholdFromSpokenRussianCommand() {
        assertEquals(4, VectorAutoEatManager.parseThreshold("следи за голодом ниже 4 единиц", 7));
        assertEquals(6, VectorAutoEatManager.parseThreshold("контролируй голод меньше 6", 4));
        assertEquals(7, VectorAutoEatManager.parseThreshold("следи за голодом", 7));
        assertEquals(4, VectorAutoEatManager.parseThreshold("следи за голодом ниже к примеру 4 единиц голода", 7));
        assertEquals(7, VectorAutoEatManager.parseThreshold("не следи за голодом", 7));
    }
}
