package com.arvinsyt.loomfeed.core.ui

import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import coil3.gif.repeatCount
import coil3.request.ImageRequest
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.GalleryImage
import kotlinx.coroutines.launch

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

    val context = LocalContext.current
    val reduceMotion = remember(context) { isSystemReduceMotionEnabled(context) }
    val talkBackEnabled = remember(context) { isTalkBackTouchExplorationEnabled(context) }
    val motionScheme = MaterialTheme.motionScheme
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessageId) {
        if (snackbarMessageId != null && !snackbarMessageText.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = snackbarMessageText,
                duration = SnackbarDuration.Short,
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
    var activeScale by remember { mutableFloatStateOf(ImageViewerZoomMath.MIN_ZOOM) }
    var resetZoomSignal by remember { mutableIntStateOf(0) }

    LaunchedEffect(pagerState.currentPage) {
        activeScale = ImageViewerZoomMath.MIN_ZOOM
    }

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

        val currentImage = images[pagerState.currentPage.coerceIn(0, images.lastIndex)]
        val showChrome = chromeVisible || talkBackEnabled

        Box(
            modifier = Modifier
                .fillMaxSize()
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
                    isCurrentPage = pagerState.currentPage == page,
                    isSettledPage = pagerState.settledPage == page,
                    resetZoomSignal = if (pagerState.currentPage == page) resetZoomSignal else 0,
                    reduceMotion = reduceMotion,
                    onScaleChanged = { newScale ->
                        if (pagerState.currentPage == page) {
                            activeScale = newScale
                        }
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
                    currentPageOneBased = pagerState.currentPage + 1,
                    totalPages = images.size,
                    activeScale = activeScale,
                    onResetZoom = { resetZoomSignal += 1 },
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
    isCurrentPage: Boolean,
    isSettledPage: Boolean,
    resetZoomSignal: Int,
    reduceMotion: Boolean,
    onScaleChanged: (Float) -> Unit,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)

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
            val (initX, initY) = ImageViewerZoomMath.initialOffsetForScale1(
                fitted = fitted,
                viewportWidth = viewportSize.width.toFloat(),
                viewportHeight = viewportSize.height.toFloat(),
            )
            scale = ImageViewerZoomMath.MIN_ZOOM
            offsetX = initX
            offsetY = initY
            currentOnScaleChanged(ImageViewerZoomMath.MIN_ZOOM)
        }
    }

    LaunchedEffect(resetZoomSignal) {
        if (resetZoomSignal > 0) {
            val (initX, initY) = ImageViewerZoomMath.initialOffsetForScale1(
                fitted = fitted,
                viewportWidth = viewportSize.width.toFloat(),
                viewportHeight = viewportSize.height.toFloat(),
            )
            scale = ImageViewerZoomMath.MIN_ZOOM
            offsetX = initX
            offsetY = initY
            currentOnScaleChanged(ImageViewerZoomMath.MIN_ZOOM)
        }
    }

    val imageRequest = remember(context, image.imageUrl, reduceMotion) {
        ImageRequest.Builder(context)
            .data(image.imageUrl)
            .apply {
                if (reduceMotion) {
                    repeatCount(0)
                }
            }
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
            .pointerInput(fitted, viewportSize, reduceMotion) {
                detectTapGestures(
                    onTap = { currentOnSingleTap() },
                    onDoubleTap = { tapOffset ->
                        val target = ImageViewerZoomMath.computeDoubleTapTransform(
                            currentScale = scale,
                            tapX = tapOffset.x,
                            tapY = tapOffset.y,
                            viewportWidth = viewportSize.width.toFloat(),
                            viewportHeight = viewportSize.height.toFloat(),
                            fitted = fitted,
                        )
                        if (reduceMotion) {
                            scale = target.scale
                            offsetX = target.offsetX
                            offsetY = target.offsetY
                            currentOnScaleChanged(target.scale)
                        } else {
                            scope.launch {
                                val startScale = scale
                                val startX = offsetX
                                val startY = offsetY
                                val anim = Animatable(0f)
                                anim.animateTo(
                                    targetValue = 1f,
                                    animationSpec = motionScheme.defaultSpatialSpec(),
                                ) {
                                    val t = value
                                    scale = startScale + (target.scale - startScale) * t
                                    offsetX = startX + (target.offsetX - startX) * t
                                    offsetY = startY + (target.offsetY - startY) * t
                                    currentOnScaleChanged(scale)
                                }
                            }
                        }
                    },
                )
            }
            .pointerInput(fitted, viewportSize) {
                awaitEachGesture {
                    try {
                        awaitFirstDown(requireUnconsumed = false)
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
                                val newScale = ImageViewerZoomMath.clampZoom(scale * zoomChange)
                                val bounds = ImageViewerZoomMath.computeMaxPanBounds(
                                    fittedWidth = fitted.width,
                                    fittedHeight = fitted.height,
                                    scale = newScale,
                                    viewportWidth = vpW,
                                    viewportHeight = vpH,
                                )
                                val (clampedX, clampedY) = ImageViewerZoomMath.clampOffset(
                                    offsetX = offsetX + panChange.x,
                                    offsetY = offsetY + panChange.y,
                                    bounds = bounds,
                                )
                                scale = newScale
                                offsetX = clampedX
                                offsetY = clampedY
                                currentOnScaleChanged(newScale)
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            } else if (panChange.x != 0f || panChange.y != 0f) {
                                val bounds = ImageViewerZoomMath.computeMaxPanBounds(
                                    fittedWidth = fitted.width,
                                    fittedHeight = fitted.height,
                                    scale = scale,
                                    viewportWidth = vpW,
                                    viewportHeight = vpH,
                                )
                                val canPanAnyAxis = bounds.maxX > ImageViewerZoomMath.EDGE_HANDOFF_EPSILON ||
                                    bounds.maxY > ImageViewerZoomMath.EDGE_HANDOFF_EPSILON
                                val shouldHandoff = ImageViewerZoomMath.shouldHandoffHorizontalDragToPager(
                                    scale = scale,
                                    offsetX = offsetX,
                                    maxOffsetX = bounds.maxX,
                                    dragDeltaX = panChange.x,
                                    dragDeltaY = panChange.y,
                                )
                                if (canPanAnyAxis && !shouldHandoff) {
                                    val (clampedX, clampedY) = ImageViewerZoomMath.clampOffset(
                                        offsetX = offsetX + panChange.x,
                                        offsetY = offsetY + panChange.y,
                                        bounds = bounds,
                                    )
                                    offsetX = clampedX
                                    offsetY = clampedY
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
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

        AsyncImage(
            model = imageRequest,
            contentDescription = image.alt ?: image.caption,
            contentScale = if (loadedSize != null) ContentScale.FillBounds else ContentScale.Fit,
            onSuccess = { success ->
                val img = success.result.image
                if (img.width > 0 && img.height > 0) {
                    intrinsicSize = IntSize(img.width, img.height)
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
                modifier = Modifier.heightIn(min = 36.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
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

fun isSystemReduceMotionEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }.getOrDefault(false)

private fun isTalkBackTouchExplorationEnabled(context: Context): Boolean =
    runCatching {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        manager != null && manager.isEnabled && manager.isTouchExplorationEnabled
    }.getOrDefault(false)
