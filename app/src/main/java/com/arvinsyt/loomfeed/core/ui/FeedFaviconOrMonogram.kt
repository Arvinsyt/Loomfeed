package com.arvinsyt.loomfeed.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import java.util.Locale

@Composable
fun FeedFaviconOrMonogram(
    faviconUrl: String?,
    feedDisplayTitle: String,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val context = LocalContext.current
    val faviconImageLoader = LocalFaviconImageLoader.current ?: SingletonImageLoader.get(context)
    var loadFailed by remember(faviconUrl) { mutableStateOf(false) }
    val monogram = remember(feedDisplayTitle) {
        val trimmed = feedDisplayTitle.trim()
        if (trimmed.isEmpty()) {
            "R"
        } else {
            val firstCodePoint = trimmed.codePointAt(0)
            trimmed.substring(0, Character.charCount(firstCodePoint)).uppercase(Locale.ROOT)
        }
    }
    val shape = RoundedCornerShape(if (size >= 24.dp) 6.dp else 4.dp)

    if (!faviconUrl.isNullOrBlank() && !loadFailed) {
        val request = remember(context, faviconUrl) {
            buildFaviconImageRequest(
                context = context,
                faviconUrl = faviconUrl,
            )
        }
        AsyncImage(
            model = request,
            imageLoader = faviconImageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onError = { loadFailed = true },
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        )
    } else {
        val isLargeFont = LocalDensity.current.fontScale > 1.3f
        Box(
            modifier = modifier
                .sizeIn(minWidth = size, minHeight = size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .let { if (isLargeFont) it.padding(horizontal = 3.dp) else it }
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = monogram,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
