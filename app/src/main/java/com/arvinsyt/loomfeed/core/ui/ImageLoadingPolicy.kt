package com.arvinsyt.loomfeed.core.ui

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import coil3.decode.BitmapFactoryDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.arvinsyt.loomfeed.core.model.NetworkStatus

@Immutable
data class ImageLoadingPolicy(
    val loadImagesWifiOnly: Boolean = false,
    val networkStatus: NetworkStatus = NetworkStatus.UNMETERED,
) {
    val shouldBlockRemoteArticleImages: Boolean
        get() = loadImagesWifiOnly && networkStatus == NetworkStatus.METERED

    fun networkPolicyForArticleImage(bypassMeteredBlock: Boolean = false): CachePolicy =
        if (shouldBlockRemoteArticleImages && !bypassMeteredBlock) {
            CachePolicy.DISABLED
        } else {
            CachePolicy.ENABLED
        }
}

val LocalImageLoadingPolicy = compositionLocalOf { ImageLoadingPolicy() }

fun buildArticleImageRequest(
    context: Context,
    imageUrl: String,
    policy: ImageLoadingPolicy,
    bypassMeteredBlock: Boolean = false,
    freezeAnimatedFirstFrame: Boolean = false,
): ImageRequest = ImageRequest.Builder(context)
    .data(imageUrl)
    .memoryCachePolicy(CachePolicy.ENABLED)
    .diskCachePolicy(CachePolicy.ENABLED)
    .networkCachePolicy(policy.networkPolicyForArticleImage(bypassMeteredBlock))
    .apply {
        if (freezeAnimatedFirstFrame) {
            // Force static bitmap decode so animated GIF/WebP freezes strictly on frame 0
            // and keep a distinct memory cache key so runtime Reduce Motion toggles never collide.
            decoderFactory(BitmapFactoryDecoder.Factory())
            memoryCacheKeyExtra(FREEZE_FIRST_FRAME_CACHE_EXTRA_KEY, "1")
        }
    }
    .build()

internal const val FREEZE_FIRST_FRAME_CACHE_EXTRA_KEY = "freeze_first_frame"

fun buildFaviconImageRequest(
    context: Context,
    faviconUrl: String,
): ImageRequest = ImageRequest.Builder(context)
    .data(faviconUrl)
    .memoryCachePolicy(CachePolicy.ENABLED)
    .diskCachePolicy(CachePolicy.ENABLED)
    .networkCachePolicy(CachePolicy.ENABLED)
    .build()
