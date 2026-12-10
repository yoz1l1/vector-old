package dev.vector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded host-side queue for future worker IPC.
 *
 * It deliberately rejects overflow instead of silently dropping or blocking the
 * Minecraft client thread. Messages expire before dispatch so stale requests
 * cannot accumulate while the host is busy.
 */
public final class VectorExtensionWorkerMessageQueue {
    public static final int MAX_MESSAGES = 128;
    public static final int MAX_QUEUED_BYTES = 256 * 1024;
    public static final long MAX_MESSAGE_AGE_NANOS = 30_000_000_000L;

    public enum OfferResult { ACCEPTED, CLOSED, FULL, EXPIRED_OR_INVALID }

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    // Per-worker replay guard for capability request IDs, retained for the same
    // window in which an IPC message can remain valid.
    private final Map<String, Long> seenCapabilityRequestIds = new LinkedHashMap<>();
    private int queuedBytes;
    private long lastOfferNanos = Long.MIN_VALUE;
    private boolean closed;

    public synchronized OfferResult offer(VectorExtensionWorkerProtocol.Message message,
                                           long nowNanos) {
        if (closed) return OfferResult.CLOSED;
        if (lastOfferNanos != Long.MIN_VALUE && nowNanos < lastOfferNanos) {
            return OfferResult.EXPIRED_OR_INVALID;
        }
        pruneExpired(nowNanos);
        pruneSeenRequestIds(nowNanos);
        if (message != null && "capability_request".equals(message.type)) {
            if (message.requestId == null || seenCapabilityRequestIds.containsKey(message.requestId)) {
                return OfferResult.EXPIRED_OR_INVALID;
            }
            if (seenCapabilityRequestIds.size() >= MAX_MESSAGES * 4) return OfferResult.FULL;
        }
        final int messageBytes;
        try {
            messageBytes = VectorExtensionWorkerProtocol.encode(message)
                    .getBytes(StandardCharsets.UTF_8).length;
        } catch (IOException | RuntimeException exception) {
            return OfferResult.EXPIRED_OR_INVALID;
        }
        if (messageBytes > MAX_QUEUED_BYTES) return OfferResult.FULL;
        if (entries.size() >= MAX_MESSAGES || queuedBytes + messageBytes > MAX_QUEUED_BYTES) {
            return OfferResult.FULL;
        }
        entries.addLast(new Entry(message, nowNanos, messageBytes));
        queuedBytes += messageBytes;
        if ("capability_request".equals(message.type)) {
            seenCapabilityRequestIds.put(message.requestId, nowNanos);
        }
        lastOfferNanos = nowNanos;
        return OfferResult.ACCEPTED;
    }

    /**
     * Queues the newest event of a given event name, replacing any older event
     * still waiting for delivery. This prevents telemetry from starving control
     * messages when a worker is slow or temporarily blocked.
     */
    public synchronized OfferResult offerLatestEvent(VectorExtensionWorkerProtocol.Message message,
                                                       long nowNanos) {
        if (message == null || !"event".equals(message.type) || message.payload == null
                || !message.payload.has("event") || !message.payload.get("event").isJsonPrimitive()
                || !message.payload.getAsJsonPrimitive("event").isString()) {
            return OfferResult.EXPIRED_OR_INVALID;
        }
        String eventName = message.payload.get("event").getAsString();
        if (eventName.isBlank() || eventName.length() > 64) return OfferResult.EXPIRED_OR_INVALID;
        if (closed) return OfferResult.CLOSED;
        if (lastOfferNanos != Long.MIN_VALUE && nowNanos < lastOfferNanos) {
            return OfferResult.EXPIRED_OR_INVALID;
        }
        pruneExpired(nowNanos);
        var iterator = entries.iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            VectorExtensionWorkerProtocol.Message queued = entry.message;
            if ("event".equals(queued.type) && queued.payload != null
                    && queued.payload.has("event") && queued.payload.get("event").isJsonPrimitive()
                    && queued.payload.get("event").getAsString().equals(eventName)) {
                queuedBytes -= entry.bytes;
                iterator.remove();
            }
        }
        return offer(message, nowNanos);
    }

    public synchronized VectorExtensionWorkerProtocol.Message poll(long nowNanos) {
        pruneExpired(nowNanos);
        Entry entry = entries.pollFirst();
        if (entry == null) return null;
        queuedBytes -= entry.bytes;
        return entry.message;
    }

    public synchronized int size(long nowNanos) {
        pruneExpired(nowNanos);
        return entries.size();
    }

    public synchronized int queuedBytes(long nowNanos) {
        pruneExpired(nowNanos);
        return queuedBytes;
    }

    public synchronized void close() {
        closed = true;
        entries.clear();
        seenCapabilityRequestIds.clear();
        queuedBytes = 0;
        lastOfferNanos = Long.MIN_VALUE;
    }

    private void pruneSeenRequestIds(long nowNanos) {
        var iterator = seenCapabilityRequestIds.entrySet().iterator();
        while (iterator.hasNext()) {
            long acceptedAt = iterator.next().getValue();
            if (nowNanos < acceptedAt || nowNanos - acceptedAt >= MAX_MESSAGE_AGE_NANOS) {
                iterator.remove();
            }
        }
    }

    private void pruneExpired(long nowNanos) {
        while (!entries.isEmpty()) {
            Entry first = entries.peekFirst();
            if (nowNanos < first.enqueuedAtNanos
                    || nowNanos - first.enqueuedAtNanos < MAX_MESSAGE_AGE_NANOS) {
                break;
            }
            entries.removeFirst();
            queuedBytes -= first.bytes;
        }
    }

    private static final class Entry {
        private final VectorExtensionWorkerProtocol.Message message;
        private final long enqueuedAtNanos;
        private final int bytes;

        private Entry(VectorExtensionWorkerProtocol.Message message, long enqueuedAtNanos,
                      int bytes) {
            this.message = message;
            this.enqueuedAtNanos = enqueuedAtNanos;
            this.bytes = bytes;
        }
    }
}
