package dev.vector;

import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Host-side dispatcher for messages received from one worker.
 *
 * The caller must invoke dispatchPending on the Minecraft client thread.
 * Every capability request is authorized at dispatch time; no grant is cached.
 * Only explicitly supported host actions and read-only snapshot subscriptions are
 * handled; Minecraft objects are never exposed to the worker.
 */
public final class VectorExtensionWorkerRequestDispatcher {
    public static final int MAX_MESSAGES_PER_DISPATCH = 16;

    public enum DispatchResult {
        DISPATCHED, EMPTY, INVALID_MESSAGE, DENIED, CALLBACK_FAILED
    }

    private final String trustedExtensionId;
    private final VectorExtensionWorkerMessageQueue incoming;
    private final Consumer<Boolean> snapshotSubscriptionHandler;
    private final Consumer<Boolean> worldSnapshotSubscriptionHandler;
    private final Consumer<Boolean> inventorySnapshotSubscriptionHandler;
    private final Consumer<Boolean> positionSnapshotSubscriptionHandler;

    public VectorExtensionWorkerRequestDispatcher(String trustedExtensionId,
                                                   VectorExtensionWorkerMessageQueue incoming) {
        this(trustedExtensionId, incoming, ignored -> {}, ignored -> {}, ignored -> {}, ignored -> {});
    }

    public VectorExtensionWorkerRequestDispatcher(String trustedExtensionId,
                                                   VectorExtensionWorkerMessageQueue incoming,
                                                   Consumer<Boolean> snapshotSubscriptionHandler) {
        this(trustedExtensionId, incoming, snapshotSubscriptionHandler, ignored -> {}, ignored -> {});
    }

    public VectorExtensionWorkerRequestDispatcher(String trustedExtensionId,
                                                   VectorExtensionWorkerMessageQueue incoming,
                                                   Consumer<Boolean> snapshotSubscriptionHandler,
                                                   Consumer<Boolean> worldSnapshotSubscriptionHandler) {
        this(trustedExtensionId, incoming, snapshotSubscriptionHandler, worldSnapshotSubscriptionHandler, ignored -> {}, ignored -> {});
    }

    public VectorExtensionWorkerRequestDispatcher(String trustedExtensionId,
                                                   VectorExtensionWorkerMessageQueue incoming,
                                                   Consumer<Boolean> snapshotSubscriptionHandler,
                                                   Consumer<Boolean> worldSnapshotSubscriptionHandler,
                                                   Consumer<Boolean> inventorySnapshotSubscriptionHandler) {
        this(trustedExtensionId, incoming, snapshotSubscriptionHandler, worldSnapshotSubscriptionHandler,
                inventorySnapshotSubscriptionHandler, ignored -> {});
    }

    public VectorExtensionWorkerRequestDispatcher(String trustedExtensionId,
                                                   VectorExtensionWorkerMessageQueue incoming,
                                                   Consumer<Boolean> snapshotSubscriptionHandler,
                                                   Consumer<Boolean> worldSnapshotSubscriptionHandler,
                                                   Consumer<Boolean> inventorySnapshotSubscriptionHandler,
                                                   Consumer<Boolean> positionSnapshotSubscriptionHandler) {
        if (trustedExtensionId == null || !trustedExtensionId.matches("[a-z][a-z0-9_-]{2,47}")) {
            throw new IllegalArgumentException("Некорректный доверенный ID расширения.");
        }
        this.trustedExtensionId = trustedExtensionId;
        this.incoming = Objects.requireNonNull(incoming, "incoming");
        this.snapshotSubscriptionHandler = Objects.requireNonNull(
                snapshotSubscriptionHandler, "snapshotSubscriptionHandler");
        this.worldSnapshotSubscriptionHandler = Objects.requireNonNull(
                worldSnapshotSubscriptionHandler, "worldSnapshotSubscriptionHandler");
        this.inventorySnapshotSubscriptionHandler = Objects.requireNonNull(
                inventorySnapshotSubscriptionHandler, "inventorySnapshotSubscriptionHandler");
        this.positionSnapshotSubscriptionHandler = Objects.requireNonNull(
                positionSnapshotSubscriptionHandler, "positionSnapshotSubscriptionHandler");
    }

