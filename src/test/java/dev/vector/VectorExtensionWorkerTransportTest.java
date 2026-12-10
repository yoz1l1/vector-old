package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionWorkerTransportTest {
    @Test
    void roundTripsOneLineDelimitedMessage() throws Exception {
        JsonObject payload = new JsonObject();
        payload.addProperty("status", "ready");
        var message = new VectorExtensionWorkerProtocol.Message("heartbeat", "worker_test", null, payload);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        VectorExtensionWorkerTransport.writeMessage(output, message);

        var decoded = VectorExtensionWorkerTransport.readMessage(
                new ByteArrayInputStream(output.toByteArray()), "worker_test");
        assertEquals("heartbeat", decoded.type);
        assertEquals("ready", decoded.payload.get("status").getAsString());
    }

    @Test
    void readsOnlyOneFrameAndAllowsFollowingMessages() throws Exception {
        String one = VectorExtensionWorkerProtocol.encode(
                new VectorExtensionWorkerProtocol.Message("heartbeat", "worker_test", null, new JsonObject()));
        String two = VectorExtensionWorkerProtocol.encode(
                new VectorExtensionWorkerProtocol.Message("shutdown", "worker_test", null, new JsonObject()));
        ByteArrayInputStream input = new ByteArrayInputStream((one + "\n" + two + "\n")
                .getBytes(StandardCharsets.UTF_8));
        assertEquals("heartbeat", VectorExtensionWorkerTransport.readMessage(input, "worker_test").type);
        assertEquals("shutdown", VectorExtensionWorkerTransport.readMessage(input, "worker_test").type);
    }

    @Test
    void rejectsOversizedAndTruncatedFrames() {
        String oversized = "x".repeat(VectorExtensionWorkerProtocol.MAX_MESSAGE_BYTES + 1) + "\n";
        assertThrows(IOException.class, () -> VectorExtensionWorkerTransport.readMessage(
                new ByteArrayInputStream(oversized.getBytes(StandardCharsets.UTF_8)), "worker_test"));
        assertThrows(IOException.class, () -> VectorExtensionWorkerTransport.readMessage(
                new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)), "worker_test"));
    }

    @Test
    void rejectsMalformedUtf8AndEmptyFrames() {
        assertThrows(IOException.class, () -> VectorExtensionWorkerTransport.readMessage(
                new ByteArrayInputStream(new byte[]{(byte) 0xC3, 0x28, '\n'}), "worker_test"));
        assertThrows(IOException.class, () -> VectorExtensionWorkerTransport.readMessage(
                new ByteArrayInputStream(new byte[]{'\n'}), "worker_test"));
    }
}
