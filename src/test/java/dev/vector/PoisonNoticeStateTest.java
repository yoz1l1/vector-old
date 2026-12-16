package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PoisonNoticeStateTest {
    @Test
    void startsOnPoisonAndCountsFiveMinutesFromTheLastPoisonDamage() {
        PoisonNoticeState state = new PoisonNoticeState();

        state.tick(true, 1_000L);
        assertTrue(state.isVisible(1_000L));
        assertEquals(PoisonNoticeState.CLEAR_AFTER_NANOS, state.remainingNanos(1_000L));

        long firstDamage = 30_000_000_000L;
        state.recordPoisonDamage(firstDamage);
        assertTrue(state.isVisible(firstDamage));

        long justBeforeTimeout = firstDamage + PoisonNoticeState.CLEAR_AFTER_NANOS - 1L;
        state.tick(true, justBeforeTimeout);
        assertTrue(state.isVisible(justBeforeTimeout));

        long timeout = firstDamage + PoisonNoticeState.CLEAR_AFTER_NANOS;
        state.tick(true, timeout);
        assertFalse(state.isVisible(timeout));
    }

    @Test
    void endingTheEffectDoesNotImmediatelyRemoveTheReminder() {
        PoisonNoticeState state = new PoisonNoticeState();
        state.tick(true, 0L);
        state.recordPoisonDamage(10_000_000_000L);

        state.tick(false, 20_000_000_000L);
        assertTrue(state.isVisible(20_000_000_000L));

        long timeout = 10_000_000_000L + PoisonNoticeState.CLEAR_AFTER_NANOS;
        state.tick(false, timeout);
        assertFalse(state.isVisible(timeout));
    }

    @Test
    void manuallyDismissedNoticeStaysHiddenUntilANewPoisonEpisode() {
        PoisonNoticeState state = new PoisonNoticeState();
        state.tick(true, 0L);
        assertTrue(state.isVisible(0L));

        state.dismiss();
        assertFalse(state.isVisible(1L));

        state.recordPoisonDamage(2L);
        assertFalse(state.isVisible(2L));

        state.tick(false, 3L);
        state.tick(true, 4L);
        assertTrue(state.isVisible(4L));
    }

    @Test
    void aNewPoisonDamageAfterAutomaticTimeoutShowsTheReminderAgain() {
        PoisonNoticeState state = new PoisonNoticeState();
        state.tick(true, 0L);

        long timeout = PoisonNoticeState.CLEAR_AFTER_NANOS;
        state.tick(true, timeout);
        assertFalse(state.isVisible(timeout));

        state.recordPoisonDamage(timeout + 1L);
        assertTrue(state.isVisible(timeout + 1L));
    }

    @Test
    void resetClearsAllEpisodeAndDismissalState() {
        PoisonNoticeState state = new PoisonNoticeState();
        state.tick(true, 0L);
        state.dismiss();
        state.reset();

        assertFalse(state.isVisible(1L));
        state.tick(true, 2L);
        assertTrue(state.isVisible(2L));
    }
}
