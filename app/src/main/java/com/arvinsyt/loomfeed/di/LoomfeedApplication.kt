package com.arvinsyt.loomfeed.di

import android.app.Application
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.arvinsyt.loomfeed.core.ui.LoomfeedImageLoaders
import com.arvinsyt.loomfeed.core.work.LoomfeedWorkerFactory

class LoomfeedApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    val appContainer: AppContainer by lazy {
        DefaultAppContainer(this)
    }

    val faviconImageLoader: ImageLoader by lazy {
        LoomfeedImageLoaders.createFaviconImageLoader(
            context = this,
            coilHttpClient = appContainer.coilHttpClient,
        )
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                LoomfeedWorkerFactory(
                    backgroundSyncRunnerProvider = { appContainer.backgroundSyncCoordinator },
                ),
            )
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        LoomfeedImageLoaders.createArticleImageLoader(
            context = this,
            coilHttpClient = appContainer.coilHttpClient,
        )
}
