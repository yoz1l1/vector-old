package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerMessageQueueTest {
    private VectorExtensionWorkerProtocol.Message message(String requestId, String text) {
        JsonObject payload = new JsonObject();
        payload.addProperty("error", text);
        return new VectorExtensionWorkerProtocol.Message("error", "worker_test", null, payload);
    }

    @Test
    void enforcesMessageCountLimitWithoutBlockingOrDroppingExistingEntries() {
        var queue = new VectorExtensionWorkerMessageQueue();
        for (int i = 0; i < VectorExtensionWorkerMessageQueue.MAX_MESSAGES; i++) {
            assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                    queue.offer(message(null, "x"), i));
        }
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.FULL,
                queue.offer(message(null, "overflow"), 200L));
        assertEquals(VectorExtensionWorkerMessageQueue.MAX_MESSAGES, queue.size(200L));
        assertEquals("x", queue.poll(201L).payload.get("error").getAsString());
    }

    @Test
    void expiresStaleMessagesBeforeTheyCanBeDispatched() {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(message(null, "stale"), 10L));
        assertNull(queue.poll(10L + VectorExtensionWorkerMessageQueue.MAX_MESSAGE_AGE_NANOS));
        assertEquals(0, queue.size(10L + VectorExtensionWorkerMessageQueue.MAX_MESSAGE_AGE_NANOS));
        assertEquals(0, queue.queuedBytes(10L + VectorExtensionWorkerMessageQueue.MAX_MESSAGE_AGE_NANOS));
    }

    @Test
    void enforcesAggregateByteLimit() {
        var queue = new VectorExtensionWorkerMessageQueue();
        String payload = "x".repeat(160);
        int accepted = 0;
        VectorExtensionWorkerMessageQueue.OfferResult result;
        do {
            result = queue.offer(message(null, payload), accepted + 1L);
            if (result == VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED) accepted++;
        } while (result == VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED);

        assertTrue(accepted > 0);
        assertTrue(accepted < VectorExtensionWorkerMessageQueue.MAX_MESSAGES,
                "aggregate byte limit should be reached before the message-count limit");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.FULL, result);
        assertTrue(queue.queuedBytes(accepted + 1L) <= VectorExtensionWorkerMessageQueue.MAX_QUEUED_BYTES);
    }

    @Test
    void rejectsOutOfOrderEnqueueTimestamps() {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(message(null, "newer"), 20L));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.EXPIRED_OR_INVALID,
                queue.offer(message(null, "older"), 19L));
        assertEquals("newer", queue.poll(21L).payload.get("error").getAsString());
    }

    @Test
    void closeClearsQueueAndRejectsFutureMessages() {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(message(null, "pending"), 1L));
        queue.close();
        assertEquals(0, queue.size(2L));
        assertNull(queue.poll(2L));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.CLOSED,
                queue.offer(message(null, "after-close"), 3L));
    }


    @Test
    void latestEventReplacesOlderPendingEventWithoutDroppingControlMessages() {
        var queue = new VectorExtensionWorkerMessageQueue();
        long now = System.nanoTime();
        JsonObject firstPayload = new JsonObject();
        firstPayload.addProperty("event", "player_snapshot");
        firstPayload.addProperty("foodLevel", 10);
        firstPayload.addProperty("health", 10.0);
        firstPayload.addProperty("lowestEquippedDurabilityPercent", 50);
        firstPayload.addProperty("foodSaturation", 5.0);
        firstPayload.addProperty("experienceLevel", 10);
        firstPayload.addProperty("airSupply", 300);
        firstPayload.addProperty("onGround", true);
        firstPayload.addProperty("sprinting", false);
        firstPayload.addProperty("sneaking", false);
        firstPayload.addProperty("swimming", false);
        firstPayload.addProperty("touchingWater", false);
        firstPayload.addProperty("climbing", false);
        firstPayload.addProperty("fallFlying", false);
        firstPayload.addProperty("inLava", false);
        firstPayload.addProperty("wet", false);
        JsonObject controlPayload = new JsonObject();
        controlPayload.addProperty("allowed", true);
        controlPayload.addProperty("capability", "hud_notify");
        JsonObject latestPayload = new JsonObject();
        latestPayload.addProperty("event", "player_snapshot");
        latestPayload.addProperty("foodLevel", 18);
        latestPayload.addProperty("health", 18.0);
        latestPayload.addProperty("lowestEquippedDurabilityPercent", 80);
        latestPayload.addProperty("foodSaturation", 6.0);
        latestPayload.addProperty("experienceLevel", 16);
        latestPayload.addProperty("airSupply", 280);
        latestPayload.addProperty("onGround", true);
        latestPayload.addProperty("sprinting", true);
        latestPayload.addProperty("sneaking", false);
        latestPayload.addProperty("swimming", false);
        latestPayload.addProperty("touchingWater", false);
        latestPayload.addProperty("climbing", false);
        latestPayload.addProperty("fallFlying", false);
        latestPayload.addProperty("inLava", false);
        latestPayload.addProperty("wet", false);

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "event", "worker_test", null, firstPayload), now));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_result", "worker_test", "req_01", controlPayload), now + 1));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offerLatestEvent(new VectorExtensionWorkerProtocol.Message(
                        "event", "worker_test", null, latestPayload), now + 2));

        assertEquals(2, queue.size(now + 3));
        assertEquals("capability_result", queue.poll(now + 3).type);
        var latest = queue.poll(now + 3);
        assertEquals("event", latest.type);
        assertEquals(18.0, latest.payload.get("health").getAsDouble());
        assertNull(queue.poll(now + 3));
    }

    @Test
    void rejectsReplayedCapabilityRequestIdsWithinMessageLifetime() {
        var queue = new VectorExtensionWorkerMessageQueue();
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", "hello");
        var first = new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "req_replay", payload);
        var replay = new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "req_replay", payload);

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED, queue.offer(first, 10L));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.EXPIRED_OR_INVALID, queue.offer(replay, 11L));
        assertEquals(1, queue.size(11L));
    }

    @Test
    void permitsRequestIdReuseOnlyAfterReplayWindowExpires() {
        var queue = new VectorExtensionWorkerMessageQueue();
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", "hello");
        var first = new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "req_reuse", payload);
        var later = new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", "req_reuse", payload);

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED, queue.offer(first, 10L));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(later, 10L + VectorExtensionWorkerMessageQueue.MAX_MESSAGE_AGE_NANOS));
    }

    @Test
    void rejectsMessagesThatCannotBeEncoded() {
        var queue = new VectorExtensionWorkerMessageQueue();
        var invalid = new VectorExtensionWorkerProtocol.Message(
                "unknown_type", "worker_test", null, new JsonObject());
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.EXPIRED_OR_INVALID,
                queue.offer(invalid, 1L));
        assertEquals(0, queue.size(1L));
    }
}
