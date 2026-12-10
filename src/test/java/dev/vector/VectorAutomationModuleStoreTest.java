package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VectorAutomationModuleStoreTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
    }

    @Test
    void validDurabilityAutomationIsStoredAsPendingAndLoadsValidatedRule() throws Exception {
        String proposal = """
                {
                  "displayName": "Durability warning",
                  "trigger": {
                    "type": "durability_below",
                    "threshold": 20,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Equipment durability is low"
                  }
                }
                """;

        String id = VectorAutomationModuleStore.createPendingModule(proposal);

        assertTrue(VectorExtensionStore.isRegistered(id));
        assertEquals("pending_approval", VectorExtensionStore.getStatus(id));
        assertFalse(VectorPermissionStore.isExtensionEnabled(id));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled(id, "hud_notify"));

        VectorAutomationModuleStore.Rule rule = VectorAutomationModuleStore.loadRule(id);
        assertEquals("durability_below", rule.trigger);
        assertEquals(20, rule.threshold);
        assertEquals(60, rule.cooldownSeconds);
        assertEquals("Equipment durability is low", rule.message);
    }

    @Test
    void unsupportedActionIsRejectedWithoutRegisteringAnExtension() {
        String proposal = """
                {
                  "displayName": "Unsupported action",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "run_command",
                    "message": "not allowed"
                  }
                }
                """;

        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(proposal));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void outOfRangeThresholdAndExtraFieldsAreRejected() {
        String invalidThreshold = """
                {
                  "displayName": "Invalid threshold",
                  "trigger": {
                    "type": "durability_below",
                    "threshold": 100,
                    "cooldownSeconds": 60
                  },
                  "action": {
                    "type": "notify",
                    "message": "Warning"
                  }
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(invalidThreshold));

        String extraField = """
                {
                  "displayName": "Extra field",
                  "trigger": {
                    "type": "hunger_below",
                    "threshold": 10,
                    "cooldownSeconds": 60,
                    "command": "/op"
                  },
                  "action": {
                    "type": "notify",
                    "message": "Warning"
                  }
                }
                """;
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(extraField));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }

    @Test
    void markdownWrappedOrOversizedResponsesAreRejected() {
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule(
                "```json\n{}\n```"
        ));
        assertThrows(IOException.class, () -> VectorAutomationModuleStore.createPendingModule("{" + " ".repeat(8192) + "}"));
        assertTrue(VectorPermissionStore.getExtensionIds().isEmpty());
    }
}
