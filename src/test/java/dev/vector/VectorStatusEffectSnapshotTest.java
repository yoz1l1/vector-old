package dev.vector;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VectorStatusEffectSnapshotTest {
    @Test
    void storesOnlyExactNamespacedEffectIds() {
        var snapshot = new VectorStatusEffectSnapshot(java.util.Map.of(
                "minecraft:speed", new VectorStatusEffectSnapshot.EffectData(80, 1),
                "minecraft:strength", new VectorStatusEffectSnapshot.EffectData(200, 0)));
        assertTrue(snapshot.contains("minecraft:speed"));
        assertTrue(snapshot.contains("minecraft:strength"));
        assertEquals(80, snapshot.durationTicks("minecraft:speed"));
        assertEquals(2, snapshot.effectLevel("minecraft:speed"));
        assertFalse(snapshot.contains("minecraft:poison"));
        assertFalse(snapshot.contains("Minecraft:Speed"));
        assertFalse(snapshot.contains("../speed"));
    }

    @Test
    void idOnlySnapshotsDoNotPretendToKnowDurationOrLevel() {
        var snapshot = new VectorStatusEffectSnapshot(Set.of("minecraft:speed"));
        assertTrue(snapshot.contains("minecraft:speed"));
        assertEquals(VectorStatusEffectSnapshot.NO_DURATION_DATA, snapshot.durationTicks("minecraft:speed"));
        assertEquals(0, snapshot.effectLevel("minecraft:speed"));
        assertEquals(Set.of("minecraft:speed"), snapshot.effectIds());
    }

    @Test
    void rejectsInvalidAndOversizedEffectSnapshots() {
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot((Set<String>) null));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(Set.of("../../speed")));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(java.util.Map.of(
                        "minecraft:speed", new VectorStatusEffectSnapshot.EffectData(-3, 0))));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(java.util.Map.of(
                        "minecraft:speed", new VectorStatusEffectSnapshot.EffectData(20, 256))));
        Set<String> tooMany = new HashSet<>();
        for (int i = 0; i <= VectorStatusEffectSnapshot.MAX_EFFECTS; i++) {
            tooMany.add("example:effect_" + i);
        }
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(tooMany));
        assertFalse(VectorExtensionSdk.isValidStatusEffectId("example:" + "a".repeat(126)));
    }
}
