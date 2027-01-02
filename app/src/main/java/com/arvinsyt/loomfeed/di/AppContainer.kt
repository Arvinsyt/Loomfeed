package com.arvinsyt.loomfeed.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.work.WorkManager
import coil3.SingletonImageLoader
import com.arvinsyt.loomfeed.BuildConfig
import com.arvinsyt.loomfeed.core.data.BackgroundSyncCoordinator
import com.arvinsyt.loomfeed.core.data.BackgroundSyncScheduler
import com.arvinsyt.loomfeed.core.data.DefaultFeedRepository
import com.arvinsyt.loomfeed.core.data.DefaultOpmlTransferCoordinator
import com.arvinsyt.loomfeed.core.data.DefaultUserPreferencesRepository
import com.arvinsyt.loomfeed.core.data.FeedDiscoveryCoordinator
import com.arvinsyt.loomfeed.core.data.FeedLocalDataSource
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.data.OpmlTransferCoordinator
import com.arvinsyt.loomfeed.core.data.RequestConcurrencyLimiter
import com.arvinsyt.loomfeed.core.data.RoomFeedLocalDataSource
import com.arvinsyt.loomfeed.core.data.SyncCoordinator
import com.arvinsyt.loomfeed.core.data.UserPreferencesRepository
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.datastore.LoomfeedPreferencesDataStoreFactory
import com.arvinsyt.loomfeed.core.datastore.UserPreferencesDataSource
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.feed.OpmlParser
import com.arvinsyt.loomfeed.core.feed.XmlPullParserFactory
import com.arvinsyt.loomfeed.core.model.ArticleImageExporter
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.ImageCacheManager
import com.arvinsyt.loomfeed.core.model.SystemClock
import com.arvinsyt.loomfeed.core.network.ConnectivityNetworkMonitor
import com.arvinsyt.loomfeed.core.network.DiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.core.network.OkHttpDiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.OkHttpFeedFetcher
import com.arvinsyt.loomfeed.core.ui.CoilDiskCacheImageFileStore
import com.arvinsyt.loomfeed.core.ui.CoilImageCacheManager
import com.arvinsyt.loomfeed.core.ui.FileProviderShareImageLauncher
import com.arvinsyt.loomfeed.core.ui.MediaStoreGalleryImageSink
import com.arvinsyt.loomfeed.core.ui.RawByteArticleImageExporter
import com.arvinsyt.loomfeed.core.work.WorkManagerSyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

interface AppContainer {
    val clock: Clock
    val dispatcherProvider: DispatcherProvider
    val networkMonitor: NetworkMonitor
    val xmlPullParserFactory: XmlPullParserFactory
    val httpClient: OkHttpClient
    val coilHttpClient: OkHttpClient
    val preferencesDataStore: DataStore<Preferences>
    val userPreferencesRepository: UserPreferencesRepository
    val articleBodyParser: ArticleBodyParser
    val articleImageExporter: ArticleImageExporter
    val imageCacheManager: ImageCacheManager
    val feedRepository: FeedRepository
    val backgroundSyncCoordinator: BackgroundSyncCoordinator
    val opmlTransferCoordinator: OpmlTransferCoordinator

    fun scheduleStartupIdleMaintenance()
}

