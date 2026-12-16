package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VectorPhoneHudTest {
    @Test
    void compactKeyLabelKeepsCommonBindingsReadable() {
        assertEquals("SPC", VectorPhoneHud.compactKey("Space"));
        assertEquals("L-SH", VectorPhoneHud.compactKey("Left Shift"));
        assertEquals("R-CT", VectorPhoneHud.compactKey("Right Control"));
        assertEquals("F12", VectorPhoneHud.compactKey("F12"));
        assertEquals("M2", VectorPhoneHud.compactKey("Mouse 2"));
        assertEquals("?", VectorPhoneHud.compactKey(null));
    }
}
