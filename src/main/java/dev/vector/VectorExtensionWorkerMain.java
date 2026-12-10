package dev.vector;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Minimal standalone worker bootstrap. It executes no extension-supplied code;
 * it only performs the versioned IPC handshake and heartbeat loop.
 */
public final class VectorExtensionWorkerMain {
    private VectorExtensionWorkerMain() {}

    public static void main(String[] args) {
        if (args.length != 1 || args[0] == null || !args[0].matches("[a-z][a-z0-9_-]{2,47}")) {
            System.exit(2);
            return;
        }
        String extensionId = args[0];
        try {
            JsonObject helloPayload = new JsonObject();
            helloPayload.addProperty("protocolVersion", VectorExtensionWorkerProtocol.PROTOCOL_VERSION);
            VectorExtensionWorkerTransport.writeMessage(System.out,
                    new VectorExtensionWorkerProtocol.Message("hello", extensionId, null, helloPayload));

            VectorExtensionWorkerProtocol.Message acknowledgement =
                    VectorExtensionWorkerTransport.readMessage(System.in, extensionId);
            if (!"hello_ack".equals(acknowledgement.type)
                    || !acknowledgement.payload.has("protocolVersion")
                    || !acknowledgement.payload.get("protocolVersion").isJsonPrimitive()
                    || acknowledgement.payload.get("protocolVersion").getAsInt()
                        != VectorExtensionWorkerProtocol.PROTOCOL_VERSION) {
                System.exit(3);
                return;
            }

            ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "VECTOR-worker-heartbeat");
                thread.setDaemon(true);
                return thread;
            });
            heartbeat.scheduleAtFixedRate(() -> {
                try {
                    VectorExtensionWorkerTransport.writeMessage(System.out,
                            new VectorExtensionWorkerProtocol.Message(
                                    "heartbeat", extensionId, null, new JsonObject()));
                } catch (IOException exception) {
                    heartbeat.shutdownNow();
                }
            }, 5, 5, TimeUnit.SECONDS);

            try {
                while (true) {
                    VectorExtensionWorkerProtocol.Message message =
                            VectorExtensionWorkerTransport.readMessage(System.in, extensionId);
                    if ("shutdown".equals(message.type)) break;
                    if (!"capability_result".equals(message.type)) {
                        throw new IOException("Host прислал неподдерживаемый тип IPC-сообщения.");
                    }
                }
            } finally {
                heartbeat.shutdownNow();
            }
        } catch (IOException | RuntimeException exception) {
            System.err.println("[VECTOR worker] " + exception.getClass().getSimpleName()
                    + ": " + (exception.getMessage() == null ? "IPC error" : exception.getMessage()));
            System.exit(4);
        }
    }
}
