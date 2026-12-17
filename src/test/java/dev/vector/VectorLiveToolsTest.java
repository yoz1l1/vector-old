package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VectorLiveToolsTest {
    @Test
    void formatsEffectDurationsWithoutNegativeValues() {
        assertEquals("0:00", VectorLiveTools.formatDuration(0));
        assertEquals("0:01", VectorLiveTools.formatDuration(39));
        assertEquals("1:00", VectorLiveTools.formatDuration(1200));
        assertEquals("∞", VectorLiveTools.formatDuration(-1));
    }

    @Test
    void durabilityLabelsUseBoundedPercentageBands() {
        assertEquals("Критично", VectorLiveTools.durabilityLabel(-10));
        assertEquals("Критично", VectorLiveTools.durabilityLabel(10));
        assertEquals("Низкая", VectorLiveTools.durabilityLabel(30));
        assertEquals("Средняя", VectorLiveTools.durabilityLabel(60));
        assertEquals("Хорошая", VectorLiveTools.durabilityLabel(100));
        assertEquals("Хорошая", VectorLiveTools.durabilityLabel(150));
    }
}
