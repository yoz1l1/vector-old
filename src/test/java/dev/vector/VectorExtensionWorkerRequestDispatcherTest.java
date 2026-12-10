package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerRequestDispatcherTest {
    @TempDir Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
        VectorExtensionManager.initialize(gameDirectory);
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "worker_test", "Worker test", "1.0.0",
                Map.of("hud_notify", "Разрешает уведомления.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("worker_test"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "hud_notify", true));
    }

    @Test
    void dispatchesOnlyBrokerApprovedNotificationsAndReturnsResult() {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(request("worker_test", "req_1", "Привет"), 1L));
        var dispatcher = new VectorExtensionWorkerRequestDispatcher("worker_test", queue);
        List<String> notifications = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();

        assertEquals(1, dispatcher.dispatchPending(2L, notifications::add, responses::add));
        assertEquals(List.of("Привет"), notifications);
        assertEquals(1, responses.size());
        assertTrue(responses.get(0).payload.get("allowed").getAsBoolean());
        assertEquals("req_1", responses.get(0).requestId);
    }

    @Test
    void rechecksPermissionAtDispatchTimeAndDoesNotNotifyAfterRevocation() throws Exception {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "hud_notify", false));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(request("worker_test", "req_2", "Не показывай"), 1L));
        var dispatcher = new VectorExtensionWorkerRequestDispatcher("worker_test", queue);
        List<String> notifications = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();

        dispatcher.dispatchPending(2L, notifications::add, responses::add);
        assertTrue(notifications.isEmpty());
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());
        assertTrue(responses.get(0).payload.has("error"));
        String log = java.nio.file.Files.readString(VectorExtensionManager.getLogFile());
        assertTrue(log.contains("Запрос возможности отклонён"));
        assertTrue(log.contains("hud_notify"));
        assertTrue(log.contains("Пользователь не выдал расширению разрешение"));
    }

    @Test
    void deniesRequestsWithExtraFieldsOrOversizedNotificationText() {
        var queue = new VectorExtensionWorkerMessageQueue();
        JsonObject extra = new JsonObject();
        extra.addProperty("capability", "hud_notify");
        extra.addProperty("message", "Нельзя");
        extra.addProperty("command", "/op");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_request", "worker_test", "req_extra", extra), 1L));

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(request("worker_test", "req_long", "x".repeat(121)), 2L));

        var dispatcher = new VectorExtensionWorkerRequestDispatcher("worker_test", queue);
        List<String> notifications = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        assertEquals(2, dispatcher.dispatchPending(3L, notifications::add, responses::add));
        assertTrue(notifications.isEmpty());
        assertEquals(2, responses.size());
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());
        assertFalse(responses.get(1).payload.get("allowed").getAsBoolean());
    }

    @Test
    void disablingExtensionMasterSwitchImmediatelyDeniesQueuedRequests() {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(request("worker_test", "req_disabled", "Не показывай"), 1L));
        assertTrue(VectorPermissionStore.setExtensionEnabled("worker_test", false));

        var dispatcher = new VectorExtensionWorkerRequestDispatcher("worker_test", queue);
        List<String> notifications = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        dispatcher.dispatchPending(2L, notifications::add, responses::add);

        assertTrue(notifications.isEmpty());
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());
    }

    @Test
    void ignoresNonCapabilityMessagesWithoutConstructingInvalidResponses() {
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "heartbeat", "worker_test", null, new JsonObject()), 1L));
        var dispatcher = new VectorExtensionWorkerRequestDispatcher("worker_test", queue);
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        assertEquals(1, dispatcher.dispatchPending(2L, ignored -> fail("No notification expected"), responses::add));
        assertTrue(responses.isEmpty());
    }

    @Test
    void boundsWorkPerTick() {
        var queue = new VectorExtensionWorkerMessageQueue();
        for (int i = 0; i < VectorExtensionWorkerRequestDispatcher.MAX_MESSAGES_PER_DISPATCH + 2; i++) {
            assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                    queue.offer(request("worker_test", "req_" + i, "x"), i + 1L));
        }
        var dispatcher = new VectorExtensionWorkerRequestDispatcher("worker_test", queue);
        int processed = dispatcher.dispatchPending(100L, ignored -> {}, ignored -> {});
        assertEquals(VectorExtensionWorkerRequestDispatcher.MAX_MESSAGES_PER_DISPATCH, processed);
        assertEquals(2, queue.size(100L));
    }

    private VectorExtensionWorkerProtocol.Message request(String id, String requestId, String message) {
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", message);
        return new VectorExtensionWorkerProtocol.Message("capability_request", id, requestId, payload);
    }
}
