package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GameAgentCapabilitiesTest {
    @Test
    void gameAgentDoesNotExposePlayerListOrMovementBindings() {
        assertFalse(GameAgent.isAllowedGameBinding("key.playerlist"));
        assertFalse(GameAgent.isAllowedGameBinding("key.forward"));
        assertFalse(GameAgent.isAllowedGameBinding("key.back"));
        assertFalse(GameAgent.isAllowedGameBinding("key.left"));
        assertFalse(GameAgent.isAllowedGameBinding("key.right"));
        assertFalse(GameAgent.isAllowedGameBinding("key.jump"));
        assertFalse(GameAgent.isAllowedGameBinding("key.sprint"));
        assertFalse(GameAgent.isAllowedGameBinding("key.attack"));
        assertFalse(GameAgent.isAllowedGameBinding("key.use"));
        assertFalse(GameAgent.isAllowedGameBinding(null));
    }

    @Test
    void gameAgentKeepsOrdinaryLocalSettingsBindings() {
        assertTrue(GameAgent.isAllowedGameBinding("key.inventory"));
        assertTrue(GameAgent.isAllowedGameBinding("key.togglePerspective"));
        assertTrue(GameAgent.isAllowedGameBinding("key.fullscreen"));
        assertTrue(GameAgent.isAllowedGameBinding("key.hotbar.1"));
        assertTrue(GameAgent.isAllowedGameBinding("key.hotbar.9"));
        assertFalse(GameAgent.isAllowedGameBinding("key.playerlist"));
    }
}
