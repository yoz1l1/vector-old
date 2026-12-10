package dev.vector;

/**
 * Host-owned lifecycle state machine for a future isolated extension worker.
 *
 * This class does not launch a process. It makes illegal lifecycle transitions
 * explicit so a process supervisor can be added without trusting worker state.
 */
public final class VectorExtensionWorkerSession {
    public enum State {
        STARTING, HANDSHAKING, READY, STOPPING, STOPPED, FAILED
    }

    public static final long DEFAULT_HANDSHAKE_TIMEOUT_NANOS = 10_000_000_000L;
    public static final long DEFAULT_HEARTBEAT_TIMEOUT_NANOS = 15_000_000_000L;

    private final String extensionId;
    private long processStartedAtNanos;
    private final long handshakeTimeoutNanos;
    private final long heartbeatTimeoutNanos;
    private State state = State.STARTING;
    private long lastHeartbeatNanos;
    private String failureReason;

    public VectorExtensionWorkerSession(String extensionId, long nowNanos) {
        this(extensionId, nowNanos, DEFAULT_HANDSHAKE_TIMEOUT_NANOS,
                DEFAULT_HEARTBEAT_TIMEOUT_NANOS);
    }

    public VectorExtensionWorkerSession(String extensionId, long nowNanos,
                                        long handshakeTimeoutNanos, long heartbeatTimeoutNanos) {
        if (extensionId == null || !extensionId.matches("[a-z][a-z0-9_-]{2,47}")) {
            throw new IllegalArgumentException("Некорректный ID расширения.");
        }
        if (handshakeTimeoutNanos <= 0 || heartbeatTimeoutNanos <= 0) {
            throw new IllegalArgumentException("Тайм-ауты должны быть положительными.");
        }
        this.extensionId = extensionId;
        this.processStartedAtNanos = Long.MIN_VALUE;
        this.handshakeTimeoutNanos = handshakeTimeoutNanos;
        this.heartbeatTimeoutNanos = heartbeatTimeoutNanos;
    }

    public synchronized boolean processStarted(long nowNanos) {
        if (state != State.STARTING) return false;
        state = State.HANDSHAKING;
        processStartedAtNanos = nowNanos;
        lastHeartbeatNanos = nowNanos;
        return true;
    }

    public synchronized boolean acceptHandshake(String trustedExtensionId,
                                                int protocolVersion, long nowNanos) {
        if (state != State.HANDSHAKING || !extensionId.equals(trustedExtensionId)
                || protocolVersion != VectorExtensionWorkerProtocol.PROTOCOL_VERSION
                || nowNanos < processStartedAtNanos
                || nowNanos - processStartedAtNanos >= handshakeTimeoutNanos) {
            failInternal("Worker не прошёл проверку рукопожатия.");
            return false;
        }
        state = State.READY;
        lastHeartbeatNanos = nowNanos;
        return true;
    }

    public synchronized boolean heartbeat(String trustedExtensionId, long nowNanos) {
        if (state != State.READY || !extensionId.equals(trustedExtensionId)
                || nowNanos < lastHeartbeatNanos) {
            return false;
        }
        lastHeartbeatNanos = nowNanos;
        return true;
    }

    public synchronized boolean checkTimeouts(long nowNanos) {
        if (state == State.HANDSHAKING && nowNanos >= processStartedAtNanos
                && nowNanos - processStartedAtNanos >= handshakeTimeoutNanos) {
            failInternal("Истёк тайм-аут рукопожатия worker.");
            return true;
        }
        if (state == State.READY && nowNanos >= lastHeartbeatNanos
                && nowNanos - lastHeartbeatNanos >= heartbeatTimeoutNanos) {
            failInternal("Worker перестал отвечать: истёк тайм-аут heartbeat.");
            return true;
        }
        return false;
    }

    public synchronized boolean requestStop() {
        if (state != State.READY && state != State.HANDSHAKING && state != State.STARTING) {
            return false;
        }
        state = State.STOPPING;
        return true;
    }

    public synchronized boolean processExited(int exitCode) {
        if (state == State.STOPPING && exitCode == 0) {
            state = State.STOPPED;
            return true;
        }
        if (state == State.STOPPED || state == State.FAILED) return false;
        failInternal("Worker завершился аварийно (код " + exitCode + ").");
        return true;
    }

    public synchronized void fail(String reason) {
        if (state == State.STOPPED || state == State.FAILED) return;
        failInternal(reason == null || reason.isBlank() ? "Ошибка worker." : reason);
    }

    private void failInternal(String reason) {
        state = State.FAILED;
        failureReason = reason;
    }

    public String getExtensionId() { return extensionId; }
    public synchronized State getState() { return state; }
    public synchronized String getFailureReason() { return failureReason; }
}
