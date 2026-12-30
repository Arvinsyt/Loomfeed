package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.datastore.UserPreferencesDataSource
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.createTestPreferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun defaults_matchMvpSpecBaseline() = runTest {
        withRepository { repository, _ ->
            val prefs = repository.preferences.first()
            assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
            assertFalse(prefs.useAmoledBlack)
            assertTrue(prefs.useDynamicColor)
            assertEquals(ReaderThemeOption.SYSTEM, prefs.activeReaderThemeOption)
            assertEquals(16, prefs.readerFontSizeSp)
            assertEquals(1.7f, prefs.readerLineHeight, 0.001f)
            assertEquals(ReaderFontFamily.SANS, prefs.readerFontFamily)
            assertTrue(prefs.openLinksInCustomTabs)
            assertEquals(BackgroundSyncInterval.HOURS_1, prefs.backgroundSyncInterval)
            assertFalse(prefs.syncWifiOnly)
            assertFalse(prefs.loadImagesWifiOnly)
            assertEquals(ReadRetentionPolicy.DAYS_30, prefs.readRetentionPolicy)
            assertNull(prefs.lastGlobalSyncAtEpochMillis)
            assertNull(prefs.lastCleanupAtEpochMillis)
        }
    }

    @Test
    fun readerThemeFourWayOption_followsBidirectionalDualFieldTransitionMatrix() = runTest {
        withRepository { repository, _ ->
            // Start: SYSTEM + useAmoledBlack = true -> highlights SYSTEM
            repository.setThemeMode(ThemeMode.SYSTEM)
            repository.setUseAmoledBlack(true)
            var prefs = repository.preferences.first()
            assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
            assertTrue(prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.SYSTEM, prefs.activeReaderThemeOption)

            // Tap LIGHT -> writes LIGHT only, preserves useAmoledBlack = true
            repository.selectReaderThemeOption(ReaderThemeOption.LIGHT)
            prefs = repository.preferences.first()
            assertEquals(ThemeMode.LIGHT, prefs.themeMode)
            assertTrue("Selecting LIGHT must preserve useAmoledBlack", prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.LIGHT, prefs.activeReaderThemeOption)

            // Tap SYSTEM -> writes SYSTEM only, still preserves useAmoledBlack = true
            repository.selectReaderThemeOption(ReaderThemeOption.SYSTEM)
            prefs = repository.preferences.first()
            assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
            assertTrue("Selecting SYSTEM must preserve useAmoledBlack", prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.SYSTEM, prefs.activeReaderThemeOption)

            // Tap DARK -> writes DARK + useAmoledBlack = false
            repository.selectReaderThemeOption(ReaderThemeOption.DARK)
            prefs = repository.preferences.first()
            assertEquals(ThemeMode.DARK, prefs.themeMode)
            assertFalse("Selecting DARK must set useAmoledBlack = false", prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.DARK, prefs.activeReaderThemeOption)

            // Tap LIGHT from DARK + false -> writes LIGHT, preserves useAmoledBlack = false
            repository.selectReaderThemeOption(ReaderThemeOption.LIGHT)
            prefs = repository.preferences.first()
            assertEquals(ThemeMode.LIGHT, prefs.themeMode)
            assertFalse(prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.LIGHT, prefs.activeReaderThemeOption)

            // Tap AMOLED_BLACK -> writes DARK + useAmoledBlack = true
            repository.selectReaderThemeOption(ReaderThemeOption.AMOLED_BLACK)
            prefs = repository.preferences.first()
            assertEquals(ThemeMode.DARK, prefs.themeMode)
            assertTrue("Selecting AMOLED_BLACK must set useAmoledBlack = true", prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.AMOLED_BLACK, prefs.activeReaderThemeOption)

            // Tap SYSTEM from AMOLED_BLACK -> writes SYSTEM, preserves useAmoledBlack = true
            repository.selectReaderThemeOption(ReaderThemeOption.SYSTEM)
            prefs = repository.preferences.first()
            assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
            assertTrue(prefs.useAmoledBlack)
            assertEquals(ReaderThemeOption.SYSTEM, prefs.activeReaderThemeOption)

            // Settings writes DARK while useAmoledBlack is true -> highlights AMOLED_BLACK
            repository.setThemeMode(ThemeMode.DARK)
            prefs = repository.preferences.first()
            assertEquals(ReaderThemeOption.AMOLED_BLACK, prefs.activeReaderThemeOption)

            // Settings disables useAmoledBlack while DARK -> highlights DARK
            repository.setUseAmoledBlack(false)
            prefs = repository.preferences.first()
            assertEquals(ReaderThemeOption.DARK, prefs.activeReaderThemeOption)
        }
    }

    @Test
    fun allReadingAppearanceSyncAndRetentionPreferences_persistAcrossDataStoreReopen() = runTest {
        val file = File(tempFolder.newFolder("ds-reopen"), "user_preferences.preferences_pb")
        val clock = FakeClock(Instant.ofEpochMilli(1_767_100_000_000L))

        val writerJob = SupervisorJob()
        val writerScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + writerJob)
        try {
            val writerStore = createTestPreferencesDataStore(
                file = file,
                scope = writerScope,
            )
            val writerRepo = DefaultUserPreferencesRepository(
                dataSource = UserPreferencesDataSource(writerStore),
                clock = clock,
            )

            writerRepo.setUseDynamicColor(false)
            writerRepo.selectReaderThemeOption(ReaderThemeOption.AMOLED_BLACK)
            writerRepo.setReaderFontSizeSp(20)
            writerRepo.setReaderLineHeight(1.9f)
            writerRepo.setReaderFontFamily(ReaderFontFamily.SERIF)
            writerRepo.setOpenLinksInCustomTabs(false)
            writerRepo.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_4)
            writerRepo.setSyncWifiOnly(true)
            writerRepo.setLoadImagesWifiOnly(true)
            writerRepo.setReadRetentionPolicy(ReadRetentionPolicy.DAYS_90)
            writerRepo.recordGlobalSyncNow()
            clock.advanceByMillis(12_345L)
            writerRepo.recordCleanupNow()

            // Wait for writes to flush by reading from writerStore
            assertEquals(20, writerRepo.preferences.first().readerFontSizeSp)
        } finally {
            writerJob.cancelAndJoin()
        }

        val readerJob = SupervisorJob()
        val readerScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + readerJob)
        try {
            val readerStore = createTestPreferencesDataStore(
                file = file,
                scope = readerScope,
            )
            val readerRepo = DefaultUserPreferencesRepository(
                dataSource = UserPreferencesDataSource(readerStore),
                clock = clock,
            )

            val persisted = readerRepo.preferences.first()
            assertEquals(ThemeMode.DARK, persisted.themeMode)
            assertTrue(persisted.useAmoledBlack)
            assertFalse(persisted.useDynamicColor)
            assertEquals(ReaderThemeOption.AMOLED_BLACK, persisted.activeReaderThemeOption)
            assertEquals(20, persisted.readerFontSizeSp)
            assertEquals(1.9f, persisted.readerLineHeight, 0.001f)
            assertEquals(ReaderFontFamily.SERIF, persisted.readerFontFamily)
            assertFalse(persisted.openLinksInCustomTabs)
            assertEquals(BackgroundSyncInterval.HOURS_4, persisted.backgroundSyncInterval)
            assertTrue(persisted.syncWifiOnly)
            assertTrue(persisted.loadImagesWifiOnly)
            assertEquals(ReadRetentionPolicy.DAYS_90, persisted.readRetentionPolicy)
            assertEquals(1_767_100_000_000L, persisted.lastGlobalSyncAtEpochMillis)
            assertEquals(1_767_100_012_345L, persisted.lastCleanupAtEpochMillis)
        } finally {
            readerJob.cancelAndJoin()
        }
    }

    @Test
    fun readingTypographySetters_supportAllSpecStopsAndSnapUnexpectedValues() = runTest {
        withRepository { repository, _ ->
            for (size in UserPreferences.SUPPORTED_FONT_SIZES_SP) {
                repository.setReaderFontSizeSp(size)
                assertEquals(size, repository.preferences.first().readerFontSizeSp)
            }
            for (lineHeight in UserPreferences.SUPPORTED_LINE_HEIGHTS) {
                repository.setReaderLineHeight(lineHeight)
                assertEquals(lineHeight, repository.preferences.first().readerLineHeight, 0.001f)
            }

            // Out-of-range / non-stop values snap to nearest spec stop
            repository.setReaderFontSizeSp(10)
            assertEquals(14, repository.preferences.first().readerFontSizeSp)
            repository.setReaderFontSizeSp(28)
            assertEquals(20, repository.preferences.first().readerFontSizeSp)
            repository.setReaderLineHeight(1.62f)
            assertEquals(1.7f, repository.preferences.first().readerLineHeight, 0.001f)
            repository.setReaderLineHeight(Float.NaN)
            assertEquals(1.7f, repository.preferences.first().readerLineHeight, 0.001f)
        }
    }

    private suspend fun TestScope.withRepository(
        block: suspend (UserPreferencesRepository, FakeClock) -> Unit,
    ) {
        val file = File(tempFolder.newFolder(), "user_preferences.preferences_pb")
        val job = SupervisorJob()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + job)
        val clock = FakeClock(Instant.ofEpochMilli(1_767_000_000_000L))
        try {
            val dataStore = createTestPreferencesDataStore(
                file = file,
                scope = scope,
            )
            val repository = DefaultUserPreferencesRepository(
                dataSource = UserPreferencesDataSource(dataStore),
                clock = clock,
            )
            block(repository, clock)
        } finally {
            job.cancelAndJoin()
        }
    }
}
