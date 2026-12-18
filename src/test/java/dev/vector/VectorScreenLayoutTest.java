package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorScreenLayoutTest {
    @Test
    void maximumMenuScaleFitsThePanelAndOuterFrameAcrossCommonWindowSizes() {
        int[][] sizes = {
                {1920, 1080},
                {1280, 720},
                {854, 480},
                {640, 360},
                {480, 270},
                {320, 200},
                {160, 100}
        };

        for (int[] size : sizes) {
            int screenWidth = size[0];
            int screenHeight = size[1];
            float scale = VectorScreen.fitUiScale(1.20f, screenWidth, screenHeight);
            int panelWidth = Math.max(1, Math.min(760, screenWidth - 24));
            int panelHeight = Math.max(1, Math.min(440, screenHeight - 24));

            assertTrue(scale > 0f && scale <= 1.20f,
                    "invalid scale for " + screenWidth + "x" + screenHeight);
            assertTrue((panelWidth + 6f) * scale <= Math.max(1f, screenWidth - 24f) + 0.01f,
                    "panel frame exceeds width at " + screenWidth + "x" + screenHeight);
            assertTrue((panelHeight + 6f) * scale <= Math.max(1f, screenHeight - 24f) + 0.01f,
                    "panel frame exceeds height at " + screenWidth + "x" + screenHeight);
        }
    }

    @Test
    void requestedMenuScaleIsClampedBeforeFitting() {
        assertEquals(1.20f, VectorScreen.fitUiScale(5f, 1920, 1080), 0.0001f);
        assertTrue(VectorScreen.fitUiScale(Float.NaN, 1280, 720) <= 0.82f);
        assertTrue(VectorScreen.fitUiScale(0.1f, 1920, 1080) >= 0.55f);
    }

    @Test
    void maximumBoldTextScaleReducesMeasuredWidthBudgetToFitAvailableSpace() {
        float multiplier = VectorScreen.uiTextWidthMultiplier(1.35f, true);
        int available = 190;
        int budget = VectorScreen.textWidthBudget(available, 1.35f, true);

        assertEquals(1.35f * 1.08f * 1.12f, multiplier, 0.0001f);
        assertTrue(budget > 0);
        assertTrue(budget * multiplier <= available);
        assertTrue((budget + 1) * multiplier > available);
    }

    @Test
    void compactButtonsReduceTextScaleToFitTheirAvailableHeight() {
        float scale = VectorScreen.uiTextScaleForHeight(1.35f, 7);
        assertTrue(scale <= 7f / (9f * 1.12f));
        assertTrue(9f * scale * 1.12f <= 7f + 0.001f);
        assertEquals(1.35f, VectorScreen.uiTextScaleForHeight(1.35f, 24), 0.0001f);
    }

    @Test
    void textScaleAndWeightHaveFiniteSafeBounds() {
        assertEquals(1.0f, VectorScreen.normalizeUiTextScale(Float.NaN));
        assertEquals(0.80f, VectorScreen.normalizeUiTextScale(0.1f));
        assertEquals(1.35f, VectorScreen.normalizeUiTextScale(3.0f));
        assertTrue(VectorScreen.textWidthBudget(1, 1.35f, true) >= 1);
    }
}
