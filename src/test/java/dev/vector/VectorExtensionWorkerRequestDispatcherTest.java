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
                Map.of("hud_notify", "Разрешает уведомления.",
                        "player_status_read", "Разрешает чтение минимального снимка игрока.",
                        "world_info_read", "Разрешает чтение времени, измерения и погоды мира.",
                        "inventory_read", "Разрешает чтение ID предметов и количества в слотах.",
                        "player_position_read", "Разрешает чтение координат блока игрока.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("worker_test"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "hud_notify", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "player_status_read", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "world_info_read", true));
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
    void rejectsMalformedRequestsAtTheQueueBoundary() {
        var queue = new VectorExtensionWorkerMessageQueue();
        JsonObject extra = new JsonObject();
        extra.addProperty("capability", "hud_notify");
        extra.addProperty("message", "Нельзя");
        extra.addProperty("command", "/op");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.EXPIRED_OR_INVALID,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_request", "worker_test", "req_extra", extra), 1L));

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.EXPIRED_OR_INVALID,
                queue.offer(request("worker_test", "req_long", "x".repeat(121)), 2L));
        assertEquals(0, queue.size(3L));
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
    void requiresExplicitSubscriptionAndAcknowledgesSubscribeAndUnsubscribe() {
        var queue = new VectorExtensionWorkerMessageQueue();
        List<Boolean> subscriptionChanges = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        var dispatcher = new VectorExtensionWorkerRequestDispatcher(
                "worker_test", queue, subscriptionChanges::add);

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(subscriptionRequest("req_subscribe", "subscribe"), 1L));
        dispatcher.dispatchPending(2L, ignored -> {}, responses::add);
        assertEquals(List.of(true), subscriptionChanges);
        assertTrue(responses.get(0).payload.get("allowed").getAsBoolean());

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(subscriptionRequest("req_unsubscribe", "unsubscribe"), 3L));
        dispatcher.dispatchPending(4L, ignored -> {}, responses::add);
        assertEquals(List.of(true, false), subscriptionChanges);
        assertTrue(responses.get(1).payload.get("allowed").getAsBoolean());
    }

    @Test
    void deniesSnapshotSubscriptionWhenReadPermissionIsRevoked() {
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "player_status_read", false));
        var queue = new VectorExtensionWorkerMessageQueue();
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(subscriptionRequest("req_denied", "subscribe"), 1L));
        List<Boolean> changes = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        var dispatcher = new VectorExtensionWorkerRequestDispatcher(
                "worker_test", queue, changes::add);

        dispatcher.dispatchPending(2L, ignored -> {}, responses::add);
        assertTrue(changes.isEmpty());
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());
    }

    @Test
    void requiresDedicatedInventoryPermissionForInventorySubscription() {
        var queue = new VectorExtensionWorkerMessageQueue();
        List<Boolean> changes = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        var dispatcher = new VectorExtensionWorkerRequestDispatcher(
                "worker_test", queue, ignored -> {}, ignored -> {}, changes::add);
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "inventory_snapshot_subscribe");
        payload.addProperty("message", "subscribe");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_request", "worker_test", "inventory_sub_1", payload), 1L));
        dispatcher.dispatchPending(2L, ignored -> {}, responses::add);
        assertTrue(changes.isEmpty(), "Inventory subscription must be denied without inventory_read.");
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "inventory_read", true));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_request", "worker_test", "inventory_sub_2", payload), 3L));
        dispatcher.dispatchPending(4L, ignored -> {}, responses::add);
        assertEquals(List.of(true), changes);
        assertTrue(responses.get(1).payload.get("allowed").getAsBoolean());
    }

    @Test
    void requiresDedicatedPositionPermissionForPositionSubscription() {
        var queue = new VectorExtensionWorkerMessageQueue();
        List<Boolean> changes = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        var dispatcher = new VectorExtensionWorkerRequestDispatcher(
                "worker_test", queue, ignored -> {}, ignored -> {}, ignored -> {}, changes::add);
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "position_snapshot_subscribe");
        payload.addProperty("message", "subscribe");
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_request", "worker_test", "position_sub_1", payload), 1L));
        dispatcher.dispatchPending(2L, ignored -> {}, responses::add);
        assertTrue(changes.isEmpty());
        assertFalse(responses.get(0).payload.get("allowed").getAsBoolean());

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "player_position_read", true));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(new VectorExtensionWorkerProtocol.Message(
                        "capability_request", "worker_test", "position_sub_2", payload), 3L));
        dispatcher.dispatchPending(4L, ignored -> {}, responses::add);
        assertEquals(List.of(true), changes);
        assertTrue(responses.get(1).payload.get("allowed").getAsBoolean());
    }

    @Test
    void requiresDedicatedWorldPermissionForWorldSnapshotSubscription() {
        var queue = new VectorExtensionWorkerMessageQueue();
        List<Boolean> changes = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        var dispatcher = new VectorExtensionWorkerRequestDispatcher(
                "worker_test", queue, ignored -> {}, changes::add);

        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(worldSubscriptionRequest("req_world_sub", "subscribe"), 1L));
        dispatcher.dispatchPending(2L, ignored -> {}, responses::add);
        assertEquals(List.of(true), changes);
        assertTrue(responses.get(0).payload.get("allowed").getAsBoolean());

        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "worker_test", "world_info_read", false));
        assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                queue.offer(worldSubscriptionRequest("req_world_unsub", "unsubscribe"), 3L));
        dispatcher.dispatchPending(4L, ignored -> {}, responses::add);
        assertEquals(List.of(true), changes,
                "Revoked permission must prevent even a new unsubscribe state change.");
        assertFalse(responses.get(1).payload.get("allowed").getAsBoolean());
    }

    @Test
    void rejectsNearbyPlayerAndPlayerListCapabilitiesWithoutOpeningSubscriptions() {
        var queue = new VectorExtensionWorkerMessageQueue();
        List<Boolean> playerSubscriptions = new ArrayList<>();
        List<Boolean> worldSubscriptions = new ArrayList<>();
        List<Boolean> inventorySubscriptions = new ArrayList<>();
        List<Boolean> positionSubscriptions = new ArrayList<>();
        List<VectorExtensionWorkerProtocol.Message> responses = new ArrayList<>();
        var dispatcher = new VectorExtensionWorkerRequestDispatcher(
                "worker_test", queue, playerSubscriptions::add, worldSubscriptions::add,
                inventorySubscriptions::add, positionSubscriptions::add);

        for (String capability : List.of("nearby_players_read", "player_list_read")) {
            JsonObject payload = new JsonObject();
            payload.addProperty("capability", capability);
            payload.addProperty("message", "subscribe");
            assertEquals(VectorExtensionWorkerMessageQueue.OfferResult.ACCEPTED,
                    queue.offer(new VectorExtensionWorkerProtocol.Message(
                            "capability_request", "worker_test", "req_" + capability, payload), 1L));
        }

        assertEquals(2, dispatcher.dispatchPending(2L, ignored -> {}, responses::add));
        assertEquals(2, responses.size());
        assertTrue(responses.stream().noneMatch(r -> r.payload.get("allowed").getAsBoolean()));
        assertTrue(playerSubscriptions.isEmpty());
        assertTrue(worldSubscriptions.isEmpty());
        assertTrue(inventorySubscriptions.isEmpty());
        assertTrue(positionSubscriptions.isEmpty());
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

    private VectorExtensionWorkerProtocol.Message subscriptionRequest(String requestId, String operation) {
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "player_snapshot_subscribe");
        payload.addProperty("message", operation);
        return new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", requestId, payload);
    }

    private VectorExtensionWorkerProtocol.Message worldSubscriptionRequest(String requestId, String operation) {
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "world_snapshot_subscribe");
        payload.addProperty("message", operation);
        return new VectorExtensionWorkerProtocol.Message(
                "capability_request", "worker_test", requestId, payload);
    }

    private VectorExtensionWorkerProtocol.Message request(String id, String requestId, String message) {
        JsonObject payload = new JsonObject();
        payload.addProperty("capability", "hud_notify");
        payload.addProperty("message", message);
        return new VectorExtensionWorkerProtocol.Message("capability_request", id, requestId, payload);
    }
}
