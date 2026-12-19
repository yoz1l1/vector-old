package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameAgentDropConfirmationTest {
    @Test
    void recognizesExplicitPositiveAndNegativeDropReplies() {
        assertTrue(GameAgent.isDropConfirmationReply("да"));
        assertTrue(GameAgent.isDropConfirmationReply("подтверждаю"));
        assertTrue(GameAgent.isDropConfirmationReply("нет"));
        assertTrue(GameAgent.isDropConfirmationReply("не надо"));
    }

    @Test
    void doesNotTreatAnUnrelatedMessageAsDropConfirmation() {
        assertFalse(GameAgent.isDropConfirmationReply("как дела?"));
        assertFalse(GameAgent.isDropConfirmationReply("помнишь мою просьбу?"));
    }
}
