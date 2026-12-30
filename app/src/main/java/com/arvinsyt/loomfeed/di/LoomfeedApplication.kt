package com.arvinsyt.loomfeed.di

import android.app.Application
import android.os.Build
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.arvinsyt.loomfeed.core.work.LoomfeedWorkerFactory
import okio.Path.Companion.toOkioPath

class LoomfeedApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    val appContainer: AppContainer by lazy {
        DefaultAppContainer(this)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(LoomfeedWorkerFactory())
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { appContainer.coilHttpClient },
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
                    .directory(cacheDir.resolve(IMAGE_CACHE_DIR).toOkioPath())
                    .maxSizePercent(MAX_IMAGE_CACHE_SPACE_PERCENT)
                    .maximumMaxSizeBytes(MAX_IMAGE_CACHE_BYTES)
                    .build()
            }
            .build()

    private companion object {
        const val IMAGE_CACHE_DIR = "image_cache"
        const val MAX_IMAGE_CACHE_SPACE_PERCENT = 0.05
        const val MAX_IMAGE_CACHE_BYTES = 256L * 1024L * 1024L
    }
}