class DefaultAppContainer(
    context: Context,
    override val clock: Clock = SystemClock(),
    override val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) : AppContainer {

    private val appContext = context.applicationContext
    private val maintenanceScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    }
    private val startupIdleScheduled = AtomicBoolean(false)

    override val networkMonitor: NetworkMonitor by lazy {
        ConnectivityNetworkMonitor(appContext)
    }

    override val xmlPullParserFactory: XmlPullParserFactory by lazy {
        AndroidXmlPullParserFactory()
    }

    override val httpClient: OkHttpClient by lazy {
        LoomfeedHttpClientFactory.createBaseClient(BuildConfig.VERSION_NAME)
    }

    override val coilHttpClient: OkHttpClient by lazy {
        LoomfeedHttpClientFactory.createCoilClient(httpClient)
    }

    override val preferencesDataStore: DataStore<Preferences> by lazy {
        LoomfeedPreferencesDataStoreFactory.create(appContext, dispatcherProvider)
    }

    override val userPreferencesRepository: UserPreferencesRepository by lazy {
        DefaultUserPreferencesRepository(
            dataSource = UserPreferencesDataSource(preferencesDataStore),
            clock = clock,
            onBackgroundSyncSettingsChanged = {
                backgroundSyncCoordinator.onSyncSettingsChanged()
            },
        )
    }

    val database: LoomfeedDatabase by lazy {
        LoomfeedDatabase.create(appContext, dispatcherProvider)
    }

    private val concurrencyLimiter: RequestConcurrencyLimiter by lazy {
        RequestConcurrencyLimiter()
    }

    private val feedFetcher: FeedFetcher by lazy {
        OkHttpFeedFetcher(
            httpClient = httpClient,
            dispatcherProvider = dispatcherProvider,
        )
    }

    private val discoveryFetcher: DiscoveryFetcher by lazy {
        OkHttpDiscoveryFetcher(
            httpClient = httpClient,
            dispatcherProvider = dispatcherProvider,
        )
    }

    private val feedParser: FeedParser by lazy {
        FeedParser(xmlPullParserFactory)
    }

    private val opmlParser: OpmlParser by lazy {
        OpmlParser(xmlPullParserFactory)
    }

    override val articleBodyParser: ArticleBodyParser by lazy {
        ArticleBodyParser(dispatcherProvider = dispatcherProvider)
    }

    override val articleImageExporter: ArticleImageExporter by lazy {
        RawByteArticleImageExporter(
            cachedImageFileStore = CoilDiskCacheImageFileStore(
                imageLoaderProvider = { SingletonImageLoader.get(appContext) },
                dispatcherProvider = dispatcherProvider,
            ),
            galleryImageSink = MediaStoreGalleryImageSink(
                context = appContext,
                dispatcherProvider = dispatcherProvider,
            ),
            shareImageLauncher = FileProviderShareImageLauncher(
                context = appContext,
                dispatcherProvider = dispatcherProvider,
            ),
            clock = clock,
            dispatcherProvider = dispatcherProvider,
        )
    }

    override val imageCacheManager: ImageCacheManager by lazy {
        CoilImageCacheManager(
            articleImageLoaderProvider = { SingletonImageLoader.get(appContext) },
            dispatcherProvider = dispatcherProvider,
        )
    }

    private val feedLocalDataSource: FeedLocalDataSource by lazy {
        RoomFeedLocalDataSource(database)
    }

    val syncCoordinator: SyncCoordinator by lazy {
        SyncCoordinator(
            localDataSource = feedLocalDataSource,
            feedFetcher = feedFetcher,
            feedParser = feedParser,
            networkMonitor = networkMonitor,
            clock = clock,
            dispatcherProvider = dispatcherProvider,
            concurrencyLimiter = concurrencyLimiter,
        )
    }

    val feedDiscoveryCoordinator: FeedDiscoveryCoordinator by lazy {
        FeedDiscoveryCoordinator(
            localDataSource = feedLocalDataSource,
            discoveryFetcher = discoveryFetcher,
            feedParser = feedParser,
            syncCoordinator = syncCoordinator,
            networkMonitor = networkMonitor,
            dispatcherProvider = dispatcherProvider,
            concurrencyLimiter = concurrencyLimiter,
        )
    }

    override val feedRepository: FeedRepository by lazy {
        DefaultFeedRepository(
            localDataSource = feedLocalDataSource,
            syncCoordinator = syncCoordinator,
            discoveryCoordinator = feedDiscoveryCoordinator,
            clock = clock,
            onGlobalSyncCompleted = { userPreferencesRepository.recordGlobalSyncNow() },
            onSubscriptionsChanged = { backgroundSyncCoordinator.onSubscriptionsChanged() },
            onManualGlobalSyncCompleted = { result ->
                backgroundSyncCoordinator.onManualGlobalSyncCompleted(result)
            },
        )
    }

    private val backgroundSyncScheduler: BackgroundSyncScheduler by lazy {
        WorkManagerSyncScheduler(WorkManager.getInstance(appContext))
    }

    override val backgroundSyncCoordinator: BackgroundSyncCoordinator by lazy {
        BackgroundSyncCoordinator(
            feedRepository = feedRepository,
            syncCoordinator = syncCoordinator,
            userPreferencesRepository = userPreferencesRepository,
            networkMonitor = networkMonitor,
            scheduler = backgroundSyncScheduler,
            clock = clock,
        )
    }

    override val opmlTransferCoordinator: OpmlTransferCoordinator by lazy {
        DefaultOpmlTransferCoordinator(
            localDataSource = feedLocalDataSource,
            opmlParser = opmlParser,
            syncCoordinator = syncCoordinator,
            networkMonitor = networkMonitor,
            clock = clock,
            dispatcherProvider = dispatcherProvider,
            onSubscriptionsChanged = { backgroundSyncCoordinator.onSubscriptionsChanged() },
        )
    }

    override fun scheduleStartupIdleMaintenance() {
        if (!startupIdleScheduled.compareAndSet(false, true)) return
        maintenanceScope.launch {
            try {
                backgroundSyncCoordinator.onAppStartupIdle()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort startup schedule reconciliation and 24h fallback cleanup.
            }
        }
    }
}
