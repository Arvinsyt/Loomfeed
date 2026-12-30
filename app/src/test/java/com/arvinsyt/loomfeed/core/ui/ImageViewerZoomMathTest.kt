package com.arvinsyt.loomfeed.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageViewerZoomMathTest {

    @Test
    fun isRegularArticleImage_classifiesThresholdAt120Dp() {
        // Declared HTML CSS px (approx dp)
        assertTrue(ImageViewerZoomMath.isRegularArticleImage(declaredWidthPx = 120, declaredHeightPx = 80))
        assertTrue(ImageViewerZoomMath.isRegularArticleImage(declaredWidthPx = 800, declaredHeightPx = 600))
        assertFalse(ImageViewerZoomMath.isRegularArticleImage(declaredWidthPx = 88, declaredHeightPx = 31))
        assertFalse(ImageViewerZoomMath.isRegularArticleImage(declaredWidthPx = 64, declaredHeightPx = 64))
        assertFalse(ImageViewerZoomMath.isRegularArticleImage(declaredWidthPx = 119, declaredHeightPx = null))

        // Unknown HTML dims default to regular until intrinsic dims prove small
        assertTrue(ImageViewerZoomMath.isRegularArticleImage(declaredWidthPx = null, declaredHeightPx = null))

        // Intrinsic dimensions divided by screen density (e.g. 3x density)
        assertFalse(
            ImageViewerZoomMath.isRegularArticleImage(
                declaredWidthPx = null,
                declaredHeightPx = null,
                intrinsicWidthPx = 180,
                intrinsicHeightPx = 180,
                density = 3f, // 60dp x 60dp
            ),
        )
        assertTrue(
            ImageViewerZoomMath.isRegularArticleImage(
                declaredWidthPx = null,
                declaredHeightPx = null,
                intrinsicWidthPx = 360,
                intrinsicHeightPx = 240,
                density = 3f, // 120dp x 80dp
            ),
        )
    }

    @Test
    fun tallVerticalImage_fitsWidthAndAlignsToTopAtScale1() {
        val viewportW = 1080f
        val viewportH = 2200f
        val tallW = 1000f
        val tallH = 6000f

        assertTrue(ImageViewerZoomMath.isTallVerticalImage(tallW, tallH, viewportW, viewportH))
        val fitted = ImageViewerZoomMath.computeBaseFittedSize(tallW, tallH, viewportW, viewportH)
        assertTrue(fitted.isTallVertical)
        assertEquals(1080f, fitted.width, 0.01f)
        assertEquals(6480f, fitted.height, 0.01f)

        val bounds = ImageViewerZoomMath.computeMaxPanBounds(
            fittedWidth = fitted.width,
            fittedHeight = fitted.height,
            scale = 1f,
            viewportWidth = viewportW,
            viewportHeight = viewportH,
        )
        assertEquals(0f, bounds.maxX, 0.01f)
        assertEquals(2140f, bounds.maxY, 0.01f)

        val (initX, initY) = ImageViewerZoomMath.initialOffsetForScale1(fitted, viewportW, viewportH)
        assertEquals(0f, initX, 0.01f)
        // +maxY aligns the top edge of the tall image to y = 0 of the viewport
        assertEquals(2140f, initY, 0.01f)
    }

    @Test
    fun normalImage_fitsInsideViewportCenteredAndZoomsBetween1xAnd5x() {
        val viewportW = 1080f
        val viewportH = 2000f
        val imgW = 1600f
        val imgH = 900f

        assertFalse(ImageViewerZoomMath.isTallVerticalImage(imgW, imgH, viewportW, viewportH))
        val fitted = ImageViewerZoomMath.computeBaseFittedSize(imgW, imgH, viewportW, viewportH)
        assertFalse(fitted.isTallVertical)
        assertEquals(1080f, fitted.width, 0.01f)
        assertEquals(607.5f, fitted.height, 0.01f)

        val (initX, initY) = ImageViewerZoomMath.initialOffsetForScale1(fitted, viewportW, viewportH)
        assertEquals(0f, initX, 0.01f)
        assertEquals(0f, initY, 0.01f)

        assertEquals(1f, ImageViewerZoomMath.clampZoom(0.4f), 0.001f)
        assertEquals(3.2f, ImageViewerZoomMath.clampZoom(3.2f), 0.001f)
        assertEquals(5f, ImageViewerZoomMath.clampZoom(7.8f), 0.001f)
    }

    @Test
    fun doubleTap_togglesBetween1xAndDoubleTapZoomAndClampsOffset() {
        val viewportW = 1000f
        val viewportH = 2000f
        val fitted = ImageViewerZoomMath.computeBaseFittedSize(1000f, 1000f, viewportW, viewportH)

        // Double tap near right side while at 1x -> zooms to 2.5x and pans left (negative offsetX)
        val zoomedIn = ImageViewerZoomMath.computeDoubleTapTransform(
            currentScale = 1f,
            currentOffsetX = 0f,
            currentOffsetY = 0f,
            tapX = 900f,
            tapY = 1000f,
            viewportWidth = viewportW,
            viewportHeight = viewportH,
            fitted = fitted,
        )
        assertEquals(ImageViewerZoomMath.DOUBLE_TAP_ZOOM, zoomedIn.scale, 0.001f)
        assertTrue(zoomedIn.offsetX < 0f)
        val maxBounds = ImageViewerZoomMath.computeMaxPanBounds(
            fitted.width,
            fitted.height,
            zoomedIn.scale,
            viewportW,
            viewportH,
        )
        assertTrue(zoomedIn.offsetX >= -maxBounds.maxX && zoomedIn.offsetX <= maxBounds.maxX)

        // Double tap while zoomed in -> resets cleanly to 1x and centered offset
        val reset = ImageViewerZoomMath.computeDoubleTapTransform(
            currentScale = 2.5f,
            currentOffsetX = zoomedIn.offsetX,
            currentOffsetY = zoomedIn.offsetY,
            tapX = 500f,
            tapY = 1000f,
            viewportWidth = viewportW,
            viewportHeight = viewportH,
            fitted = fitted,
        )
        assertEquals(1f, reset.scale, 0.001f)
        assertEquals(0f, reset.offsetX, 0.001f)
        assertEquals(0f, reset.offsetY, 0.001f)
    }

    @Test
    fun tallVerticalImage_doubleTapAndPinchPreserveScrolledRegionWithoutJumpingToTop() {
        val viewportW = 1080f
        val viewportH = 2200f
        val fitted = ImageViewerZoomMath.computeBaseFittedSize(1000f, 6000f, viewportW, viewportH)
        val (_, topOffsetY) = ImageViewerZoomMath.initialOffsetForScale1(fitted, viewportW, viewportH)

        // User scrolled midway down the tall image (offsetY == 0f, center of tall image)
        val doubleTappedMid = ImageViewerZoomMath.computeDoubleTapTransform(
            currentScale = 1f,
            currentOffsetX = 0f,
            currentOffsetY = 0f,
            tapX = viewportW / 2f,
            tapY = viewportH / 2f,
            viewportWidth = viewportW,
            viewportHeight = viewportH,
            fitted = fitted,
        )
        assertEquals(ImageViewerZoomMath.DOUBLE_TAP_ZOOM, doubleTappedMid.scale, 0.001f)
        // Stays centered at the scrolled region (0f) rather than jumping back to top (+maxY)
        assertEquals(0f, doubleTappedMid.offsetY, 0.01f)

        // Pinch zooming 2x around viewport center from top-aligned offset keeps top region scaled smoothly
        val pinchedFromTop = ImageViewerZoomMath.applyPinchTransform(
            currentScale = 1f,
            currentOffsetX = 0f,
            currentOffsetY = topOffsetY,
            zoomFactor = 2f,
            panX = 0f,
            panY = 0f,
            centroidX = viewportW / 2f,
            centroidY = viewportH / 2f,
            viewportWidth = viewportW,
            viewportHeight = viewportH,
            fitted = fitted,
        )
        assertEquals(2f, pinchedFromTop.scale, 0.001f)
        // Scaled offsetY (topOffsetY * 2 = 4280f) stays well above old topOffsetY (2140f) instead of snapping down
        assertTrue(pinchedFromTop.offsetY > topOffsetY)
    }

    @Test
    fun edgeHandoff_allowsPagerSwipeAtScale1OrWhenZoomedImageHitsHorizontalEdge() {
        // At 1x, horizontal drags always hand off to HorizontalPager
        assertTrue(
            ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                scale = 1f,
                offsetX = 0f,
                maxOffsetX = 0f,
                dragDeltaX = -20f,
                dragDeltaY = 2f,
            ),
        )

        // Zoomed in (2.5x) in the middle -> consume drag for panning, do NOT hand off
        assertFalse(
            ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                scale = 2.5f,
                offsetX = 0f,
                maxOffsetX = 750f,
                dragDeltaX = -25f,
                dragDeltaY = 3f,
            ),
        )

        // Zoomed in at RIGHT edge (offsetX == -750f) dragging further left (dx < 0) -> hand off to next page
        assertTrue(
            ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                scale = 2.5f,
                offsetX = -750f,
                maxOffsetX = 750f,
                dragDeltaX = -18f,
                dragDeltaY = 4f,
            ),
        )

        // Zoomed in at RIGHT edge dragging RIGHT (dx > 0, back toward center) -> do NOT hand off
        assertFalse(
            ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                scale = 2.5f,
                offsetX = -750f,
                maxOffsetX = 750f,
                dragDeltaX = 18f,
                dragDeltaY = 4f,
            ),
        )

        // Zoomed in at LEFT edge (offsetX == +750f) dragging further right (dx > 0) -> hand off to previous page
        assertTrue(
            ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                scale = 2.5f,
                offsetX = 750f,
                maxOffsetX = 750f,
                dragDeltaX = 16f,
                dragDeltaY = 3f,
            ),
        )

        // Predominantly vertical drag at horizontal edge -> keep panning vertically, do NOT hand off
        assertFalse(
            ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                scale = 2.5f,
                offsetX = -750f,
                maxOffsetX = 750f,
                dragDeltaX = -4f,
                dragDeltaY = 24f,
            ),
        )
    }
}
