package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorReminderManagerTest {
    @Test
    void lowHealthAndFoodThresholdsArePredictable() {
        assertTrue(VectorReminderManager.isLowHealth(6.0f));
        assertFalse(VectorReminderManager.isLowHealth(6.5f));
        assertTrue(VectorReminderManager.isLowFood(6));
        assertFalse(VectorReminderManager.isLowFood(7));
    }
}
