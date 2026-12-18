package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorPhoneScreenTest {
    @Test
    void latestMessagesAreLaidOutAtBottomBeforeOlderHistoryLoads() {
        int viewportBottom = 518;
        int latestHeight = 84;
        int latestTop = viewportBottom - 9 - latestHeight;

        assertEquals(425, latestTop);
        assertEquals(0, VectorPhoneScreen.scrollMaximum(212, latestTop));
        assertEquals(712, VectorPhoneScreen.scrollMaximum(212, -500));
    }

    @Test
    void displayTextDoesNotTruncateLongRetainedMessages() {
        String longReply = "VECTOR ответ. ".repeat(300);
        assertTrue(longReply.length() > 1600);
        assertEquals(longReply, VectorPhoneScreen.textForDisplay(longReply));
        assertEquals("", VectorPhoneScreen.textForDisplay(null));
    }

    @Test
    void bubblesTallerThanViewportRemainVisibleThroughTheirIntersectingPortions() {
        int viewportTop = 212;
        int viewportBottom = 518;
        int bubbleTop = 100;
        int bubbleHeight = 900;

        assertTrue(VectorPhoneScreen.intersectsViewport(
                bubbleTop, bubbleHeight, viewportTop, viewportBottom));
        assertTrue(VectorPhoneScreen.intersectsViewport(
                viewportTop - 1, 40, viewportTop, viewportBottom));
        assertTrue(VectorPhoneScreen.intersectsViewport(
                viewportBottom - 1, 40, viewportTop, viewportBottom));
        assertFalse(VectorPhoneScreen.intersectsViewport(
                viewportTop - 50, 49, viewportTop, viewportBottom));
        assertFalse(VectorPhoneScreen.intersectsViewport(
                viewportBottom, 20, viewportTop, viewportBottom));
    }

    @Test
    void textLinesAreDrawnOnlyWhenFullyInsideTheConversationViewport() {
        int viewportTop = 212;
        int viewportBottom = 518;

        assertFalse(VectorPhoneScreen.isTextLineVisible(205, 12, viewportTop, viewportBottom));
        assertTrue(VectorPhoneScreen.isTextLineVisible(212, 12, viewportTop, viewportBottom));
        assertTrue(VectorPhoneScreen.isTextLineVisible(500, 12, viewportTop, viewportBottom));
        assertFalse(VectorPhoneScreen.isTextLineVisible(510, 12, viewportTop, viewportBottom));
    }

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
    void compactPhoneUsesSmallerScaleAndStillFitsTheViewport() {
        float requested = 0.88f;
        float scale = VectorPhoneScreen.displayedScale(requested, 1280, 720);
        assertTrue(scale < requested);
        assertTrue(360f * scale <= 1280f - 16f);
        assertTrue(640f * scale <= (720f - 16f) * 0.82f);

        float narrow = VectorPhoneScreen.displayedScale(1.15f, 320, 900);
        assertTrue(360f * narrow <= 320f - 16f);
        assertTrue(640f * narrow <= (900f - 16f) * 0.82f);
    }

    @Test
    void minimumConfiguredPhoneScaleKeepsTextLargerThanThePreviousCompactScale() {
        float compact = VectorPhoneScreen.displayedScale(0.65f, 1280, 720);
        assertEquals(0.48f, compact, 0.0001f);
        assertTrue(360f * compact <= 1280f - 16f);
        assertTrue(640f * compact <= (720f - 16f) * 0.82f);

        assertEquals(130_000L, VectorPhoneScreen.phoneRequestTimeoutMillis(false));
        assertEquals(660_000L, VectorPhoneScreen.phoneRequestTimeoutMillis(true));
    }

    @Test
    void defaultDisplayScaleMakesTheHandsetMoreCompact() {
        float scale = VectorPhoneScreen.displayedScale(0.88f, 1280, 720);
        assertEquals(0.5808f, scale, 0.0001f);
        assertTrue(scale < 0.6336f);
    }

    @Test
    void phoneIsDockedToTheBottomAndRightWithAnEightPixelInset() {
        assertEquals(360, VectorPhoneScreen.bottomDockY(480, 120));
        assertEquals(636, VectorPhoneScreen.bottomDockY(720, 84));
        assertEquals(520, VectorPhoneScreen.rightDockX(900, 368));
        assertEquals(12, VectorPhoneScreen.rightDockX(400, 376));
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

    @Test
    void historyPickerShowsSevenRowsAndScrollsAcrossTwentyConversations() {
        assertEquals(13, VectorPhoneScreen.historyScrollMaximum(20));
        assertEquals(0, VectorPhoneScreen.historyIndexAt(198, 0, 20));
        assertEquals(1, VectorPhoneScreen.historyIndexAt(240, 0, 20));
        assertEquals(8, VectorPhoneScreen.historyIndexAt(198, 8, 20));
        assertEquals(-1, VectorPhoneScreen.historyIndexAt(196, 0, 20));
        assertEquals(-1, VectorPhoneScreen.historyIndexAt(237, 0, 20));
        assertEquals(-1, VectorPhoneScreen.historyIndexAt(198 + 7 * 42, 0, 20));
        assertEquals(-1, VectorPhoneScreen.historyIndexAt(198, 0, 0));
    }
}
