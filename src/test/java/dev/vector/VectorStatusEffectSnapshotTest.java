package dev.vector;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VectorStatusEffectSnapshotTest {
    @Test
    void storesOnlyExactNamespacedEffectIds() {
        var snapshot = new VectorStatusEffectSnapshot(Set.of("minecraft:speed", "minecraft:strength"));
        assertTrue(snapshot.contains("minecraft:speed"));
        assertTrue(snapshot.contains("minecraft:strength"));
        assertFalse(snapshot.contains("minecraft:poison"));
        assertFalse(snapshot.contains("Minecraft:Speed"));
        assertFalse(snapshot.contains("../speed"));
    }

    @Test
    void rejectsInvalidAndOversizedEffectSnapshots() {
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(null));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(Set.of("../../speed")));
        Set<String> tooMany = new HashSet<>();
        for (int i = 0; i <= VectorStatusEffectSnapshot.MAX_EFFECTS; i++) {
            tooMany.add("example:effect_" + i);
        }
        assertThrows(IllegalArgumentException.class,
                () -> new VectorStatusEffectSnapshot(tooMany));
        assertFalse(VectorExtensionSdk.isValidStatusEffectId("example:" + "a".repeat(126)));
    }
}
