package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionCapabilityBrokerTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
    }

    @Test
    void deniesCapabilityUntilExtensionAndPermissionAreApproved() throws Exception {
        String id = createPendingExtension();
        var request = notificationRequest(id, "Hello");

        var pendingDecision = VectorExtensionCapabilityBroker.authorize(id, request);
        assertFalse(pendingDecision.allowed);

        assertTrue(VectorExtensionStore.approveExtension(id));
        var noGrantDecision = VectorExtensionCapabilityBroker.authorize(id, request);
        assertFalse(noGrantDecision.allowed);

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "hud_notify", true));
        var grantedDecision = VectorExtensionCapabilityBroker.authorize(id, request);
        assertTrue(grantedDecision.allowed);
        assertEquals("hud_notify", grantedDecision.capability);
        assertEquals("Hello", grantedDecision.message);

        // Authorization is evaluated per request, not cached at worker startup.
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "hud_notify", false));
        assertFalse(VectorExtensionCapabilityBroker.authorize(id, request).allowed);
    }

    @Test
    void rejectsForgedIdentityUnsupportedCapabilitiesAndExtraPayloadFields() throws Exception {
        String id = createPendingExtension();
        assertTrue(VectorExtensionStore.approveExtension(id));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "hud_notify", true));

        assertFalse(VectorExtensionCapabilityBroker.authorize("other_extension",
                notificationRequest(id, "Hello")).allowed);

        JsonObject unsupportedPayload = new JsonObject();
        unsupportedPayload.addProperty("capability", "run_command");
        unsupportedPayload.addProperty("message", "/op");
        var unsupported = new VectorExtensionWorkerProtocol.Message(
                "capability_request", id, "req_2", unsupportedPayload
        );
        assertFalse(VectorExtensionCapabilityBroker.authorize(id, unsupported).allowed);

        JsonObject extraPayload = new JsonObject();
        extraPayload.addProperty("capability", "hud_notify");
        extraPayload.addProperty("message", "Hello");
        extraPayload.addProperty("command", "/op");
        var extra = new VectorExtensionWorkerProtocol.Message(
                "capability_request", id, "req_3", extraPayload
        );
        assertFalse(VectorExtensionCapabilityBroker.authorize(id, extra).allowed);
    }

    @Test
    void rejectsDisabledExtensionsAndInvalidNotificationText() throws Exception {
        String id = createPendingExtension();
        assertTrue(VectorExtensionStore.approveExtension(id));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "hud_notify", true));

        assertTrue(VectorPermissionStore.setExtensionEnabled(id, false));
        assertFalse(VectorExtensionCapabilityBroker.authorize(id, notificationRequest(id, "Hello")).allowed);

        assertTrue(VectorPermissionStore.setExtensionEnabled(id, true));
        assertFalse(VectorExtensionCapabilityBroker.authorize(id, notificationRequest(id, " ")).allowed);
        assertFalse(VectorExtensionCapabilityBroker.authorize(id,
                notificationRequest(id, "x".repeat(121))).allowed);
    }

    @Test
    void deniesCapabilityWhenPackageIsTamperedAfterApproval() throws Exception {
        String id = createPendingExtension();
        assertTrue(VectorExtensionStore.approveExtension(id));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(id, "hud_notify", true));

        Path extensionDirectory = VectorExtensionStore.getExtensionDirectory(id);
        Path automation = extensionDirectory.resolve("automation.json");
        java.nio.file.Files.writeString(automation, "{\\"changed\\":true}");

        JsonObject manifest = com.google.gson.JsonParser.parseString(
                java.nio.file.Files.readString(extensionDirectory.resolve("manifest.json"))).getAsJsonObject();
        JsonObject files = new JsonObject();
        files.addProperty("automation.json", "0".repeat(64));
        manifest.add("files", files);
        java.nio.file.Files.writeString(extensionDirectory.resolve("manifest.json"), manifest.toString());

        assertFalse(VectorExtensionCapabilityBroker.authorize(id,
                notificationRequest(id, "Should be denied")).allowed);
    }

    private String createPendingExtension() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "worker_test", "Worker test", "1.0.0",
                Map.of("hud_notify", "Разрешает уведомления.")
        ));
        return "worker_test";
    }

    private VectorExtensionWorkerProtocol.Message notificationRequest(String id, String message) {
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", message);
        return new VectorExtensionWorkerProtocol.Message(
                "capability_request", id, "req_1", payload
        );
    }
}
