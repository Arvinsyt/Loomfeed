package com.arvinsyt.loomfeed.core.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class FittedImageSize(
    val width: Float,
    val height: Float,
    val isTallVertical: Boolean,
)

data class PanBounds(
    val maxX: Float,
    val maxY: Float,
)

data class ZoomTransform(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
)

object ImageViewerZoomMath {

    const val MIN_ZOOM = 1f
    const val DOUBLE_TAP_ZOOM = 2.5f
    const val MAX_ZOOM = 5f
    const val REGULAR_IMAGE_MIN_DP = 120f
    const val TALL_IMAGE_ASPECT_RATIO = 2.2f
    const val EDGE_HANDOFF_EPSILON = 2f
    private const val SCALE_RESTING_EPSILON = 0.01f
    private const val DOUBLE_TAP_RESET_THRESHOLD = 1.05f

    fun isRegularArticleImage(
        declaredWidthPx: Int?,
        declaredHeightPx: Int?,
        intrinsicWidthPx: Int? = null,
        intrinsicHeightPx: Int? = null,
        density: Float = 1f,
    ): Boolean {
        if (declaredWidthPx != null || declaredHeightPx != null) {
            val w = declaredWidthPx?.toFloat()
            val h = declaredHeightPx?.toFloat()
            val maxDeclared = when {
                w != null && h != null -> max(w, h)
                w != null -> w
                else -> h!!
            }
            return maxDeclared >= REGULAR_IMAGE_MIN_DP
        }

        if (intrinsicWidthPx != null && intrinsicHeightPx != null && intrinsicWidthPx > 0 && intrinsicHeightPx > 0) {
            val safeDensity = density.coerceAtLeast(0.5f)
            val widthDp = intrinsicWidthPx / safeDensity
            val heightDp = intrinsicHeightPx / safeDensity
            return max(widthDp, heightDp) >= REGULAR_IMAGE_MIN_DP
        }

        return true
    }

    fun isTallVerticalImage(
        imageWidth: Float,
        imageHeight: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): Boolean {
        if (imageWidth <= 0f || imageHeight <= 0f || viewportWidth <= 0f || viewportHeight <= 0f) {
            return false
        }
        val imageRatio = imageHeight / imageWidth
        val viewportRatio = viewportHeight / viewportWidth
        return imageRatio >= TALL_IMAGE_ASPECT_RATIO && imageRatio > viewportRatio * 1.15f
    }

    fun computeBaseFittedSize(
        imageWidth: Float,
        imageHeight: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): FittedImageSize {
        if (imageWidth <= 0f || imageHeight <= 0f || viewportWidth <= 0f || viewportHeight <= 0f) {
            return FittedImageSize(
                width = viewportWidth.coerceAtLeast(0f),
                height = viewportHeight.coerceAtLeast(0f),
                isTallVertical = false,
            )
        }

        val isTall = isTallVerticalImage(imageWidth, imageHeight, viewportWidth, viewportHeight)
        if (isTall) {
            val scale = viewportWidth / imageWidth
            return FittedImageSize(
                width = viewportWidth,
                height = imageHeight * scale,
                isTallVertical = true,
            )
        }

        val fitScale = min(viewportWidth / imageWidth, viewportHeight / imageHeight)
        return FittedImageSize(
            width = imageWidth * fitScale,
            height = imageHeight * fitScale,
            isTallVertical = false,
        )
    }

    fun computeMaxPanBounds(
        fittedWidth: Float,
        fittedHeight: Float,
        scale: Float,
        viewportWidth: Float,
        viewportHeight: Float,
    ): PanBounds {
        val scaledWidth = fittedWidth * scale
        val scaledHeight = fittedHeight * scale
        return PanBounds(
            maxX = ((scaledWidth - viewportWidth) / 2f).coerceAtLeast(0f),
            maxY = ((scaledHeight - viewportHeight) / 2f).coerceAtLeast(0f),
        )
    }

    fun initialOffsetForScale1(
        fitted: FittedImageSize,
        viewportWidth: Float,
        viewportHeight: Float,
    ): Pair<Float, Float> {
        if (!fitted.isTallVertical) return 0f to 0f
        val bounds = computeMaxPanBounds(
            fittedWidth = fitted.width,
            fittedHeight = fitted.height,
            scale = MIN_ZOOM,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )
        return 0f to bounds.maxY
    }

    fun clampZoom(scale: Float): Float = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)

    fun clampOffset(
        offsetX: Float,
        offsetY: Float,
        bounds: PanBounds,
    ): Pair<Float, Float> =
        offsetX.coerceIn(-bounds.maxX, bounds.maxX) to offsetY.coerceIn(-bounds.maxY, bounds.maxY)

    fun computeDoubleTapTransform(
        currentScale: Float,
        tapX: Float,
        tapY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        fitted: FittedImageSize,
    ): ZoomTransform {
        if (currentScale > DOUBLE_TAP_RESET_THRESHOLD) {
            val (initX, initY) = initialOffsetForScale1(fitted, viewportWidth, viewportHeight)
            return ZoomTransform(scale = MIN_ZOOM, offsetX = initX, offsetY = initY)
        }

        val targetScale = DOUBLE_TAP_ZOOM
        val centerX = viewportWidth / 2f
        val centerY = viewportHeight / 2f
        val (_, baseOffsetY) = initialOffsetForScale1(fitted, viewportWidth, viewportHeight)
        val rawOffsetX = (centerX - tapX) * (targetScale - 1f)
        val rawOffsetY = baseOffsetY * targetScale + (centerY - tapY) * (targetScale - 1f)
        val bounds = computeMaxPanBounds(
            fittedWidth = fitted.width,
            fittedHeight = fitted.height,
            scale = targetScale,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )
        val (clampedX, clampedY) = clampOffset(rawOffsetX, rawOffsetY, bounds)
        return ZoomTransform(
            scale = targetScale,
            offsetX = clampedX,
            offsetY = clampedY,
        )
    }

    fun shouldHandoffHorizontalDragToPager(
        scale: Float,
        offsetX: Float,
        maxOffsetX: Float,
        dragDeltaX: Float,
        dragDeltaY: Float,
    ): Boolean {
        val absX = abs(dragDeltaX)
        val absY = abs(dragDeltaY)
        if (absX <= 0f) return false

        if (scale <= MIN_ZOOM + SCALE_RESTING_EPSILON || maxOffsetX <= EDGE_HANDOFF_EPSILON) {
            return absX >= absY
        }

        if (absX <= absY) return false

        val draggingRightAtLeftEdge = dragDeltaX > 0f && offsetX >= maxOffsetX - EDGE_HANDOFF_EPSILON
        val draggingLeftAtRightEdge = dragDeltaX < 0f && offsetX <= -maxOffsetX + EDGE_HANDOFF_EPSILON
        return draggingRightAtLeftEdge || draggingLeftAtRightEdge
    }
}
