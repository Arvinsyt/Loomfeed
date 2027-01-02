package com.arvinsyt.loomfeed.feature.reader

import android.content.ClipData
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.feed.InlineSpan
import com.arvinsyt.loomfeed.core.feed.RichText
import com.arvinsyt.loomfeed.core.ui.ImageViewerZoomMath
import com.arvinsyt.loomfeed.core.ui.LocalImageLoadingPolicy
import com.arvinsyt.loomfeed.core.ui.buildArticleImageRequest
import com.arvinsyt.loomfeed.core.ui.insertUrlSoftBreaks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ArticleBodyBlockView(
    block: ArticleBodyBlock,
    bodyTextStyle: TextStyle,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    onCodeCopied: () -> Unit,
    onOpenComplexTable: (ArticleBodyBlock.ComplexTable) -> Unit,
    onOpenImage: (Int) -> Unit,
    onLongPressImage: (ArticleBodyBlock.ImageBlock) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    when (block) {
        is ArticleBodyBlock.Heading -> HeadingBlockView(
            block = block,
            fontFamily = bodyTextStyle.fontFamily,
            onOpenLink = onOpenLink,
            onOpenFootnote = onOpenFootnote,
            modifier = modifier,
        )

        is ArticleBodyBlock.ParagraphGroup -> ParagraphGroupView(
            block = block,
            bodyTextStyle = bodyTextStyle,
            textColor = textColor,
            onOpenLink = onOpenLink,
            onOpenFootnote = onOpenFootnote,
            modifier = modifier,
        )

        is ArticleBodyBlock.Blockquote -> BlockquoteView(
            block = block,
            bodyTextStyle = bodyTextStyle,
            onOpenLink = onOpenLink,
            onOpenFootnote = onOpenFootnote,
            onCodeCopied = onCodeCopied,
            onOpenComplexTable = onOpenComplexTable,
            onOpenImage = onOpenImage,
            onLongPressImage = onLongPressImage,
            modifier = modifier,
        )

        is ArticleBodyBlock.ListBlock -> ListBlockView(
            block = block,
            bodyTextStyle = bodyTextStyle,
            textColor = textColor,
            onOpenLink = onOpenLink,
            onOpenFootnote = onOpenFootnote,
            onOpenImage = onOpenImage,
            onLongPressImage = onLongPressImage,
            modifier = modifier,
        )

        ArticleBodyBlock.Divider -> DividerBlockView(modifier = modifier)

        is ArticleBodyBlock.ImageBlock -> ImageBlockView(
            block = block,
            onOpenLink = onOpenLink,
            onOpenImage = onOpenImage,
            onLongPressImage = onLongPressImage,
            modifier = modifier,
        )

        is ArticleBodyBlock.CodeBlock -> CodeBlockView(
            block = block,
            bodyTextStyle = bodyTextStyle,
            onCodeCopied = onCodeCopied,
            modifier = modifier,
        )

        is ArticleBodyBlock.SimpleTable -> SimpleTableView(
            block = block,
            onOpenLink = onOpenLink,
            onOpenFootnote = onOpenFootnote,
            modifier = modifier,
        )

        is ArticleBodyBlock.ComplexTable -> ComplexTableCardView(
            block = block,
            onOpenComplexTable = { onOpenComplexTable(block) },
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeadingBlockView(
    block: ArticleBodyBlock.Heading,
    fontFamily: FontFamily?,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val baseStyle = when (block.level) {
        1 -> typography.headlineSmall
        2 -> typography.titleLarge
        3 -> typography.titleMediumEmphasized
        else -> typography.titleMedium
    }
    val style = (if (fontFamily != null) baseStyle.copy(fontFamily = fontFamily) else baseStyle)
        .copy(lineBreak = LineBreak.Simple)
    val annotated = rememberRichTextAnnotatedString(
        richText = block.text,
        onOpenLink = onOpenLink,
        onOpenFootnote = onOpenFootnote,
    )
    SelectionContainer(modifier = modifier.fillMaxWidth()) {
        Text(
            text = annotated,
            style = style,
            color = colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .semantics { heading() },
        )
    }
}

@Composable
private fun ParagraphGroupView(
    block: ArticleBodyBlock.ParagraphGroup,
    bodyTextStyle: TextStyle,
    textColor: Color,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    SelectionContainer(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            block.paragraphs.forEach { paragraph ->
                val annotated = rememberRichTextAnnotatedString(
                    richText = paragraph,
                    onOpenLink = onOpenLink,
                    onOpenFootnote = onOpenFootnote,
                )
                Text(
                    text = annotated,
                    style = bodyTextStyle.copy(lineBreak = LineBreak.Simple),
                    color = textColor,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun BlockquoteView(
    block: ArticleBodyBlock.Blockquote,
    bodyTextStyle: TextStyle,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    onCodeCopied: () -> Unit,
    onOpenComplexTable: (ArticleBodyBlock.ComplexTable) -> Unit,
    onOpenImage: (Int) -> Unit,
    onLongPressImage: (ArticleBodyBlock.ImageBlock) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val stripeColor = colorScheme.primary
    val quoteTextStyle = bodyTextStyle.copy(
        fontSize = bodyTextStyle.fontSize * 0.96f,
        lineHeight = bodyTextStyle.lineHeight * 0.96f,
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BlockquoteShape,
        color = colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val stripeWidth = 3.5.dp.toPx()
                    drawRect(
                        color = stripeColor,
                        topLeft = Offset.Zero,
                        size = Size(width = stripeWidth, height = size.height),
                    )
                }
                .padding(start = 18.dp, top = 12.dp, end = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            block.blocks.forEach { child ->
                ArticleBodyBlockView(
                    block = child,
                    bodyTextStyle = quoteTextStyle,
                    textColor = colorScheme.onSurfaceVariant,
                    onOpenLink = onOpenLink,
                    onOpenFootnote = onOpenFootnote,
                    onCodeCopied = onCodeCopied,
                    onOpenComplexTable = onOpenComplexTable,
                    onOpenImage = onOpenImage,
                    onLongPressImage = onLongPressImage,
                )
            }
        }
    }
}

@Composable
private fun ListBlockView(
    block: ArticleBodyBlock.ListBlock,
    bodyTextStyle: TextStyle,
    textColor: Color,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    onOpenImage: (Int) -> Unit,
    onLongPressImage: (ArticleBodyBlock.ImageBlock) -> Unit,
    modifier: Modifier = Modifier,
    depth: Int = 0,
) {
    val colorScheme = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (depth * 14).dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            block.items.forEachIndexed { index, item ->
                val marker = if (block.ordered) {
                    "${block.startIndex + index}."
                } else {
                    "•"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = marker,
                        style = bodyTextStyle.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colorScheme.primary,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item.paragraphs.forEach { paragraph ->
                            val annotated = rememberRichTextAnnotatedString(
                                richText = paragraph,
                                onOpenLink = onOpenLink,
                                onOpenFootnote = onOpenFootnote,
                            )
                            Text(
                                text = annotated,
                                style = bodyTextStyle,
                                color = textColor,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item.images.forEach { imageBlock ->
                            ImageBlockView(
                                block = imageBlock,
                                onOpenLink = onOpenLink,
                                onOpenImage = onOpenImage,
                                onLongPressImage = onLongPressImage,
                            )
                        }
                        item.nestedLists.forEach { nested ->
                            ListBlockView(
                                block = nested,
                                bodyTextStyle = bodyTextStyle,
                                textColor = textColor,
                                onOpenLink = onOpenLink,
                                onOpenFootnote = onOpenFootnote,
                                onOpenImage = onOpenImage,
                                onLongPressImage = onLongPressImage,
                                depth = depth + 1,
                            )
                        }
                    }
                }
            }
        }
    }

    if (depth == 0) {
        SelectionContainer(modifier = modifier.fillMaxWidth()) {
            content()
        }
    } else {
        content()
    }
}

@Composable
private fun DividerBlockView(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        HorizontalDivider(
            modifier = Modifier.fillMaxWidth(0.45f),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

private enum class ArticleImageLoadState {
    LOADING,
    LOADED,
    BLOCKED_METERED,
    FAILED,
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImageBlockView(
    block: ArticleBodyBlock.ImageBlock,
    onOpenLink: (String) -> Unit,
    onOpenImage: (Int) -> Unit,
    onLongPressImage: (ArticleBodyBlock.ImageBlock) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val imagePolicy = LocalImageLoadingPolicy.current
    val reduceMotion = LocalReduceMotion.current
    var allowMeteredBypass by remember(block.imageUrl) { mutableStateOf(false) }
    val effectiveBlockRemote = imagePolicy.shouldBlockRemoteArticleImages && !allowMeteredBypass
    var loadState by remember(block.imageUrl, effectiveBlockRemote) {
        mutableStateOf(ArticleImageLoadState.LOADING)
    }
    var intrinsicSize by remember(block.imageUrl) { mutableStateOf<IntSize?>(null) }

    val isRegularImage = ImageViewerZoomMath.isRegularArticleImage(
        declaredWidthPx = block.widthPx,
        declaredHeightPx = block.heightPx,
        intrinsicWidthPx = intrinsicSize?.width,
        intrinsicHeightPx = intrinsicSize?.height,
        density = density,
    )

    if (loadState == ArticleImageLoadState.FAILED && block.caption.isNullOrBlank()) {
        return
    }

    val imageRequest = remember(context, block.imageUrl, imagePolicy, allowMeteredBypass, reduceMotion) {
        buildArticleImageRequest(
            context = context,
            imageUrl = block.imageUrl,
            policy = imagePolicy,
            bypassMeteredBlock = allowMeteredBypass,
            freezeAnimatedFirstFrame = reduceMotion,
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (loadState) {
            ArticleImageLoadState.BLOCKED_METERED -> {
                MeteredImagePlaceholderCard(
                    altText = block.alt,
                    onLoadClick = { allowMeteredBypass = true },
                )
            }

            ArticleImageLoadState.FAILED -> Unit

            ArticleImageLoadState.LOADING,
            ArticleImageLoadState.LOADED,
            -> {
                val onImageSuccess: (coil3.compose.AsyncImagePainter.State.Success) -> Unit = { success ->
                    val img = success.result.image
                    if (img.width > 0 && img.height > 0) {
                        intrinsicSize = IntSize(img.width, img.height)
                    }
                    loadState = ArticleImageLoadState.LOADED
                }
                val onImageError: (coil3.compose.AsyncImagePainter.State.Error) -> Unit = {
                    loadState = if (effectiveBlockRemote) {
                        ArticleImageLoadState.BLOCKED_METERED
                    } else {
                        ArticleImageLoadState.FAILED
                    }
                }
                if (isRegularImage && block.galleryIndex >= 0) {
                    val declaredAspect = if (intrinsicSize == null &&
                        block.widthPx != null &&
                        block.heightPx != null &&
                        block.widthPx > 0 &&
                        block.heightPx > 0
                    ) {
                        (block.widthPx.toFloat() / block.heightPx.toFloat()).coerceIn(0.25f, 4f)
                    } else {
                        null
                    }
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = block.alt ?: block.caption,
                        contentScale = ContentScale.FillWidth,
                        onSuccess = onImageSuccess,
                        onError = onImageError,
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { if (declaredAspect != null) it.aspectRatio(declaredAspect) else it }
                            .clip(ImageShape)
                            .background(colorScheme.surfaceContainerLow)
                            .combinedClickable(
                                onClick = { onOpenImage(block.galleryIndex) },
                                onLongClick = { onLongPressImage(block) },
                            ),
                    )
                } else {
                    val maxWidthDp = (block.widthPx ?: 119).coerceIn(24, 119).dp
                    val targetUrl = block.linkUrl
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = if (targetUrl != null) {
                            Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clickable { onOpenLink(targetUrl) }
                        } else {
                            Modifier
                        },
                    ) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = block.alt ?: block.caption,
                            contentScale = ContentScale.Fit,
                            onSuccess = onImageSuccess,
                            onError = onImageError,
                            modifier = Modifier
                                .widthIn(max = maxWidthDp)
                                .clip(ImageShape),
                        )
                    }
                }
            }
        }
        val caption = block.caption
        if (!caption.isNullOrBlank()) {
            Text(
                text = insertUrlSoftBreaks(caption),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MeteredImagePlaceholderCard(
    altText: String?,
    onLoadClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        onClick = onLoadClick,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp),
        shape = ImageShape,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_image),
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = altText?.trim()?.takeIf { it.isNotEmpty() }
                        ?: stringResource(R.string.reader_image_metered_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.reader_image_metered_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CodeBlockView(
    block: ArticleBodyBlock.CodeBlock,
    bodyTextStyle: TextStyle,
    onCodeCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(block.code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val copyButtonContainerColor by animateColorAsState(
        targetValue = if (copied) {
            colorScheme.primaryContainer
        } else {
            colorScheme.surfaceContainerLow
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "codeCopyBg",
    )
    val copyButtonContentColor by animateColorAsState(
        targetValue = if (copied) {
            colorScheme.onPrimaryContainer
        } else {
            colorScheme.onSurface
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "codeCopyContent",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CodeCardShape,
        color = colorScheme.surfaceContainerHighest,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 2.dp, end = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = block.language?.uppercase() ?: stringResource(R.string.reader_code_default_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )

                Surface(
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(
                                ClipEntry(ClipData.newPlainText("code", block.code)),
                            )
                            copied = true
                            onCodeCopied()
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = copyButtonContainerColor,
                    contentColor = copyButtonContentColor,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painter = painterResource(
                                id = if (copied) R.drawable.ic_check else R.drawable.ic_content_copy,
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(
                                if (copied) R.string.reader_action_copied else R.string.reader_action_copy_code,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = colorScheme.outlineVariant,
            )

            SelectionContainer {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = block.code,
                        style = bodyTextStyle.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = bodyTextStyle.fontSize * 0.875f,
                            lineHeight = bodyTextStyle.fontSize * 1.4f,
                        ),
                        color = colorScheme.onSurface,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun SimpleTableView(
    block: ArticleBodyBlock.SimpleTable,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val cellStyle = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Simple)
    val headerStyle = MaterialTheme.typography.labelLarge.copy(
        fontWeight = FontWeight.SemiBold,
        lineBreak = LineBreak.Simple,
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SimpleTableShape,
        color = colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (block.headers.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .background(colorScheme.surfaceContainerLow),
                    ) {
                        block.headers.forEach { cell ->
                            val annotated = rememberRichTextAnnotatedString(
                                richText = cell,
                                onOpenLink = onOpenLink,
                                onOpenFootnote = onOpenFootnote,
                            )
                            Text(
                                text = annotated,
                                style = headerStyle,
                                color = colorScheme.onSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                            )
                        }
                    }
                    if (block.rows.isNotEmpty()) {
                        HorizontalDivider(thickness = 1.dp, color = colorScheme.outlineVariant)
                    }
                }

                block.rows.forEachIndexed { rowIndex, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        row.forEach { cell ->
                            val annotated = rememberRichTextAnnotatedString(
                                richText = cell,
                                onOpenLink = onOpenLink,
                                onOpenFootnote = onOpenFootnote,
                            )
                            Text(
                                text = annotated,
                                style = cellStyle,
                                color = colorScheme.onSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (rowIndex < block.rows.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ComplexTableCardView(
    block: ArticleBodyBlock.ComplexTable,
    onOpenComplexTable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val summary = formatComplexTableSummary(block)

    Surface(
        onClick = onOpenComplexTable,
        modifier = modifier.fillMaxWidth(),
        shape = CodeCardShape,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_table_chart),
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = block.caption ?: stringResource(R.string.reader_complex_table_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.reader_action_view_table),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(PaddingValues(horizontal = 14.dp, vertical = 8.dp)),
                )
            }
        }
    }
}

@Composable
internal fun rememberRichTextAnnotatedString(
    richText: RichText,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
): AnnotatedString {
    val colorScheme = MaterialTheme.colorScheme
    val currentOnOpenLink by rememberUpdatedState(onOpenLink)
    val currentOnOpenFootnote by rememberUpdatedState(onOpenFootnote)
    return remember(richText, colorScheme) {
        buildRichTextAnnotatedString(
            richText = richText,
            colorScheme = colorScheme,
            onOpenLink = { url -> currentOnOpenLink(url) },
            onOpenFootnote = { id -> currentOnOpenFootnote(id) },
        )
    }
}

private fun buildRichTextAnnotatedString(
    richText: RichText,
    colorScheme: ColorScheme,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    append(richText.text)
    val length = richText.text.length
    for (span in richText.spans) {
        val start = span.start.coerceIn(0, length)
        val end = span.end.coerceIn(0, length)
        if (start >= end) continue

        when (span) {
            is InlineSpan.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
            is InlineSpan.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
            is InlineSpan.Underline -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
            is InlineSpan.Strikethrough -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, end)
            is InlineSpan.Code -> addStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 0.875.em,
                    background = colorScheme.surfaceContainerHigh,
                    color = colorScheme.onSurface,
                ),
                start,
                end,
            )

            is InlineSpan.Superscript -> addStyle(
                SpanStyle(
                    baselineShift = BaselineShift.Superscript,
                    fontSize = 0.75.em,
                ),
                start,
                end,
            )

            is InlineSpan.Subscript -> addStyle(
                SpanStyle(
                    baselineShift = BaselineShift.Subscript,
                    fontSize = 0.75.em,
                ),
                start,
                end,
            )

            is InlineSpan.Mark -> addStyle(
                SpanStyle(
                    background = colorScheme.tertiaryContainer,
                    color = colorScheme.onTertiaryContainer,
                ),
                start,
                end,
            )

            is InlineSpan.Link -> addLink(
                clickable = LinkAnnotation.Clickable(
                    tag = "link:${span.url}",
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = colorScheme.primary,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                    linkInteractionListener = { onOpenLink(span.url) },
                ),
                start = start,
                end = end,
            )

            is InlineSpan.FootnoteRef -> addLink(
                clickable = LinkAnnotation.Clickable(
                    tag = "footnote:${span.footnoteId}",
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = colorScheme.onPrimaryContainer,
                            background = colorScheme.primaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 0.75.em,
                            baselineShift = BaselineShift.Superscript,
                        ),
                    ),
                    linkInteractionListener = { onOpenFootnote(span.footnoteId) },
                ),
                start = start,
                end = end,
            )
        }
    }
}

private val BlockquoteShape = RoundedCornerShape(14.dp)
private val ImageShape = RoundedCornerShape(14.dp)
private val CodeCardShape = RoundedCornerShape(16.dp)
private val SimpleTableShape = RoundedCornerShape(14.dp)
