package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.datastore.UserPreferencesDataSource
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setThemeMode(themeMode: ThemeMode)

    suspend fun setUseAmoledBlack(enabled: Boolean)

    suspend fun setUseDynamicColor(enabled: Boolean)

    suspend fun selectReaderThemeOption(option: ReaderThemeOption)

    suspend fun setReaderFontSizeSp(fontSizeSp: Int)

    suspend fun setReaderLineHeight(lineHeight: Float)

    suspend fun setReaderFontFamily(fontFamily: ReaderFontFamily)

    suspend fun setOpenLinksInCustomTabs(enabled: Boolean)

    suspend fun setBackgroundSyncInterval(interval: BackgroundSyncInterval)

    suspend fun setSyncWifiOnly(enabled: Boolean)

    suspend fun setLoadImagesWifiOnly(enabled: Boolean)

    suspend fun setReadRetentionPolicy(policy: ReadRetentionPolicy)

    suspend fun recordGlobalSyncNow()

    suspend fun recordCleanupNow()
}

class DefaultUserPreferencesRepository(
    private val dataSource: UserPreferencesDataSource,
    private val clock: Clock,
    private val onBackgroundSyncSettingsChanged: suspend () -> Unit = {},
) : UserPreferencesRepository {

    override val preferences: Flow<UserPreferences> = dataSource.preferences

    override suspend fun setThemeMode(themeMode: ThemeMode) {
        dataSource.setThemeMode(themeMode)
    }

    override suspend fun setUseAmoledBlack(enabled: Boolean) {
        dataSource.setUseAmoledBlack(enabled)
    }

    override suspend fun setUseDynamicColor(enabled: Boolean) {
        dataSource.setUseDynamicColor(enabled)
    }

    override suspend fun selectReaderThemeOption(option: ReaderThemeOption) {
        dataSource.selectReaderThemeOption(option)
    }

    override suspend fun setReaderFontSizeSp(fontSizeSp: Int) {
        dataSource.setReaderFontSizeSp(fontSizeSp)
    }

    override suspend fun setReaderLineHeight(lineHeight: Float) {
        dataSource.setReaderLineHeight(lineHeight)
    }

    override suspend fun setReaderFontFamily(fontFamily: ReaderFontFamily) {
        dataSource.setReaderFontFamily(fontFamily)
    }

    override suspend fun setOpenLinksInCustomTabs(enabled: Boolean) {
        dataSource.setOpenLinksInCustomTabs(enabled)
    }

    override suspend fun setBackgroundSyncInterval(interval: BackgroundSyncInterval) {
        withContext(NonCancellable) {
            dataSource.setBackgroundSyncInterval(interval)
            onBackgroundSyncSettingsChanged()
        }
    }

    override suspend fun setSyncWifiOnly(enabled: Boolean) {
        withContext(NonCancellable) {
            dataSource.setSyncWifiOnly(enabled)
            onBackgroundSyncSettingsChanged()
        }
    }

    override suspend fun setLoadImagesWifiOnly(enabled: Boolean) {
        dataSource.setLoadImagesWifiOnly(enabled)
    }

    override suspend fun setReadRetentionPolicy(policy: ReadRetentionPolicy) {
        dataSource.setReadRetentionPolicy(policy)
    }

    override suspend fun recordGlobalSyncNow() {
        dataSource.setLastGlobalSyncAt(clock.now().toEpochMilli())
    }

    override suspend fun recordCleanupNow() {
        dataSource.setLastCleanupAt(clock.now().toEpochMilli())
    }
}
