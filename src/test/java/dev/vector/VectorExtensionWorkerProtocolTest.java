package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerProtocolTest {
    @Test
    void handshakeVersionMustBeAnExactIntegerAndOnlyExpectedField() throws Exception {
        JsonObject valid = new JsonObject();
        valid.addProperty("protocolVersion", VectorExtensionWorkerProtocol.PROTOCOL_VERSION);
        assertEquals(VectorExtensionWorkerProtocol.PROTOCOL_VERSION,
                VectorExtensionWorkerProtocol.readHandshakeVersion(valid));

        JsonObject fractional = new JsonObject();
        fractional.addProperty("protocolVersion", 1.5);
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.readHandshakeVersion(fractional));

        JsonObject extra = new JsonObject();
        extra.addProperty("protocolVersion", 2);
        extra.addProperty("capability", "hud_notify");
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.readHandshakeVersion(extra));

        JsonObject string = new JsonObject();
        string.addProperty("protocolVersion", "2");
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.readHandshakeVersion(string));
    }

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
                "{\"protocolVersion\":2,\"type\":\"heartbeat\",\"extensionId\":\"worker_test\","
                        + "\"requestId\":null,\"payload\":{}}", null
        ));
    }

    @Test
    void rejectsUnknownFieldsAndUnsupportedProtocolVersions() {
        String unknownField = """
                {"protocolVersion":2,"type":"heartbeat","extensionId":"worker_test",
                 "requestId":null,"payload":{},"trusted":true}
                """;
        String unsupportedVersion = """
                {"protocolVersion":1,"type":"heartbeat","extensionId":"worker_test",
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
    void decodesHostMessagesForTheWorkerSideOfTheTransport() throws Exception {
        String hostEvent = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"player_snapshot","foodLevel":20,
                 "health":20,"lowestEquippedDurabilityPercent":100,"foodSaturation":1.5,
                 "experienceLevel":12,"airSupply":300,"onGround":true,"sprinting":false,
                 "sneaking":false,"swimming":false,"touchingWater":false,"climbing":false,
                 "fallFlying":false,"inLava":false,"wet":false}}
                """;
        assertEquals("event",
                VectorExtensionWorkerProtocol.decode(hostEvent, "worker_test").type);
    }

    @Test
    void rejectsPlayerSnapshotWithOutOfRangeFoodSaturation() {
        String invalidSaturation = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"player_snapshot","foodLevel":20,
                 "health":20,"lowestEquippedDurabilityPercent":100,"foodSaturation":20.1,
                 "experienceLevel":12,"airSupply":300,"onGround":true,"sprinting":false,
                 "sneaking":false,"swimming":false,"touchingWater":false,"climbing":false,
                 "fallFlying":false,"inLava":false,"wet":false}}
                """;
        assertThrows(java.io.IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidSaturation, "worker_test"));
    }

    @Test
    void playerStatusEventRejectsInventoryAndPositionFields() {
        String extraInventoryField = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"player_snapshot","foodLevel":20,
                 "health":20,"lowestEquippedDurabilityPercent":100,"foodSaturation":5,
                 "experienceLevel":12,"airSupply":300,"onGround":true,"sprinting":false,
                 "sneaking":false,"swimming":false,"touchingWater":false,"climbing":false,
                 "fallFlying":false,"inLava":false,"wet":false,"selectedHotbarSlot":0}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(extraInventoryField, "worker_test"));
    }

    @Test
    void validatesInboundWorkerPayloadFieldsAndNumericBounds() {
        String extraCapabilityField = """
                {"protocolVersion":2,"type":"capability_request","extensionId":"worker_test",
                 "requestId":"req_1","payload":{"capability":"hud_notify","message":"Hi","command":"op"}}
                """;
        String malformedHeartbeat = """
                {"protocolVersion":2,"type":"heartbeat","extensionId":"worker_test",
                 "requestId":null,"payload":{"alive":true}}
                """;
        String invalidHandshake = """
                {"protocolVersion":2,"type":"hello","extensionId":"worker_test",
                 "requestId":null,"payload":{"protocolVersion":2.5}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(extraCapabilityField, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(malformedHeartbeat, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidHandshake, "worker_test"));
    }

    @Test
    void acceptsBoundedInventorySnapshotAndRejectsInvalidSlots() throws Exception {
        String valid = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"inventory_snapshot","selectedSlot":0,"slots":[
                 {"slot":0,"itemId":"minecraft:stone","count":64},
                 {"slot":40,"itemId":"minecraft:diamond","count":2}]}}
                """;
        var decoded = VectorExtensionWorkerProtocol.decode(valid, "worker_test");
        assertEquals(2, decoded.payload.getAsJsonArray("slots").size());

        String duplicateSlot = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"inventory_snapshot","selectedSlot":0,"slots":[
                 {"slot":0,"itemId":"minecraft:stone","count":64},
                 {"slot":0,"itemId":"minecraft:dirt","count":1}]}}
                """;
        String invalidItemId = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"inventory_snapshot","selectedSlot":0,"slots":[
                 {"slot":0,"itemId":"../../escape","count":1}]}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(duplicateSlot, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidItemId, "worker_test"));
    }

    @Test
    void acceptsIntegerPositionSnapshotAndRejectsOutOfBoundsCoordinates() throws Exception {
        String valid = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"position_snapshot","x":120,"y":64,"z":-300}}
                """;
        assertEquals(120, VectorExtensionWorkerProtocol.decode(valid, "worker_test")
                .payload.get("x").getAsInt());
        String invalid = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"position_snapshot","x":30000001,"y":64,"z":0}}
                """;
        String fractional = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"position_snapshot","x":1.5,"y":64,"z":0}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalid, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(fractional, "worker_test"));
    }

    @Test
    void acceptsBoundedWorldSnapshotAndRejectsMalformedWorldMetadata() throws Exception {
        String valid = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000,
                 "dimension":"minecraft:overworld","raining":true,"thundering":false,"blockBelowId":"minecraft:stone","blockLight":4,"skyLight":12,"biomeCategory":5,"structureCategory":16}}
                """;
        var decoded = VectorExtensionWorkerProtocol.decode(valid, "worker_test");
        assertEquals("world_snapshot", decoded.payload.get("event").getAsString());
        assertEquals("minecraft:overworld", decoded.payload.get("dimension").getAsString());
        assertEquals("minecraft:stone", decoded.payload.get("blockBelowId").getAsString());
        assertEquals(4, decoded.payload.get("blockLight").getAsInt());
        assertEquals(12, decoded.payload.get("skyLight").getAsInt());

        String fractionalTime = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000.5,
                 "dimension":"minecraft:overworld","raining":true,"thundering":false,"blockBelowId":"minecraft:stone","blockLight":4,"skyLight":12,"biomeCategory":5,"structureCategory":16}}
                """;
        String invalidDimension = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000,
                 "dimension":"../../outside","raining":true,"thundering":false,"blockBelowId":"minecraft:stone","blockLight":4,"skyLight":12,"biomeCategory":5,"structureCategory":16}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(fractionalTime, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidDimension, "worker_test"));
    }

    @Test
    void rejectsWorldSnapshotWithOutOfRangeBiomeOrStructureCategory() {
        String invalidBiome = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000,
                 "dimension":"minecraft:overworld","raining":false,"thundering":false,
                 "blockBelowId":"minecraft:stone","blockLight":4,"skyLight":12,
                 "biomeCategory":13,"structureCategory":0}}
                """;
        String invalidStructure = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000,
                 "dimension":"minecraft:overworld","raining":false,"thundering":false,
                 "blockBelowId":"minecraft:stone","blockLight":4,"skyLight":12,
                 "biomeCategory":5,"structureCategory":17}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidBiome, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidStructure, "worker_test"));
    }

    @Test
    void rejectsWorldSnapshotWithInvalidLocalBlockOrLightValues() {
        String invalidBlock = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000,
                 "dimension":"minecraft:overworld","raining":false,"thundering":false,
                 "blockBelowId":"../../outside","blockLight":4,"skyLight":12}}
                """;
        String invalidLight = """
                {"protocolVersion":2,"type":"event","extensionId":"worker_test",
                 "requestId":null,"payload":{"event":"world_snapshot","worldTime":12000,
                 "dimension":"minecraft:overworld","raining":false,"thundering":false,
                 "blockBelowId":"minecraft:stone","blockLight":16,"skyLight":12}}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidBlock, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(invalidLight, "worker_test"));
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

    @Test
    void rejectsDuplicateNestedKeysAndTrailingJsonValues() {
        String duplicateNested = """
                {"protocolVersion":2,"type":"heartbeat","extensionId":"worker_test",
                 "requestId":null,"payload":{"meta":{"role":"user","role":"host"}}}
                """;
        String trailingValue = """
                {"protocolVersion":2,"type":"heartbeat","extensionId":"worker_test",
                 "requestId":null,"payload":{}} {}
                """;
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(duplicateNested, "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(trailingValue, "worker_test"));
    }

    @Test
    void rejectsExcessiveNestingAndElementCounts() {
        String prefix = "{\"protocolVersion\":2,\"type\":\"heartbeat\",\"extensionId\":\"worker_test\","
                + "\"requestId\":null,\"payload\":";
        String deep = "{}";
        for (int i = 0; i < 40; i++) deep = "{\"nested\":" + deep + "}";
        final String deepJson = deep;
        String many = "[" + String.join(",", java.util.Collections.nCopies(4100, "0")) + "]";
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(prefix + deepJson + "}", "worker_test"));
        assertThrows(IOException.class,
                () -> VectorExtensionWorkerProtocol.decode(prefix + many + "}", "worker_test"));
    }
}