    /**
     * Processes at most MAX_MESSAGES_PER_DISPATCH to avoid monopolizing a client tick.
     * Each response is returned to the caller for transport to the worker.
     */
    private static String safeCapabilityName(VectorExtensionWorkerProtocol.Message request) {
        if (request.payload == null || !request.payload.has("capability")
                || !request.payload.get("capability").isJsonPrimitive()
                || !request.payload.getAsJsonPrimitive("capability").isString()) {
            return "неизвестная возможность";
        }
        String capability = request.payload.get("capability").getAsString();
        return capability.matches("[a-z][a-z0-9_]{0,47}") ? capability : "некорректный идентификатор";
    }

    public int dispatchPending(long nowNanos, Consumer<String> hudNotifier,
                               Consumer<VectorExtensionWorkerProtocol.Message> responseSink) {
        Objects.requireNonNull(hudNotifier, "hudNotifier");
        Objects.requireNonNull(responseSink, "responseSink");
        int processed = 0;
        while (processed < MAX_MESSAGES_PER_DISPATCH) {
            VectorExtensionWorkerProtocol.Message request = incoming.poll(nowNanos);
            if (request == null) break;
            processed++;
            if (!"capability_request".equals(request.type) || request.requestId == null) {
                continue;
            }

            if ("player_snapshot_subscribe".equals(safeCapabilityName(request))) {
                String operation = request.payload.has("message")
                        && request.payload.get("message").isJsonPrimitive()
                        && request.payload.getAsJsonPrimitive("message").isString()
                        ? request.payload.get("message").getAsString() : "";
                boolean allowed = ("subscribe".equals(operation) || "unsubscribe".equals(operation))
                        && "installed".equals(VectorExtensionStore.getStatus(trustedExtensionId))
                        && VectorPermissionStore.isExtensionEnabled(trustedExtensionId)
                        && VectorPermissionStore.isExtensionPermissionEnabled(
                                trustedExtensionId, "player_status_read")
                        && VectorExtensionStore.verifyPackageIntegrity(trustedExtensionId);
                String error = "Не удалось изменить подписку: требуется установленное и включённое расширение, "
                        + "разрешение player_status_read и корректный пакет.";
                JsonObject subscriptionPayload = new JsonObject();
                subscriptionPayload.addProperty("allowed", allowed);
                if (allowed) subscriptionPayload.addProperty("capability", "player_snapshot_subscribe");
                else subscriptionPayload.addProperty("error", error);
                boolean responseQueued = false;
                try {
                    responseSink.accept(new VectorExtensionWorkerProtocol.Message(
                            "capability_result", trustedExtensionId, request.requestId, subscriptionPayload));
                    responseQueued = true;
                } catch (RuntimeException ignored) { }
                // Do not activate a data stream unless its acknowledgement was accepted
                // by the host transport queue.
                if (allowed && responseQueued) {
                    try {
                        snapshotSubscriptionHandler.accept("subscribe".equals(operation));
                    } catch (RuntimeException ignored) {
                        // The supervisor callback is an in-memory state update and should not fail.
                    }
                }
                continue;
            }

            if ("world_snapshot_subscribe".equals(safeCapabilityName(request))) {
                String operation = request.payload.has("message")
                        && request.payload.get("message").isJsonPrimitive()
                        && request.payload.getAsJsonPrimitive("message").isString()
                        ? request.payload.get("message").getAsString() : "";
                boolean allowed = ("subscribe".equals(operation) || "unsubscribe".equals(operation))
                        && "installed".equals(VectorExtensionStore.getStatus(trustedExtensionId))
                        && VectorPermissionStore.isExtensionEnabled(trustedExtensionId)
                        && VectorPermissionStore.isExtensionPermissionEnabled(
                                trustedExtensionId, "world_info_read")
                        && VectorExtensionStore.verifyPackageIntegrity(trustedExtensionId);
                String error = "Требуются установленное и включённое расширение, разрешение world_info_read и корректный пакет.";
                JsonObject subscriptionPayload = new JsonObject();
                subscriptionPayload.addProperty("allowed", allowed);
                if (allowed) subscriptionPayload.addProperty("capability", "world_snapshot_subscribe");
                else subscriptionPayload.addProperty("error", error);
                boolean responseQueued = false;
                try {
                    responseSink.accept(new VectorExtensionWorkerProtocol.Message(
                            "capability_result", trustedExtensionId, request.requestId, subscriptionPayload));
                    responseQueued = true;
                } catch (RuntimeException ignored) { }
                if (allowed && responseQueued) {
                    try {
                        worldSnapshotSubscriptionHandler.accept("subscribe".equals(operation));
                    } catch (RuntimeException ignored) { }
                }
                continue;
            }

            if ("inventory_snapshot_subscribe".equals(safeCapabilityName(request))) {
                String operation = request.payload.has("message")
                        && request.payload.get("message").isJsonPrimitive()
                        && request.payload.getAsJsonPrimitive("message").isString()
                        ? request.payload.get("message").getAsString() : "";
                boolean allowed = ("subscribe".equals(operation) || "unsubscribe".equals(operation))
                        && "installed".equals(VectorExtensionStore.getStatus(trustedExtensionId))
                        && VectorPermissionStore.isExtensionEnabled(trustedExtensionId)
                        && VectorPermissionStore.isExtensionPermissionEnabled(trustedExtensionId, "inventory_read")
                        && VectorExtensionStore.verifyPackageIntegrity(trustedExtensionId);
                JsonObject result = new JsonObject();
                result.addProperty("allowed", allowed);
                if (allowed) result.addProperty("capability", "inventory_snapshot_subscribe");
                else result.addProperty("error", "Требуются установленное и включённое расширение, разрешение inventory_read и корректный пакет.");
                boolean queued = false;
                try {
                    responseSink.accept(new VectorExtensionWorkerProtocol.Message(
                            "capability_result", trustedExtensionId, request.requestId, result));
                    queued = true;
                } catch (RuntimeException ignored) { }
                if (allowed && queued) {
                    try { inventorySnapshotSubscriptionHandler.accept("subscribe".equals(operation)); }
                    catch (RuntimeException ignored) { }
                }
                continue;
            }

            if ("position_snapshot_subscribe".equals(safeCapabilityName(request))) {
                String operation = request.payload.has("message")
                        && request.payload.get("message").isJsonPrimitive()
                        && request.payload.getAsJsonPrimitive("message").isString()
                        ? request.payload.get("message").getAsString() : "";
                boolean allowed = ("subscribe".equals(operation) || "unsubscribe".equals(operation))
                        && "installed".equals(VectorExtensionStore.getStatus(trustedExtensionId))
                        && VectorPermissionStore.isExtensionEnabled(trustedExtensionId)
                        && VectorPermissionStore.isExtensionPermissionEnabled(trustedExtensionId, "player_position_read")
                        && VectorExtensionStore.verifyPackageIntegrity(trustedExtensionId);
                JsonObject result = new JsonObject();
                result.addProperty("allowed", allowed);
                if (allowed) result.addProperty("capability", "position_snapshot_subscribe");
                else result.addProperty("error", "Требуются установленное и включённое расширение, разрешение player_position_read и корректный пакет.");
                boolean queued = false;
                try {
                    responseSink.accept(new VectorExtensionWorkerProtocol.Message(
                            "capability_result", trustedExtensionId, request.requestId, result));
                    queued = true;
                } catch (RuntimeException ignored) { }
                if (allowed && queued) {
                    try { positionSnapshotSubscriptionHandler.accept("subscribe".equals(operation)); }
                    catch (RuntimeException ignored) { }
                }
                continue;
            }

            VectorExtensionCapabilityBroker.Decision decision =
                    VectorExtensionCapabilityBroker.authorize(trustedExtensionId, request);
            boolean allowed = decision.allowed;
            String error = decision.reason;
            if (!allowed) {
                VectorExtensionManager.log(trustedExtensionId,
                        "Запрос возможности отклонён: " + safeCapabilityName(request)
                                + ". Причина: " + (error == null ? "неизвестная ошибка" : error));
            }

            if (allowed) {
                try {
                    if ("hud_notify".equals(decision.capability)) {
                        hudNotifier.accept(decision.message);
                    } else {
                        allowed = false;
                        error = "Возможность не поддерживается диспетчером.";
                    }
                } catch (RuntimeException exception) {
                    allowed = false;
                    error = "Не удалось выполнить разрешённое действие.";
                }
            }

            JsonObject payload = new JsonObject();
            payload.addProperty("allowed", allowed);
            if (allowed) payload.addProperty("capability", decision.capability);
            else payload.addProperty("error", error == null ? "Запрос отклонён." : error);

            VectorExtensionWorkerProtocol.Message response =
                    new VectorExtensionWorkerProtocol.Message(
                            "capability_result", trustedExtensionId, request.requestId, payload);
            try {
                responseSink.accept(response);
            } catch (RuntimeException ignored) {
                // A failed transport callback must not crash the Minecraft tick.
            }
        }
        return processed;
    }
}
