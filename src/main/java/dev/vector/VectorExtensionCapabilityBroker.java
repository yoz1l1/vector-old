package dev.vector;

import com.google.gson.JsonObject;

import java.util.Set;

/**
 * Host-side authorization gate for extension worker capability requests.
 *
 * This class does not execute game actions. It validates every request against
 * the persistent registry and permission store and returns a normalized decision.
 * The host dispatcher then performs the narrowly supported effect on the Minecraft
 * client thread; no Minecraft internals are exposed to the worker.
 */
public final class VectorExtensionCapabilityBroker {
    private static final Set<String> REQUEST_FIELDS = Set.of("capability", "message");
    private static final int MAX_NOTIFICATION_LENGTH = 120;

    private VectorExtensionCapabilityBroker() {}

    public static Decision authorize(String trustedExtensionId,
                                     VectorExtensionWorkerProtocol.Message request) {
        if (trustedExtensionId == null || request == null
                || !"capability_request".equals(request.type)
                || !trustedExtensionId.equals(request.extensionId)
                || !VectorExtensionStore.isRegistered(trustedExtensionId)) {
            return Decision.denied("Недоверенный worker или неизвестное расширение.");
        }
        if (!"installed".equals(VectorExtensionStore.getStatus(trustedExtensionId))
                || !VectorPermissionStore.isExtensionEnabled(trustedExtensionId)) {
            return Decision.denied("Расширение не установлено или отключено.");
        }
        if (!VectorExtensionStore.verifyPackageIntegrity(trustedExtensionId)) {
            return Decision.denied("Целостность пакета расширения нарушена.");
        }
        if (request.payload == null || !request.payload.keySet().equals(REQUEST_FIELDS)
                || !request.payload.has("capability") || !request.payload.get("capability").isJsonPrimitive()
                || !request.payload.getAsJsonPrimitive("capability").isString()
                || !request.payload.has("message") || !request.payload.get("message").isJsonPrimitive()
                || !request.payload.getAsJsonPrimitive("message").isString()) {
            return Decision.denied("Некорректная структура запроса возможности.");
        }

        String capability = request.payload.get("capability").getAsString();
        if (!"hud_notify".equals(capability)) {
            return Decision.denied("Эта возможность не поддерживается worker-протоколом.");
        }
        if (!VectorPermissionStore.isExtensionPermissionEnabled(trustedExtensionId, capability)) {
            return Decision.denied("Пользователь не выдал расширению разрешение hud_notify.");
        }

        String message = request.payload.get("message").getAsString()
                .replaceAll("[\\p{Cntrl}]", " ").trim();
        if (message.isBlank() || message.length() > MAX_NOTIFICATION_LENGTH) {
            return Decision.denied("Текст уведомления пуст или превышает 120 символов.");
        }
        return Decision.allowed(capability, message);
    }

    public static final class Decision {
        public final boolean allowed;
        public final String reason;
        public final String capability;
        public final String message;

        private Decision(boolean allowed, String reason, String capability, String message) {
            this.allowed = allowed;
            this.reason = reason;
            this.capability = capability;
            this.message = message;
        }

        private static Decision denied(String reason) {
            return new Decision(false, reason, null, null);
        }

        private static Decision allowed(String capability, String message) {
            return new Decision(true, null, capability, message);
        }
    }
}
