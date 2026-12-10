package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerMessageQueueTest {
    private VectorExtensionWorkerProtocol.Message message(String requestId, String text) {
        JsonObject payload = new JsonObject();
        payload.addProperty("text", text);
        return new VectorExtensionWorkerProtocol.Message("event", "worker_test", null, payload);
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
        assertEquals("x", queue.poll(201L).payload.get("text").getAsString());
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
        String payload = "x".repeat(32_000);
        int accepted = 0;
        VectorExtensionWorkerMessageQueue.OfferResult result;
        do {
            result = queue.offer(message(null, payload), accepted + 1L);
            if (result == VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED) accepted++;
        } while (result == VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED);

        assertTrue(accepted > 0);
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
        assertEquals("newer", queue.poll(21L).payload.get("text").getAsString());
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
    void rejectsMessagesThatCannotBeEncoded() {
        var queue = new VectorExtensionWorkerMessageQueue();
        var invalid = new VectorExtensionWorkerProtocol.Message(
                "unknown_type", "worker_test", null, new JsonObject());
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.EXPIRED_OR_INVALID,
                queue.offer(invalid, 1L));
        assertEquals(0, queue.size(1L));
    }
}
