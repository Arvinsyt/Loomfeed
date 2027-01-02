package com.arvinsyt.loomfeed.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.designsystem.LocalTalkBackEnabled
import com.arvinsyt.loomfeed.core.designsystem.resolveAccessibleSnackbarDuration
import com.arvinsyt.loomfeed.core.model.GalleryImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FullscreenImageViewerDialog(
    images: List<GalleryImage>,
    initialIndex: Int,
    snackbarMessageId: Long?,
    snackbarMessageText: String?,
    onSnackbarMessageShown: (Long) -> Unit,
    onOpenLink: (String) -> Unit,
    onSaveImage: (String) -> Unit,
    onShareImage: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    if (images.isEmpty()) return

    val reduceMotion = LocalReduceMotion.current
    val talkBackEnabled = LocalTalkBackEnabled.current
    val motionScheme = MaterialTheme.motionScheme
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessageId) {
        if (snackbarMessageId != null && !snackbarMessageText.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = snackbarMessageText,
                duration = resolveAccessibleSnackbarDuration(
                    hasAction = false,
                    talkBackEnabled = talkBackEnabled,
                ),
            )
            onSnackbarMessageShown(snackbarMessageId)
        }
    }

    val clampedInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = clampedInitial,
        pageCount = { images.size },
    )
    var chromeVisible by remember { mutableStateOf(true) }
    val pageScales = remember { mutableStateMapOf<Int, Float>() }
    var resetZoomTargetPage by remember { mutableStateOf<Int?>(null) }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val controller = window?.let { WindowInsetsControllerCompat(it, view) }
            val previousLightStatus = controller?.isAppearanceLightStatusBars
            val previousLightNav = controller?.isAppearanceLightNavigationBars
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
            onDispose {
                if (previousLightStatus != null) {
                    controller.isAppearanceLightStatusBars = previousLightStatus
                }
                if (previousLightNav != null) {
                    controller.isAppearanceLightNavigationBars = previousLightNav
                }
            }
        }

        val currentPage = pagerState.currentPage.coerceIn(0, images.lastIndex)
        val currentImage = images[currentPage]
        val activeScale = pageScales[currentPage] ?: ImageViewerZoomMath.MIN_ZOOM
        val showChrome = chromeVisible || talkBackEnabled
        val entranceScale = remember { Animatable(if (reduceMotion) 1f else VIEWER_ENTRANCE_INITIAL_SCALE) }
        val entranceAlpha = remember { Animatable(if (reduceMotion) 1f else 0f) }

        LaunchedEffect(reduceMotion) {
            if (reduceMotion) {
                entranceScale.snapTo(1f)
                entranceAlpha.snapTo(1f)
            } else if (entranceAlpha.value < 1f) {
                launch {
                    entranceScale.animateTo(1f, animationSpec = motionScheme.slowSpatialSpec())
                }
                launch {
                    entranceAlpha.animateTo(1f, animationSpec = motionScheme.defaultEffectsSpec())
                }
            }
        }

        val clampedEntranceScale = entranceScale.value.coerceAtMost(1f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = entranceAlpha.value.coerceIn(0f, 1f)
                    scaleX = clampedEntranceScale
                    scaleY = clampedEntranceScale
                }
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { page -> "${page}_${images[page].imageUrl}" },
            ) { page ->
                val item = images[page]
                ZoomableGalleryImagePage(
                    image = item,
                    pagerState = pagerState,
                    isCurrentPage = pagerState.currentPage == page,
                    isSettledPage = pagerState.settledPage == page,
                    resetZoomRequested = resetZoomTargetPage == page,
                    onResetZoomConsumed = {
                        if (resetZoomTargetPage == page) {
                            resetZoomTargetPage = null
                        }
                    },
                    reduceMotion = reduceMotion,
                    onScaleChanged = { newScale ->
                        pageScales[page] = newScale
                    },
                    onSingleTap = {
                        if (!talkBackEnabled) {
                            chromeVisible = !chromeVisible
                        }
                    },
                )
            }

            AnimatedVisibility(
                visible = showChrome,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(motionScheme.defaultEffectsSpec()),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(motionScheme.defaultEffectsSpec()),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                ViewerTopChrome(
                    currentPageOneBased = currentPage + 1,
                    totalPages = images.size,
                    activeScale = activeScale,
                    onResetZoom = { resetZoomTargetPage = currentPage },
                    onClose = onDismissRequest,
                )
            }

            AnimatedVisibility(
                visible = showChrome,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(motionScheme.defaultEffectsSpec()),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(motionScheme.defaultEffectsSpec()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ViewerBottomChrome(
                    image = currentImage,
                    onOpenLink = onOpenLink,
                    onSaveImage = { onSaveImage(currentImage.imageUrl) },
                    onShareImage = { onShareImage(currentImage.imageUrl) },
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 92.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ZoomableGalleryImagePage(
    image: GalleryImage,
    pagerState: PagerState,
    isCurrentPage: Boolean,
    isSettledPage: Boolean,
    resetZoomRequested: Boolean,
    onResetZoomConsumed: () -> Unit,
    reduceMotion: Boolean,
    onScaleChanged: (Float) -> Unit,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val imagePolicy = LocalImageLoadingPolicy.current
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnResetZoomConsumed by rememberUpdatedState(onResetZoomConsumed)
    val currentReduceMotion by rememberUpdatedState(reduceMotion)

    var allowMeteredBypass by remember(image.imageUrl) { mutableStateOf(false) }
    val effectiveBlockRemote = imagePolicy.shouldBlockRemoteArticleImages && !allowMeteredBypass
    var blockedByMetered by remember(image.imageUrl, effectiveBlockRemote) { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var intrinsicSize by remember(image.imageUrl) { mutableStateOf<IntSize?>(null) }

    val fitted = remember(viewportSize, intrinsicSize) {
        val loaded = intrinsicSize
        if (loaded != null && viewportSize.width > 0 && viewportSize.height > 0) {
            ImageViewerZoomMath.computeBaseFittedSize(
                imageWidth = loaded.width.toFloat(),
                imageHeight = loaded.height.toFloat(),
                viewportWidth = viewportSize.width.toFloat(),
                viewportHeight = viewportSize.height.toFloat(),
            )
        } else {
            FittedImageSize(
                width = viewportSize.width.toFloat().coerceAtLeast(0f),
                height = viewportSize.height.toFloat().coerceAtLeast(0f),
                isTallVertical = false,
            )
        }
    }

    var scale by remember(image.imageUrl) { mutableFloatStateOf(ImageViewerZoomMath.MIN_ZOOM) }
    var offsetX by remember(image.imageUrl) { mutableFloatStateOf(0f) }
    var offsetY by remember(image.imageUrl) { mutableFloatStateOf(0f) }
    var zoomAnimJob by remember(image.imageUrl) { mutableStateOf<Job?>(null) }

    fun animateToTransform(
        targetScale: Float,
        targetOffsetX: Float,
        targetOffsetY: Float,
        useReturnSlowSpec: Boolean,
    ) {
        zoomAnimJob?.cancel()
        if (reduceMotion) {
            scale = targetScale
            offsetX = targetOffsetX
            offsetY = targetOffsetY
            currentOnScaleChanged(targetScale)
            return
        }
        val vpW = viewportSize.width.toFloat()
        val vpH = viewportSize.height.toFloat()
        val startScale = scale
        val startX = offsetX
        val startY = offsetY
        val spec = if (useReturnSlowSpec) {
            motionScheme.slowSpatialSpec<Float>()
        } else {
            motionScheme.defaultSpatialSpec<Float>()
        }
        zoomAnimJob = scope.launch {
            val anim = Animatable(0f)
            anim.animateTo(
                targetValue = 1f,
                animationSpec = spec,
            ) {
                val t = value
                val clampedScale = ImageViewerZoomMath.clampZoom(
                    startScale + (targetScale - startScale) * t,
                )
                val bounds = ImageViewerZoomMath.computeMaxPanBounds(
                    fittedWidth = fitted.width,
                    fittedHeight = fitted.height,
                    scale = clampedScale,
                    viewportWidth = vpW,
                    viewportHeight = vpH,
                )
                val (clampedX, clampedY) = ImageViewerZoomMath.clampOffset(
                    offsetX = startX + (targetOffsetX - startX) * t,
                    offsetY = startY + (targetOffsetY - startY) * t,
                    bounds = bounds,
                )
                scale = clampedScale
                offsetX = clampedX
                offsetY = clampedY
                currentOnScaleChanged(clampedScale)
            }
        }
    }

    fun resetToScaleOne(animated: Boolean) {
        zoomAnimJob?.cancel()
        zoomAnimJob = null
        val (initX, initY) = ImageViewerZoomMath.initialOffsetForScale1(
            fitted = fitted,
            viewportWidth = viewportSize.width.toFloat(),
            viewportHeight = viewportSize.height.toFloat(),
        )
        if (animated && !reduceMotion) {
            animateToTransform(
                targetScale = ImageViewerZoomMath.MIN_ZOOM,
                targetOffsetX = initX,
                targetOffsetY = initY,
                useReturnSlowSpec = true,
            )
        } else {
            scale = ImageViewerZoomMath.MIN_ZOOM
            offsetX = initX
            offsetY = initY
            currentOnScaleChanged(ImageViewerZoomMath.MIN_ZOOM)
        }
    }

    LaunchedEffect(fitted, viewportSize) {
        if (scale <= 1.01f && viewportSize.width > 0 && viewportSize.height > 0) {
            val (initX, initY) = ImageViewerZoomMath.initialOffsetForScale1(
                fitted = fitted,
                viewportWidth = viewportSize.width.toFloat(),
                viewportHeight = viewportSize.height.toFloat(),
            )
            offsetX = initX
            offsetY = initY
        }
    }

    LaunchedEffect(isSettledPage, isCurrentPage) {
        if (!isCurrentPage && !isSettledPage && scale > 1.01f) {
            resetToScaleOne(animated = false)
        }
    }

    LaunchedEffect(resetZoomRequested) {
        if (resetZoomRequested) {
            resetToScaleOne(animated = true)
            currentOnResetZoomConsumed()
        }
    }

    val imageRequest = remember(context, image.imageUrl, imagePolicy, allowMeteredBypass, reduceMotion) {
        buildArticleImageRequest(
            context = context,
            imageUrl = image.imageUrl,
            policy = imagePolicy,
            bypassMeteredBlock = allowMeteredBypass,
            freezeAnimatedFirstFrame = reduceMotion,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportSize = it }
            .pointerInput(fitted, viewportSize, reduceMotion) {
                detectTapGestures(
                    onTap = { currentOnSingleTap() },
                    onDoubleTap = { tapOffset ->
                        val target = ImageViewerZoomMath.computeDoubleTapTransform(
                            currentScale = scale,
                            currentOffsetX = offsetX,
                            currentOffsetY = offsetY,
                            tapX = tapOffset.x,
                            tapY = tapOffset.y,
                            viewportWidth = viewportSize.width.toFloat(),
                            viewportHeight = viewportSize.height.toFloat(),
                            fitted = fitted,
                        )
                        animateToTransform(
                            targetScale = target.scale,
                            targetOffsetX = target.offsetX,
                            targetOffsetY = target.offsetY,
                            useReturnSlowSpec = target.scale <= ImageViewerZoomMath.MIN_ZOOM + 0.01f,
                        )
                    },
                )
            }
            .pointerInput(fitted, viewportSize, pagerState) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    var pagerHandoffActive = false
                    var pastTouchSlop = false
                    var delegatedToNativePager = false
                    var accumulatedDx = 0f
                    var accumulatedDy = 0f
                    try {
                        awaitFirstDown(requireUnconsumed = false)
                        zoomAnimJob?.cancel()
                        zoomAnimJob = null
                        do {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            val pointerCount = pressedChanges.size
                            if (pointerCount == 0) break

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val vpW = viewportSize.width.toFloat()
                            val vpH = viewportSize.height.toFloat()

                            if (pointerCount >= 2) {
                                delegatedToNativePager = false
                                pastTouchSlop = true
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val transformed = ImageViewerZoomMath.applyPinchTransform(
                                    currentScale = scale,
                                    currentOffsetX = offsetX,
                                    currentOffsetY = offsetY,
                                    zoomFactor = zoomChange,
                                    panX = panChange.x,
                                    panY = panChange.y,
                                    centroidX = centroid.x,
                                    centroidY = centroid.y,
                                    viewportWidth = vpW,
                                    viewportHeight = vpH,
                                    fitted = fitted,
                                )
                                scale = transformed.scale
                                offsetX = transformed.offsetX
                                offsetY = transformed.offsetY
                                currentOnScaleChanged(transformed.scale)
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            } else if (!delegatedToNativePager && (panChange.x != 0f || panChange.y != 0f)) {
                                if (!pastTouchSlop) {
                                    accumulatedDx += panChange.x
                                    accumulatedDy += panChange.y
                                    if (hypot(accumulatedDx, accumulatedDy) <= touchSlop) {
                                        continue
                                    }
                                    pastTouchSlop = true
                                    val bounds = ImageViewerZoomMath.computeMaxPanBounds(
                                        fittedWidth = fitted.width,
                                        fittedHeight = fitted.height,
                                        scale = scale,
                                        viewportWidth = vpW,
                                        viewportHeight = vpH,
                                    )
                                    val canPanAnyAxis = bounds.maxX > ImageViewerZoomMath.EDGE_HANDOFF_EPSILON ||
                                        bounds.maxY > ImageViewerZoomMath.EDGE_HANDOFF_EPSILON
                                    val initialHandoff = ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                                        scale = scale,
                                        offsetX = offsetX,
                                        maxOffsetX = bounds.maxX,
                                        dragDeltaX = accumulatedDx,
                                        dragDeltaY = accumulatedDy,
                                    )
                                    if (!canPanAnyAxis || initialHandoff) {
                                        // Leave unconsumed so HorizontalPager owns the swipe natively
                                        delegatedToNativePager = true
                                        continue
                                    }
                                }

                                val bounds = ImageViewerZoomMath.computeMaxPanBounds(
                                    fittedWidth = fitted.width,
                                    fittedHeight = fitted.height,
                                    scale = scale,
                                    viewportWidth = vpW,
                                    viewportHeight = vpH,
                                )
                                val rawNextX = offsetX + panChange.x
                                val rawNextY = offsetY + panChange.y
                                val (clampedX, clampedY) = ImageViewerZoomMath.clampOffset(
                                    offsetX = rawNextX,
                                    offsetY = rawNextY,
                                    bounds = bounds,
                                )
                                val overflowX = rawNextX - clampedX
                                offsetX = clampedX
                                offsetY = clampedY

                                // Continuous mid-drag edge handoff: forward horizontal overflow to HorizontalPager
                                if (pagerHandoffActive || (abs(overflowX) > 0.5f && abs(panChange.x) > abs(panChange.y))) {
                                    val deltaToPager = if (pagerHandoffActive && abs(overflowX) <= 0.5f) {
                                        // Allow dragging back before committing page flip
                                        if (pagerState.currentPageOffsetFraction != 0f) -panChange.x else 0f
                                    } else {
                                        -overflowX
                                    }
                                    if (deltaToPager != 0f) {
                                        pagerHandoffActive = true
                                        pagerState.dispatchRawDelta(deltaToPager)
                                    }
                                }

                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        val bounds = ImageViewerZoomMath.computeMaxPanBounds(
                            fittedWidth = fitted.width,
                            fittedHeight = fitted.height,
                            scale = scale,
                            viewportWidth = viewportSize.width.toFloat(),
                            viewportHeight = viewportSize.height.toFloat(),
                        )
                        val (clampedX, clampedY) = ImageViewerZoomMath.clampOffset(offsetX, offsetY, bounds)
                        offsetX = clampedX
                        offsetY = clampedY

                        if (pagerHandoffActive && abs(pagerState.currentPageOffsetFraction) > 0.001f) {
                            val fraction = pagerState.currentPageOffsetFraction
                            val targetPage = when {
                                fraction > 0.2f -> (pagerState.currentPage + 1).coerceAtMost(pagerState.pageCount - 1)
                                fraction < -0.2f -> (pagerState.currentPage - 1).coerceAtLeast(0)
                                else -> pagerState.currentPage
                            }
                            scope.launch {
                                if (currentReduceMotion) {
                                    pagerState.scrollToPage(targetPage)
                                } else {
                                    pagerState.animateScrollToPage(targetPage)
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val loadedSize = intrinsicSize
        val imageModifier = if (loadedSize != null && fitted.width > 0f && fitted.height > 0f) {
            with(density) {
                Modifier
                    .fillMaxSize()
                    .wrapContentSize(align = Alignment.Center, unbounded = true)
                    .size(width = fitted.width.toDp(), height = fitted.height.toDp())
            }
        } else {
            Modifier.fillMaxSize()
        }

        if (blockedByMetered) {
            ViewerActionPill(
                iconRes = R.drawable.ic_image,
                label = stringResource(R.string.reader_image_metered_subtitle),
                emphasized = true,
                onClick = { allowMeteredBypass = true },
            )
        } else {
            AsyncImage(
                model = imageRequest,
                contentDescription = image.alt ?: image.caption,
                contentScale = if (loadedSize != null) ContentScale.FillBounds else ContentScale.Fit,
                onSuccess = { success ->
                    val img = success.result.image
                    if (img.width > 0 && img.height > 0) {
                        intrinsicSize = IntSize(img.width, img.height)
                    }
                    blockedByMetered = false
                },
                onError = {
                    if (effectiveBlockRemote) {
                        blockedByMetered = true
                    }
                },
                modifier = imageModifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                },
            )
        }
    }
}

@Composable
private fun ViewerTopChrome(
    currentPageOneBased: Int,
    totalPages: Int,
    activeScale: Float,
    onResetZoom: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                painter = painterResource(id = R.drawable.ic_close),
                contentDescription = stringResource(R.string.cd_close_image_viewer),
                tint = Color.White,
            )
        }

        Spacer(modifier = Modifier.width(4.dp))

        Text(
            text = "$currentPageOneBased / $totalPages",
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = Color.White,
        )

        Spacer(modifier = Modifier.weight(1f))

        if (activeScale > 1.05f) {
            Surface(
                onClick = onResetZoom,
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.18f),
                contentColor = Color.White,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.reader_image_zoom_reset, activeScale),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewerBottomChrome(
    image: GalleryImage,
    onOpenLink: (String) -> Unit,
    onSaveImage: () -> Unit,
    onShareImage: () -> Unit,
) {
    val captionText = image.caption?.trim()?.takeIf { it.isNotEmpty() }
        ?: image.alt?.trim()?.takeIf { it.isNotEmpty() }
    val associatedLink = image.linkUrl?.trim()?.takeIf { it.isNotEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
                ),
            )
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (captionText != null) {
            Text(
                text = captionText,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 96.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (associatedLink != null) {
                ViewerActionPill(
                    iconRes = R.drawable.ic_open_in_browser,
                    label = stringResource(R.string.reader_image_open_associated_link),
                    emphasized = true,
                    onClick = { onOpenLink(associatedLink) },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            ViewerActionPill(
                iconRes = R.drawable.ic_download,
                label = stringResource(R.string.action_save_short),
                emphasized = false,
                onClick = onSaveImage,
            )

            ViewerActionPill(
                iconRes = R.drawable.ic_share,
                label = stringResource(R.string.action_share_short),
                emphasized = false,
                onClick = onShareImage,
            )
        }
    }
}

@Composable
private fun ViewerActionPill(
    iconRes: Int,
    label: String,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (emphasized) {
            Color.White.copy(alpha = 0.24f)
        } else {
            Color.White.copy(alpha = 0.14f)
        },
        contentColor = Color.White,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(PaddingValues(horizontal = 14.dp, vertical = 10.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val VIEWER_ENTRANCE_INITIAL_SCALE = 0.92f
