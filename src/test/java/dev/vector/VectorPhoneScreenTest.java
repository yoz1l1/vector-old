package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorPhoneScreenTest {
    @Test
    void phoneScaleFitsBothScreenAxes() {
        float landscape = VectorPhoneScreen.fitScale(1.15f, 854, 480);
        assertTrue(360f * landscape <= 854f - 16f);
        assertTrue(640f * landscape <= 480f - 16f);
        assertEquals(0.725f, landscape, 0.0001f);

        float narrow = VectorPhoneScreen.fitScale(1.15f, 320, 900);
        assertTrue(360f * narrow <= 320f - 16f);
        assertTrue(640f * narrow <= 900f - 16f);
    }

    @Test
    void phoneScaleHonorsConfiguredRangeAndTinyWindowBounds() {
        assertEquals(0.65f, VectorPhoneScreen.fitScale(0.1f, 1920, 1080), 0.0001f);
        assertEquals(1.15f, VectorPhoneScreen.fitScale(2.0f, 1920, 1080), 0.0001f);

        float tiny = VectorPhoneScreen.fitScale(1.0f, 16, 16);
        assertTrue(tiny > 0f);
        assertTrue(360f * tiny <= 16f);
        assertTrue(640f * tiny <= 16f);
    }
}
