package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GameActionsCommandTest {
    @Test
    void resolvesPersonalPassportPhrasesToFixedServerCommand() {
        assertEquals("pass", GameActions.resolveServerMenuCommand("покажи мне мой паспорт"));
        assertEquals("pass", GameActions.resolveServerMenuCommand("паспорт"));
    }

    @Test
    void resolvesMedicalCardToTwoWordServerCommand() {
        assertEquals("med card", GameActions.resolveServerMenuCommand("покажи мою медицинскую карту"));
        assertEquals("med card", GameActions.resolveServerMenuCommand("/med card"));
    }
}
