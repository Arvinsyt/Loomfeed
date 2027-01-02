package com.arvinsyt.loomfeed.testing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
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
import com.arvinsyt.loomfeed.core.data.SyncCoordinator
import com.arvinsyt.loomfeed.core.data.UserPreferencesRepository
import com.arvinsyt.loomfeed.core.datastore.UserPreferencesDataSource
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.feed.OpmlParser
import com.arvinsyt.loomfeed.core.feed.XmlPullParserFactory
import com.arvinsyt.loomfeed.core.model.ArticleImageExporter
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.ImageCacheManager
import com.arvinsyt.loomfeed.core.model.ImageSaveResult
import com.arvinsyt.loomfeed.core.model.ImageShareResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.core.network.OkHttpDiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.OkHttpFeedFetcher
import com.arvinsyt.loomfeed.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files

class TestAppContainer(
    override val clock: Clock = FakeClock(),
    override val dispatcherProvider: TestDispatcherProvider = TestDispatcherProvider(),
    override val networkMonitor: NetworkMonitor = FakeNetworkMonitor(),
    override val xmlPullParserFactory: XmlPullParserFactory = KxmlPullParserFactory(),
    override val httpClient: OkHttpClient = LoomfeedHttpClientFactory.createBaseClient("test"),
    override val coilHttpClient: OkHttpClient = LoomfeedHttpClientFactory.createCoilClient(httpClient),
    val feedLocalDataSource: FeedLocalDataSource = InMemoryFeedLocalDataSource(),
    override val articleImageExporter: ArticleImageExporter = object : ArticleImageExporter {
        override suspend fun saveImageToGallery(imageUrl: String): ImageSaveResult = ImageSaveResult.CacheMiss
        override suspend fun shareImage(imageUrl: String): ImageShareResult = ImageShareResult.CacheMiss
    },
    override val imageCacheManager: ImageCacheManager = object : ImageCacheManager {
        override suspend fun getArticleImageCacheSizeBytes(): Long = 0L
        override suspend fun clearArticleImageCache(): Boolean = true
    },
    val backgroundSyncScheduler: BackgroundSyncScheduler = object : BackgroundSyncScheduler {
        override fun ensurePeriodicSyncScheduled(interval: BackgroundSyncInterval, wifiOnly: Boolean) = Unit
        override fun updatePeriodicSyncSchedule(interval: BackgroundSyncInterval, wifiOnly: Boolean) = Unit
        override fun cancelPeriodicSync() = Unit
    },
    private val feedFetcherOverride: FeedFetcher? = null,
    preferencesFile: File? = null,
) : AppContainer {

    override val preferencesDataStore: DataStore<Preferences> by lazy {
        val targetFile = preferencesFile ?: Files.createTempDirectory("loomfeed-test-ds")
            .resolve("user_preferences.preferences_pb")
            .toFile()
            .apply { deleteOnExit() }
        createTestPreferencesDataStore(
            file = targetFile,
            scope = CoroutineScope(dispatcherProvider.io + SupervisorJob()),
        )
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

    private val concurrencyLimiter: RequestConcurrencyLimiter by lazy {
        RequestConcurrencyLimiter()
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

    val syncCoordinator: SyncCoordinator by lazy {
        SyncCoordinator(
            localDataSource = feedLocalDataSource,
            feedFetcher = feedFetcherOverride ?: OkHttpFeedFetcher(httpClient, dispatcherProvider),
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
            discoveryFetcher = OkHttpDiscoveryFetcher(httpClient, dispatcherProvider),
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

    override val opmlTransferCoordinator: DefaultOpmlTransferCoordinator by lazy {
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

    override fun scheduleStartupIdleMaintenance() = Unit
}
