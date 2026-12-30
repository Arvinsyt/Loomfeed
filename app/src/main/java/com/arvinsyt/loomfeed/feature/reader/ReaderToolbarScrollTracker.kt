package com.arvinsyt.loomfeed.feature.reader

/**
 * Pure scroll-delta & boundary state machine for the reader's immersive 4-button
 * HorizontalFloatingToolbar:
 * - Hides when scrolling down beyond [hideThresholdPx] (46.dp).
 * - Reveals when scrolling up at least [revealThresholdPx] (24.dp), tapping blank body area,
 *   reaching top or end of the article, or when TalkBack touch exploration is active.
 */
internal class ReaderToolbarScrollTracker(
    private val hideThresholdPx: Float,
    private val revealThresholdPx: Float,
) {
    var isVisible: Boolean = true
        private set

    private var downwardAccumulatorPx: Float = 0f
    private var upwardAccumulatorPx: Float = 0f

    fun onVerticalScrollDelta(
        contentDeltaDownPx: Float,
        atTop: Boolean,
        atEnd: Boolean,
        talkBackEnabled: Boolean,
    ): Boolean {
        if (talkBackEnabled || atTop || atEnd) {
            revealAndReset()
            return isVisible
        }
        if (contentDeltaDownPx > 0f) {
            upwardAccumulatorPx = 0f
            downwardAccumulatorPx += contentDeltaDownPx
            if (downwardAccumulatorPx > hideThresholdPx) {
                isVisible = false
                downwardAccumulatorPx = 0f
            }
        } else if (contentDeltaDownPx < 0f) {
            downwardAccumulatorPx = 0f
            upwardAccumulatorPx += -contentDeltaDownPx
            if (upwardAccumulatorPx >= revealThresholdPx) {
                isVisible = true
                upwardAccumulatorPx = 0f
            }
        }
        return isVisible
    }

    fun onBoundaryChanged(
        atTop: Boolean,
        atEnd: Boolean,
        talkBackEnabled: Boolean,
    ): Boolean {
        if (talkBackEnabled || atTop || atEnd) {
            revealAndReset()
        }
        return isVisible
    }

    fun onTapBlankArea(): Boolean {
        revealAndReset()
        return isVisible
    }

    fun resetForArticle(): Boolean {
        revealAndReset()
        return isVisible
    }

    private fun revealAndReset() {
        isVisible = true
        downwardAccumulatorPx = 0f
        upwardAccumulatorPx = 0f
    }
}
