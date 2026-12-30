package com.arvinsyt.loomfeed.feature.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderToolbarScrollTrackerTest {

    @Test
    fun scrollingDownPast46dpHidesToolbarAndUp24dpRevealsIt() {
        // 1dp = 2px -> hide > 92px, reveal >= 48px
        val tracker = ReaderToolbarScrollTracker(
            hideThresholdPx = 92f,
            revealThresholdPx = 48f,
        )
        assertTrue(tracker.isVisible)

        // Exactly 46dp (92px) does NOT hide yet ("超 46.dp")
        assertTrue(tracker.onVerticalScrollDelta(contentDeltaDownPx = 92f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertTrue(tracker.isVisible)

        // Any further downward scroll past 46dp hides
        assertFalse(tracker.onVerticalScrollDelta(contentDeltaDownPx = 1f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertFalse(tracker.isVisible)

        // Scrolling up 20dp (40px < 48px) keeps it hidden
        assertFalse(tracker.onVerticalScrollDelta(contentDeltaDownPx = -40f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertFalse(tracker.isVisible)

        // Additional 4dp up (total 48px == 24dp) reveals it
        assertTrue(tracker.onVerticalScrollDelta(contentDeltaDownPx = -8f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertTrue(tracker.isVisible)
    }

    @Test
    fun directionReversalResetsAccumulators() {
        val tracker = ReaderToolbarScrollTracker(hideThresholdPx = 92f, revealThresholdPx = 48f)

        // Down 80px (below 92px)
        assertTrue(tracker.onVerticalScrollDelta(80f, atTop = false, atEnd = false, talkBackEnabled = false))
        // Slight upward jitter 10px resets downward accumulator
        assertTrue(tracker.onVerticalScrollDelta(-10f, atTop = false, atEnd = false, talkBackEnabled = false))
        // Another down 80px should still not exceed 92px from reset
        assertTrue(tracker.onVerticalScrollDelta(80f, atTop = false, atEnd = false, talkBackEnabled = false))
        // 15px more -> total 95px > 92px -> hides
        assertFalse(tracker.onVerticalScrollDelta(15f, atTop = false, atEnd = false, talkBackEnabled = false))
    }

    @Test
    fun tapBlankAreaTopOrEndBoundaryAndTalkBackAlwaysRevealToolbar() {
        val tracker = ReaderToolbarScrollTracker(hideThresholdPx = 92f, revealThresholdPx = 48f)

        // Hide first
        assertFalse(tracker.onVerticalScrollDelta(100f, atTop = false, atEnd = false, talkBackEnabled = false))

        // Tap blank area reveals
        assertTrue(tracker.onTapBlankArea())
        assertTrue(tracker.isVisible)

        // Hide again -> reaching top reveals
        assertFalse(tracker.onVerticalScrollDelta(100f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertTrue(tracker.onBoundaryChanged(atTop = true, atEnd = false, talkBackEnabled = false))
        assertTrue(tracker.isVisible)

        // Hide again -> reaching article end reveals
        assertFalse(tracker.onVerticalScrollDelta(100f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertTrue(tracker.onBoundaryChanged(atTop = false, atEnd = true, talkBackEnabled = false))
        assertTrue(tracker.isVisible)

        // TalkBack disables auto-hide even when scrolling down past threshold
        assertTrue(tracker.onVerticalScrollDelta(200f, atTop = false, atEnd = false, talkBackEnabled = true))
        assertTrue(tracker.isVisible)

        // Switching articles resets to visible
        assertFalse(tracker.onVerticalScrollDelta(120f, atTop = false, atEnd = false, talkBackEnabled = false))
        assertTrue(tracker.resetForArticle())
        assertTrue(tracker.isVisible)
    }
}
