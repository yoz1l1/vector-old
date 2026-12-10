package dev.vector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Newline-delimited UTF-8 transport for the worker protocol.
 *
 * Reads are blocking and must run on a dedicated I/O thread, never the Minecraft
 * client tick. A frame is bounded before decoding and malformed UTF-8 is rejected.
 */
public final class VectorExtensionWorkerTransport {
    private VectorExtensionWorkerTransport() {}

    public static VectorExtensionWorkerProtocol.Message readMessage(
            InputStream input, String trustedExtensionId) throws IOException {
        byte[] frame = readFrame(input);
        String json;
        try {
            json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(frame)).toString();
        } catch (CharacterCodingException exception) {
            throw new IOException("Worker прислал некорректный UTF-8.", exception);
        }
        return VectorExtensionWorkerProtocol.decode(json, trustedExtensionId);
    }

    public static void writeMessage(OutputStream output,
                                    VectorExtensionWorkerProtocol.Message message) throws IOException {
        byte[] json = VectorExtensionWorkerProtocol.encode(message).getBytes(StandardCharsets.UTF_8);
        if (json.length == 0 || json.length > VectorExtensionWorkerProtocol.MAX_MESSAGE_BYTES) {
            throw new IOException("Размер IPC-сообщения вне допустимых границ.");
        }
        synchronized (output) {
            output.write(json);
            output.write('\n');
            output.flush();
        }
    }

    private static byte[] readFrame(InputStream input) throws IOException {
        if (input == null) throw new IOException("IPC input stream отсутствует.");
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        while (true) {
            int next = input.read();
            if (next == -1) {
                if (frame.size() == 0) throw new IOException("Worker IPC закрыт.");
                throw new IOException("Worker IPC завершился посреди сообщения.");
            }
            if (next == '\n') break;
            if (frame.size() >= VectorExtensionWorkerProtocol.MAX_MESSAGE_BYTES) {
                throw new IOException("Worker IPC frame превышает допустимый размер.");
            }
            frame.write(next);
        }
        byte[] bytes = frame.toByteArray();
        if (bytes.length > 0 && bytes[bytes.length - 1] == '\r') {
            return java.util.Arrays.copyOf(bytes, bytes.length - 1);
        }
        if (bytes.length == 0) throw new IOException("Worker прислал пустой IPC frame.");
        return bytes;
    }
}
