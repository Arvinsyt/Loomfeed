package com.arvinsyt.loomfeed.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

class UserPreferencesDataSource(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<UserPreferences> = dataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }
        .map { prefs -> prefs.toUserPreferences() }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = themeMode.name
        }
    }

    suspend fun setUseAmoledBlack(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_USE_AMOLED_BLACK] = enabled
        }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_USE_DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun selectReaderThemeOption(option: ReaderThemeOption) {
        dataStore.edit { prefs ->
            when (option) {
                ReaderThemeOption.SYSTEM -> {
                    prefs[KEY_THEME_MODE] = ThemeMode.SYSTEM.name
                }

                ReaderThemeOption.LIGHT -> {
                    prefs[KEY_THEME_MODE] = ThemeMode.LIGHT.name
                }

                ReaderThemeOption.DARK -> {
                    prefs[KEY_THEME_MODE] = ThemeMode.DARK.name
                    prefs[KEY_USE_AMOLED_BLACK] = false
                }

                ReaderThemeOption.AMOLED_BLACK -> {
                    prefs[KEY_THEME_MODE] = ThemeMode.DARK.name
                    prefs[KEY_USE_AMOLED_BLACK] = true
                }
            }
        }
    }

    suspend fun setReaderFontSizeSp(fontSizeSp: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_READER_FONT_SIZE_SP] = UserPreferences.normalizeFontSizeSp(fontSizeSp)
        }
    }

    suspend fun setReaderLineHeight(lineHeight: Float) {
        dataStore.edit { prefs ->
            prefs[KEY_READER_LINE_HEIGHT] = UserPreferences.normalizeLineHeight(lineHeight)
        }
    }

    suspend fun setReaderFontFamily(fontFamily: ReaderFontFamily) {
        dataStore.edit { prefs ->
            prefs[KEY_READER_FONT_FAMILY] = fontFamily.name
        }
    }

    suspend fun setOpenLinksInCustomTabs(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_OPEN_LINKS_IN_CUSTOM_TABS] = enabled
        }
    }

    suspend fun setBackgroundSyncInterval(interval: BackgroundSyncInterval) {
        dataStore.edit { prefs ->
            prefs[KEY_BACKGROUND_SYNC_INTERVAL] = interval.name
        }
    }

    suspend fun setSyncWifiOnly(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SYNC_WIFI_ONLY] = enabled
        }
    }

    suspend fun setLoadImagesWifiOnly(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LOAD_IMAGES_WIFI_ONLY] = enabled
        }
    }

    suspend fun setReadRetentionPolicy(policy: ReadRetentionPolicy) {
        dataStore.edit { prefs ->
            prefs[KEY_READ_RETENTION_POLICY] = policy.name
        }
    }

    suspend fun setLastGlobalSyncAt(epochMillis: Long) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_GLOBAL_SYNC_AT] = epochMillis
        }
    }

    suspend fun setLastCleanupAt(epochMillis: Long) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_CLEANUP_AT] = epochMillis
        }
    }

    private fun Preferences.toUserPreferences(): UserPreferences {
        val defaults = UserPreferences()
        val themeMode = this[KEY_THEME_MODE]
            ?.let { raw -> runCatching { ThemeMode.valueOf(raw) }.getOrNull() }
            ?: defaults.themeMode
        val fontSizeSp = this[KEY_READER_FONT_SIZE_SP]
            ?.let(UserPreferences::normalizeFontSizeSp)
            ?: defaults.readerFontSizeSp
        val lineHeight = this[KEY_READER_LINE_HEIGHT]
            ?.let(UserPreferences::normalizeLineHeight)
            ?: defaults.readerLineHeight
        val fontFamily = this[KEY_READER_FONT_FAMILY]
            ?.let { raw -> runCatching { ReaderFontFamily.valueOf(raw) }.getOrNull() }
            ?: defaults.readerFontFamily
        val backgroundSyncInterval = this[KEY_BACKGROUND_SYNC_INTERVAL]
            ?.let { raw -> runCatching { BackgroundSyncInterval.valueOf(raw) }.getOrNull() }
            ?: defaults.backgroundSyncInterval
        val readRetentionPolicy = this[KEY_READ_RETENTION_POLICY]
            ?.let { raw -> runCatching { ReadRetentionPolicy.valueOf(raw) }.getOrNull() }
            ?: defaults.readRetentionPolicy

        return UserPreferences(
            themeMode = themeMode,
            useAmoledBlack = this[KEY_USE_AMOLED_BLACK] ?: defaults.useAmoledBlack,
            useDynamicColor = this[KEY_USE_DYNAMIC_COLOR] ?: defaults.useDynamicColor,
            readerFontSizeSp = fontSizeSp,
            readerLineHeight = lineHeight,
            readerFontFamily = fontFamily,
            openLinksInCustomTabs = this[KEY_OPEN_LINKS_IN_CUSTOM_TABS] ?: defaults.openLinksInCustomTabs,
            backgroundSyncInterval = backgroundSyncInterval,
            syncWifiOnly = this[KEY_SYNC_WIFI_ONLY] ?: defaults.syncWifiOnly,
            loadImagesWifiOnly = this[KEY_LOAD_IMAGES_WIFI_ONLY] ?: defaults.loadImagesWifiOnly,
            readRetentionPolicy = readRetentionPolicy,
            lastGlobalSyncAtEpochMillis = this[KEY_LAST_GLOBAL_SYNC_AT],
            lastCleanupAtEpochMillis = this[KEY_LAST_CLEANUP_AT],
        )
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_USE_AMOLED_BLACK = booleanPreferencesKey("use_amoled_black")
        val KEY_USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val KEY_READER_FONT_SIZE_SP = intPreferencesKey("reader_font_size_sp")
        val KEY_READER_LINE_HEIGHT = floatPreferencesKey("reader_line_height")
        val KEY_READER_FONT_FAMILY = stringPreferencesKey("reader_font_family")
        val KEY_OPEN_LINKS_IN_CUSTOM_TABS = booleanPreferencesKey("open_links_in_custom_tabs")
        val KEY_BACKGROUND_SYNC_INTERVAL = stringPreferencesKey("background_sync_interval")
        val KEY_SYNC_WIFI_ONLY = booleanPreferencesKey("sync_wifi_only")
        val KEY_LOAD_IMAGES_WIFI_ONLY = booleanPreferencesKey("load_images_wifi_only")
        val KEY_READ_RETENTION_POLICY = stringPreferencesKey("read_retention_policy")
        val KEY_LAST_GLOBAL_SYNC_AT = longPreferencesKey("last_global_sync_at")
        val KEY_LAST_CLEANUP_AT = longPreferencesKey("last_cleanup_at")
    }
}
