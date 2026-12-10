package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerProtocolTest {
    @Test
    void roundTripsCapabilityRequestWithStableExtensionIdentity() throws Exception {
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", "Test");

        var message = new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "request_01", payload
        );
        String encoded = VectorExtensionWorkerProtocol.encode(message);
        var decoded = VectorExtensionWorkerProtocol.decode(encoded, "worker_test");

        assertEquals("capability_request", decoded.type);
        assertEquals("worker_test", decoded.extensionId);
        assertEquals("request_01", decoded.requestId);
        assertEquals("hud_notify", decoded.payload.get("capability").getAsString());
    }

    @Test
    void rejectsMessageClaimingAnotherExtensionsIdentity() throws Exception {
        JsonObject payload = new JsonObject();
        String encoded = VectorExtensionWorkerProtocol.encode(
                new VectorExtensionWorkerProtocol.Message("heartbeat", "worker_alpha", null, payload)
        );

        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(encoded, "worker_beta"));
    }

    @Test
    void decodingRequiresHostOwnedExtensionIdentity() {
        assertThrows(IOException.class, () -> VectorExtensionWorkerProtocol.decode(
                "{\"protocolVersion\":1,\"type\":\"heartbeat\",\"extensionId\":\"worker_test\","
                        + "\"requestId\":null,\"payload\":{}}", null
        ));
    }

    @Test
    void rejectsUnknownFieldsAndUnsupportedProtocolVersions() {
        String unknownField = """
                {"protocolVersion":1,"type":"heartbeat","extensionId":"worker_test",
                 "requestId":null,"payload":{},"trusted":true}
                """;
        String unsupportedVersion = """
                {"protocolVersion":2,"type":"heartbeat","extensionId":"worker_test",
                 "requestId":null,"payload":{}}
                """;

        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(unknownField, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(unsupportedVersion, "worker_test"));
    }

    @Test
    void requiresRequestIdsOnlyForCapabilityRequestAndResult() {
        JsonObject payload = new JsonObject();

        assertThrows(IOException.class, () -> VectorExtensionWorkerProtocol.encode(
                new VectorExtensionWorkerProtocol.Message("capability_request", "worker_test", null, payload)
        ));
        assertThrows(IOException.class, () -> VectorExtensionWorkerProtocol.encode(
                new VectorExtensionWorkerProtocol.Message("heartbeat", "worker_test", "unexpected", payload)
        ));
    }

    @Test
    void rejectsOversizedMessages() {
        JsonObject payload = new JsonObject();
        payload.addProperty("data", "x".repeat(VectorExtensionWorkerProtocol.MAX_MESSAGE_BYTES));

        assertThrows(IOException.class, () -> VectorExtensionWorkerProtocol.encode(
                new VectorExtensionWorkerProtocol.Message("event", "worker_test", null, payload)
        ));
        assertThrows(IOException.class, () -> VectorExtensionWorkerProtocol.decode(
                " ".repeat(VectorExtensionWorkerProtocol.MAX_MESSAGE_BYTES + 1), "worker_test"
        ));
    }
}
