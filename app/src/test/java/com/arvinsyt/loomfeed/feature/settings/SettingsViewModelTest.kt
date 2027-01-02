package com.arvinsyt.loomfeed.feature.settings

import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.ImageCacheManager
import com.arvinsyt.loomfeed.core.model.OpmlExportErrorCode
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ThemeMode
import java.io.ByteArrayOutputStream
import java.io.IOException
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.RecordedScheduleAction
import com.arvinsyt.loomfeed.testing.RecordingBackgroundSyncScheduler
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import com.arvinsyt.loomfeed.testing.sampleArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun appearanceAndReadingSettings_persistAndStayBidirectionallyConsistentWithReaderThemeQuickToggle() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
        )
        val viewModel = SettingsViewModel(
            userPreferencesRepository = container.userPreferencesRepository,
            feedRepository = container.feedRepository,
            imageCacheManager = container.imageCacheManager,
            opmlTransferCoordinator = container.opmlTransferCoordinator,
            supportsDynamicColor = true,
            versionName = "1.0.0",
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        // Settings sets DARK + AMOLED -> Reader quick toggle reflects AMOLED_BLACK
        viewModel.setThemeMode(ThemeMode.DARK)
        viewModel.setUseAmoledBlack(true)
        viewModel.setUseDynamicColor(false)
        runCurrent()

        assertEquals(ThemeMode.DARK, viewModel.uiState.value.preferences.themeMode)
        assertTrue(viewModel.uiState.value.preferences.useAmoledBlack)
        assertFalse(viewModel.uiState.value.preferences.useDynamicColor)
        assertEquals(ReaderThemeOption.AMOLED_BLACK, viewModel.uiState.value.preferences.activeReaderThemeOption)

        // Reader quick toggle selects SYSTEM -> preserves useAmoledBlack = true
        container.userPreferencesRepository.selectReaderThemeOption(ReaderThemeOption.SYSTEM)
        runCurrent()
        assertEquals(ThemeMode.SYSTEM, viewModel.uiState.value.preferences.themeMode)
        assertTrue(viewModel.uiState.value.preferences.useAmoledBlack)
        assertEquals(ReaderThemeOption.SYSTEM, viewModel.uiState.value.preferences.activeReaderThemeOption)

        // Reader quick toggle selects DARK -> sets DARK + useAmoledBlack = false
        container.userPreferencesRepository.selectReaderThemeOption(ReaderThemeOption.DARK)
        runCurrent()
        assertEquals(ThemeMode.DARK, viewModel.uiState.value.preferences.themeMode)
        assertFalse(viewModel.uiState.value.preferences.useAmoledBlack)

        // Reading & browser group mutations
        viewModel.setReaderFontSizeSp(18)
        viewModel.setReaderLineHeight(1.9f)
        viewModel.setReaderFontFamily(ReaderFontFamily.SERIF)
        viewModel.setOpenLinksInCustomTabs(false)
        runCurrent()

        val prefs = viewModel.uiState.value.preferences
        assertEquals(18, prefs.readerFontSizeSp)
        assertEquals(1.9f, prefs.readerLineHeight, 0.001f)
        assertEquals(ReaderFontFamily.SERIF, prefs.readerFontFamily)
        assertFalse(prefs.openLinksInCustomTabs)

        collector.cancel()
    }

    @Test
    fun syncWifiOnlyAndOpmlExport_reflectBackgroundSyncAndActiveFeedPreconditions() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val local = InMemoryFeedLocalDataSource()
        val scheduler = RecordingBackgroundSyncScheduler()
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
            backgroundSyncScheduler = scheduler,
        )
        val viewModel = SettingsViewModel(
            userPreferencesRepository = container.userPreferencesRepository,
            feedRepository = container.feedRepository,
            imageCacheManager = container.imageCacheManager,
            opmlTransferCoordinator = container.opmlTransferCoordinator,
            supportsDynamicColor = false,
            versionName = "1.0.0",
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        assertFalse(viewModel.uiState.value.supportsDynamicColor)
        assertTrue(viewModel.uiState.value.isSyncWifiOnlyEnabled)
        assertFalse(viewModel.uiState.value.canExportOpml)

        // Turning off background sync disables syncWifiOnly toggle and ignores mutations
        viewModel.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        runCurrent()
        assertFalse(viewModel.uiState.value.isSyncWifiOnlyEnabled)
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
        scheduler.clear()
        viewModel.setSyncWifiOnly(true)
        runCurrent()
        assertFalse(viewModel.uiState.value.preferences.syncWifiOnly)
        assertTrue(scheduler.actions.isEmpty())

        // Re-enabling background sync with 0 active feeds stays cancelled (never schedules)
        viewModel.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_4)
        runCurrent()
        assertTrue(viewModel.uiState.value.isSyncWifiOnlyEnabled)
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
        scheduler.clear()
        viewModel.setSyncWifiOnly(true)
        viewModel.setLoadImagesWifiOnly(true)
        runCurrent()
        assertTrue(viewModel.uiState.value.preferences.syncWifiOnly)
        assertTrue(viewModel.uiState.value.preferences.loadImagesWifiOnly)
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
        scheduler.clear()

        // Export OPML with 0 feeds does not open stream and reports NO_ACTIVE_FEEDS
        val emptyOutput = ByteArrayOutputStream()
        viewModel.exportOpml { emptyOutput }
        runCurrent()
        val noFeedsMessage = viewModel.uiState.value.pendingMessage as SettingsSnackbarMessage.OpmlExportFailed
        assertEquals(OpmlExportErrorCode.NO_ACTIVE_FEEDS, noFeedsMessage.code)
        assertEquals(0, emptyOutput.size())
        viewModel.onMessageShown(noFeedsMessage.id)

        local.insertFeed(
            Feed(
                canonicalUrl = "https://export.example.com/feed.xml",
                remoteTitle = "导出源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        runCurrent()
        assertTrue(viewModel.uiState.value.canExportOpml)

        // Updating interval & Wi-Fi toggle once an active feed exists emits UPDATE
        viewModel.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_12)
        viewModel.setSyncWifiOnly(false)
        runCurrent()
        assertEquals(
            listOf(
                RecordedScheduleAction.Update(BackgroundSyncInterval.HOURS_12, wifiOnly = true),
                RecordedScheduleAction.Update(BackgroundSyncInterval.HOURS_12, wifiOnly = false),
            ),
            scheduler.actions,
        )

        val exportedOutput = ByteArrayOutputStream()
        viewModel.exportOpml { exportedOutput }
        runCurrent()
        val exportedMessage = viewModel.uiState.value.pendingMessage as SettingsSnackbarMessage.OpmlExported
        assertEquals(1, exportedMessage.feedCount)
        assertTrue(exportedOutput.toString(Charsets.UTF_8.name()).contains("https://export.example.com/feed.xml"))

        viewModel.onMessageShown(exportedMessage.id)
        viewModel.exportOpml { throw IOException("Disk full") }
        runCurrent()
        val failedMessage = viewModel.uiState.value.pendingMessage as SettingsSnackbarMessage.OpmlExportFailed
        assertEquals(OpmlExportErrorCode.WRITE_FAILED, failedMessage.code)

        // Even on a fresh ViewModel before uiState's WhileSubscribed flow is collected
        // (e.g. Activity recreation right when SAF CreateDocument returns), exportOpml still succeeds.
        val recreatedViewModel = SettingsViewModel(
            userPreferencesRepository = container.userPreferencesRepository,
            feedRepository = container.feedRepository,
            imageCacheManager = container.imageCacheManager,
            opmlTransferCoordinator = container.opmlTransferCoordinator,
            supportsDynamicColor = false,
            versionName = "1.0.0",
        )
        val recreatedOutput = ByteArrayOutputStream()
        recreatedViewModel.exportOpml { recreatedOutput }
        runCurrent()
        assertTrue(recreatedOutput.toString(Charsets.UTF_8.name()).contains("https://export.example.com/feed.xml"))

        collector.cancel()
    }

    @Test
    fun shorteningRetentionPolicy_requiresConfirmationThenImmediatelyRunsCleanupAndRecordsTimestamp() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val now = Instant.parse("2026-12-30T12:00:00Z")
        val clock = FakeClock(now)
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://shorten.example.com/feed.xml",
                remoteTitle = "缩短清理源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val nowMs = now.toEpochMilli()
        val dayMs = 86_400_000L
        local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "10天前已读",
                    effectiveDate = nowMs - 15 * dayMs,
                    isRead = true,
                    readAt = nowMs - 10 * dayMs,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "3天前已读",
                    effectiveDate = nowMs - 5 * dayMs,
                    isRead = true,
                    readAt = nowMs - 3 * dayMs,
                ),
            ),
        )

        val viewModel = SettingsViewModel(
            userPreferencesRepository = container.userPreferencesRepository,
            feedRepository = container.feedRepository,
            imageCacheManager = container.imageCacheManager,
            opmlTransferCoordinator = container.opmlTransferCoordinator,
            supportsDynamicColor = true,
            versionName = "1.0.0",
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        // Default is DAYS_30; lengthening to DAYS_90 persists immediately without dialog or cleanup
        viewModel.selectReadRetentionPolicy(ReadRetentionPolicy.DAYS_90)
        runCurrent()
        assertNull(viewModel.uiState.value.pendingShortenRetentionPolicy)
        assertEquals(ReadRetentionPolicy.DAYS_90, viewModel.uiState.value.preferences.readRetentionPolicy)
        assertEquals(2, local.snapshotArticles().size)

        // Shortening to DAYS_7 opens confirmation dialog without changing policy yet
        viewModel.selectReadRetentionPolicy(ReadRetentionPolicy.DAYS_7)
        runCurrent()
        assertEquals(ReadRetentionPolicy.DAYS_7, viewModel.uiState.value.pendingShortenRetentionPolicy)
        assertEquals(ReadRetentionPolicy.DAYS_90, viewModel.uiState.value.preferences.readRetentionPolicy)

        // Confirming persists DAYS_7, purges the 10-day-old article, records cleanup time, and emits snackbar
        viewModel.confirmShortenRetentionPolicy()
        runCurrent()
        assertNull(viewModel.uiState.value.pendingShortenRetentionPolicy)
        assertEquals(ReadRetentionPolicy.DAYS_7, viewModel.uiState.value.preferences.readRetentionPolicy)
        assertEquals(nowMs, viewModel.uiState.value.preferences.lastCleanupAtEpochMillis)
        assertEquals(1, local.snapshotArticles().size)
        val msg = viewModel.uiState.value.pendingMessage as SettingsSnackbarMessage.RetentionCleanupCompleted
        assertEquals(1, msg.purgedCount)

        collector.cancel()
    }

    @Test
    fun clearImageCache_requiresConfirmAndRefreshesDisplayedCacheSize() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        var currentCacheSize = 12_500_000L
        var clearCalls = 0
        val fakeCacheManager = object : ImageCacheManager {
            override suspend fun getArticleImageCacheSizeBytes(): Long = currentCacheSize

            override suspend fun clearArticleImageCache(): Boolean {
                clearCalls += 1
                currentCacheSize = 0L
                return true
            }
        }
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            imageCacheManager = fakeCacheManager,
        )
        val viewModel = SettingsViewModel(
            userPreferencesRepository = container.userPreferencesRepository,
            feedRepository = container.feedRepository,
            imageCacheManager = fakeCacheManager,
            opmlTransferCoordinator = container.opmlTransferCoordinator,
            supportsDynamicColor = true,
            versionName = "1.0.0",
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        assertEquals(12_500_000L, viewModel.uiState.value.imageCacheSizeBytes)

        viewModel.requestClearImageCache()
        runCurrent()
        assertTrue(viewModel.uiState.value.showClearImageCacheConfirm)
        assertEquals(0, clearCalls)

        viewModel.confirmClearImageCache()
        runCurrent()
        assertFalse(viewModel.uiState.value.showClearImageCacheConfirm)
        assertEquals(1, clearCalls)
        assertEquals(0L, viewModel.uiState.value.imageCacheSizeBytes)
        assertTrue(viewModel.uiState.value.pendingMessage is SettingsSnackbarMessage.ImageCacheCleared)

        collector.cancel()
    }
}
