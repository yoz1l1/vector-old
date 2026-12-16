package dev.vector;

/** Small state machine for the poison reminder; times are monotonic nanoseconds. */
final class PoisonNoticeState {
    static final long CLEAR_AFTER_NANOS = 5L * 60L * 1_000_000_000L;

    private boolean previousPoisonActive;
    private boolean visible;
    private boolean dismissed;
    private long lastPoisonDamageNanos;

    void tick(boolean poisonActive, long nowNanos) {
        if (poisonActive && !previousPoisonActive) {
            dismissed = false;
            visible = true;
            lastPoisonDamageNanos = nowNanos;
        }
        previousPoisonActive = poisonActive;
        expireIfQuiet(nowNanos);
    }

    void recordPoisonDamage(long nowNanos) {
        lastPoisonDamageNanos = nowNanos;
        if (!dismissed) visible = true;
    }

    void dismiss() {
        if (visible) {
            visible = false;
            dismissed = true;
        }
    }

    boolean isVisible(long nowNanos) {
        expireIfQuiet(nowNanos);
        return visible;
    }

    long remainingNanos(long nowNanos) {
        if (!visible) return 0L;
        long elapsed = nowNanos - lastPoisonDamageNanos;
        if (elapsed <= 0L) return CLEAR_AFTER_NANOS;
        return Math.max(0L, CLEAR_AFTER_NANOS - elapsed);
    }

    void reset() {
        previousPoisonActive = false;
        visible = false;
        dismissed = false;
        lastPoisonDamageNanos = 0L;
    }

    private void expireIfQuiet(long nowNanos) {
        if (visible && nowNanos - lastPoisonDamageNanos >= CLEAR_AFTER_NANOS) {
            visible = false;
        }
    }
}
