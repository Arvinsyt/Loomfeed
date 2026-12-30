package com.arvinsyt.loomfeed.core.ui

import android.content.Context
import android.os.Build
import androidx.compose.runtime.compositionLocalOf
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.ImageCacheManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File

object LoomfeedImageLoaders {
    private const val ARTICLE_IMAGE_CACHE_DIR = "image_cache"
    private const val FAVICON_CACHE_DIR = "favicon_cache"
    private const val MAX_ARTICLE_IMAGE_CACHE_SPACE_PERCENT = 0.05
    internal const val MAX_ARTICLE_IMAGE_CACHE_BYTES = 256L * 1024L * 1024L
    internal const val MAX_FAVICON_CACHE_BYTES = 16L * 1024L * 1024L

    fun createArticleImageLoader(
        context: Context,
        coilHttpClient: OkHttpClient,
        cacheRootDir: File = context.cacheDir,
    ): ImageLoader = ImageLoader.Builder(context.applicationContext)
        .components {
            add(
                OkHttpNetworkFetcherFactory(
                    callFactory = { coilHttpClient },
                ),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                add(AnimatedImageDecoder.Factory())
            } else {
                add(GifDecoder.Factory())
            }
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheRootDir.resolve(ARTICLE_IMAGE_CACHE_DIR).toOkioPath())
                .minimumMaxSizeBytes(1L)
                .maxSizePercent(MAX_ARTICLE_IMAGE_CACHE_SPACE_PERCENT)
                .maximumMaxSizeBytes(MAX_ARTICLE_IMAGE_CACHE_BYTES)
                .build()
        }
        .build()

    fun createFaviconImageLoader(
        context: Context,
        coilHttpClient: OkHttpClient,
        cacheRootDir: File = context.cacheDir,
    ): ImageLoader = ImageLoader.Builder(context.applicationContext)
        .components {
            add(
                OkHttpNetworkFetcherFactory(
                    callFactory = { coilHttpClient },
                ),
            )
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheRootDir.resolve(FAVICON_CACHE_DIR).toOkioPath())
                .maxSizeBytes(MAX_FAVICON_CACHE_BYTES)
                .build()
        }
        .build()
}

val LocalFaviconImageLoader = compositionLocalOf<ImageLoader?> { null }

class CoilImageCacheManager(
    private val articleImageLoaderProvider: () -> ImageLoader,
    private val dispatcherProvider: DispatcherProvider,
) : ImageCacheManager {

    override suspend fun getArticleImageCacheSizeBytes(): Long = withContext(dispatcherProvider.io) {
        try {
            articleImageLoaderProvider().diskCache?.size ?: 0L
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            0L
        }
    }

    override suspend fun clearArticleImageCache(): Boolean = withContext(dispatcherProvider.io) {
        try {
            val loader = articleImageLoaderProvider()
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        }
    }
}
