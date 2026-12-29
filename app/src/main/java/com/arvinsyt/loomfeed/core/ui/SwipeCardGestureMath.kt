package com.arvinsyt.loomfeed.core.ui

import kotlin.math.abs
import kotlin.math.sign

internal const val SWIPE_THRESHOLD_DP = 72f
internal const val SWIPE_MAX_OFFSET_DP = 112f
internal const val SWIPE_EDGE_GUARD_MIN_DP = 24f
private const val SWIPE_DIRECTION_CONE_RATIO = 1.5f

internal enum class SwipeCardAction {
    TOGGLE_READ,
    TOGGLE_STARRED,
}

internal fun calculateRubberBandOffset(
    rawDeltaPx: Float,
    thresholdPx: Float,
    maxOffsetPx: Float,
): Float {
    val absDelta = abs(rawDeltaPx)
    if (absDelta <= thresholdPx) {
        return rawDeltaPx
    }
    val extraRoom = (maxOffsetPx - thresholdPx).coerceAtLeast(0f)
    if (extraRoom == 0f) {
        return sign(rawDeltaPx) * thresholdPx
    }
    val excess = absDelta - thresholdPx
    val damped = thresholdPx + extraRoom * (excess / (excess + extraRoom))
    return sign(rawDeltaPx) * damped.coerceAtMost(maxOffsetPx)
}

internal fun isWithinSystemEdgeGuard(
    touchXInWindowPx: Float,
    windowWidthPx: Float,
    systemGestureLeftPx: Float,
    systemGestureRightPx: Float,
    minEdgeGuardPx: Float,
): Boolean {
    if (windowWidthPx <= 0f) return false
    val leftGuard = maxOf(systemGestureLeftPx, minEdgeGuardPx)
    val rightGuard = maxOf(systemGestureRightPx, minEdgeGuardPx)
    return touchXInWindowPx < leftGuard || touchXInWindowPx > (windowWidthPx - rightGuard)
}

internal fun isHorizontalSwipeInCone(
    dx: Float,
    dy: Float,
): Boolean = abs(dx) > SWIPE_DIRECTION_CONE_RATIO * abs(dy)

internal fun shouldTriggerThresholdHaptic(
    alreadyTriggeredInGesture: Boolean,
    newOffsetPx: Float,
    thresholdPx: Float,
): Boolean = !alreadyTriggeredInGesture && abs(newOffsetPx) >= thresholdPx

internal fun resolveSwipeAction(
    finalOffsetPx: Float,
    thresholdPx: Float,
): SwipeCardAction? = when {
    finalOffsetPx >= thresholdPx -> SwipeCardAction.TOGGLE_READ
    finalOffsetPx <= -thresholdPx -> SwipeCardAction.TOGGLE_STARRED
    else -> null
}
