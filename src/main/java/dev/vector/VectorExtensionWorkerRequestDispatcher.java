package dev.vector;

import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Host-side dispatcher for messages received from one worker.
 *
 * The caller must invoke dispatchPending on the Minecraft client thread.
 * Every capability request is authorized at dispatch time; no grant is cached.
 * This class currently implements only the explicitly supported HUD notification
 * capability and never exposes Minecraft internals to the worker.
 */
public final class VectorExtensionWorkerRequestDispatcher {
    public static final int MAX_MESSAGES_PER_DISPATCH = 16;

    public enum DispatchResult {
        DISPATCHED, EMPTY, INVALID_MESSAGE, DENIED, CALLBACK_FAILED
    }

    private final String trustedExtensionId;
    private final VectorExtensionWorkerMessageQueue incoming;

    public VectorExtensionWorkerRequestDispatcher(String trustedExtensionId,
                                                   VectorExtensionWorkerMessageQueue incoming) {
        if (trustedExtensionId == null || !trustedExtensionId.matches("[a-z][a-z0-9_-]{2,47}")) {
            throw new IllegalArgumentException("Некорректный доверенный ID расширения.");
        }
        this.trustedExtensionId = trustedExtensionId;
        this.incoming = Objects.requireNonNull(incoming, "incoming");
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
