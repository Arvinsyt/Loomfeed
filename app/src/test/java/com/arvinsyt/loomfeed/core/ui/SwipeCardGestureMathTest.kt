package com.arvinsyt.loomfeed.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeCardGestureMathTest {

    @Test
    fun rubberBandOffset_tracksLinearlyUpTo72dpAndCapsAt112dp() {
        val threshold = 72f
        val maxOffset = 112f

        assertEquals(0f, calculateRubberBandOffset(0f, threshold, maxOffset), 0.001f)
        assertEquals(36f, calculateRubberBandOffset(36f, threshold, maxOffset), 0.001f)
        assertEquals(72f, calculateRubberBandOffset(72f, threshold, maxOffset), 0.001f)
        assertEquals(-72f, calculateRubberBandOffset(-72f, threshold, maxOffset), 0.001f)

        val pastThreshold = calculateRubberBandOffset(112f, threshold, maxOffset)
        assertTrue("Expected rubber-band damping between 72 and 112, got $pastThreshold", pastThreshold > 72f && pastThreshold < 112f)

        val extremeRight = calculateRubberBandOffset(10_000f, threshold, maxOffset)
        assertTrue("Extreme right drag must stay <= 112, got $extremeRight", extremeRight <= maxOffset && extremeRight > 100f)

        val extremeLeft = calculateRubberBandOffset(-10_000f, threshold, maxOffset)
        assertTrue("Extreme left drag must stay >= -112, got $extremeLeft", extremeLeft >= -maxOffset && extremeLeft < -100f)
    }

    @Test
    fun systemEdgeGuard_usesSystemGestureInsetsWith24dpFallbackOnBothEdges() {
        // Fallback to 24px when system gestures inset is 0
        assertTrue(isWithinSystemEdgeGuard(touchXInWindowPx = 23.9f, windowWidthPx = 400f, systemGestureLeftPx = 0f, systemGestureRightPx = 0f, minEdgeGuardPx = 24f))
        assertFalse(isWithinSystemEdgeGuard(touchXInWindowPx = 24f, windowWidthPx = 400f, systemGestureLeftPx = 0f, systemGestureRightPx = 0f, minEdgeGuardPx = 24f))
        assertTrue(isWithinSystemEdgeGuard(touchXInWindowPx = 376.1f, windowWidthPx = 400f, systemGestureLeftPx = 0f, systemGestureRightPx = 0f, minEdgeGuardPx = 24f))
        assertFalse(isWithinSystemEdgeGuard(touchXInWindowPx = 376f, windowWidthPx = 400f, systemGestureLeftPx = 0f, systemGestureRightPx = 0f, minEdgeGuardPx = 24f))

        // Respects wider OS systemGestures inset when > 24dp
        assertTrue(isWithinSystemEdgeGuard(touchXInWindowPx = 31f, windowWidthPx = 400f, systemGestureLeftPx = 32f, systemGestureRightPx = 32f, minEdgeGuardPx = 24f))
        assertFalse(isWithinSystemEdgeGuard(touchXInWindowPx = 32f, windowWidthPx = 400f, systemGestureLeftPx = 32f, systemGestureRightPx = 32f, minEdgeGuardPx = 24f))
        assertTrue(isWithinSystemEdgeGuard(touchXInWindowPx = 369f, windowWidthPx = 400f, systemGestureLeftPx = 32f, systemGestureRightPx = 32f, minEdgeGuardPx = 24f))
    }

    @Test
    fun directionCone_requiresStrictHorizontalDominanceAbove1Point5x() {
        assertTrue(isHorizontalSwipeInCone(dx = 16f, dy = 10f))
        assertTrue(isHorizontalSwipeInCone(dx = -16f, dy = -10f))
        assertFalse("Exactly 1.5x should not pass strict > 1.5x cone", isHorizontalSwipeInCone(dx = 15f, dy = 10f))
        assertFalse("Vertical scroll must be rejected", isHorizontalSwipeInCone(dx = 5f, dy = 20f))
    }

    @Test
    fun thresholdHapticAndAction_triggerOncePerGestureEvenWithBoundaryJitter() {
        val threshold = 72f

        // First crossing at 72dp triggers haptic once
        assertFalse(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = false, newOffsetPx = 71.8f, thresholdPx = threshold))
        assertTrue(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = false, newOffsetPx = 72f, thresholdPx = threshold))

        // Subsequent movement or boundary jitter in the same gesture must not re-trigger
        assertFalse(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = true, newOffsetPx = 90f, thresholdPx = threshold))
        assertFalse(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = true, newOffsetPx = 71.8f, thresholdPx = threshold))
        assertFalse(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = true, newOffsetPx = 72.1f, thresholdPx = threshold))

        // Left crossing on fresh gesture
        assertTrue(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = false, newOffsetPx = -72.5f, thresholdPx = threshold))
        assertFalse(shouldTriggerThresholdHaptic(alreadyTriggeredInGesture = true, newOffsetPx = -95f, thresholdPx = threshold))

        // Action resolution
        assertEquals(SwipeCardAction.TOGGLE_READ, resolveSwipeAction(72f, threshold))
        assertEquals(SwipeCardAction.TOGGLE_STARRED, resolveSwipeAction(-72f, threshold))
        assertNull(resolveSwipeAction(71.9f, threshold))
        assertNull(resolveSwipeAction(-71.9f, threshold))
    }
}
