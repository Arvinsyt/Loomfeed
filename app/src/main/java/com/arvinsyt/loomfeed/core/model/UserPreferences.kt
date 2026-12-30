package com.arvinsyt.loomfeed.core.model

import kotlin.math.abs

enum class ReaderFontFamily {
    SANS,
    SERIF,
}

enum class ReaderThemeOption {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED_BLACK,
}

enum class BackgroundSyncInterval(
    val intervalMinutes: Long?,
) {
    OFF(null),
    MINUTES_30(30L),
    HOURS_1(60L),
    HOURS_4(240L),
    HOURS_12(720L),
    HOURS_24(1_440L),
}

enum class ReadRetentionPolicy(
    val retentionDays: Int?,
) {
    DAYS_7(7),
    DAYS_30(30),
    DAYS_90(90),
    NEVER(null),
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useAmoledBlack: Boolean = false,
    val useDynamicColor: Boolean = true,
    val readerFontSizeSp: Int = DEFAULT_READER_FONT_SIZE_SP,
    val readerLineHeight: Float = DEFAULT_READER_LINE_HEIGHT,
    val readerFontFamily: ReaderFontFamily = ReaderFontFamily.SANS,
    val openLinksInCustomTabs: Boolean = true,
    val backgroundSyncInterval: BackgroundSyncInterval = BackgroundSyncInterval.HOURS_1,
    val syncWifiOnly: Boolean = false,
    val loadImagesWifiOnly: Boolean = false,
    val readRetentionPolicy: ReadRetentionPolicy = ReadRetentionPolicy.DAYS_30,
    val lastGlobalSyncAtEpochMillis: Long? = null,
    val lastCleanupAtEpochMillis: Long? = null,
) {
    val activeReaderThemeOption: ReaderThemeOption
        get() = resolveReaderThemeOption(
            themeMode = themeMode,
            useAmoledBlack = useAmoledBlack,
        )

    companion object {
        const val DEFAULT_READER_FONT_SIZE_SP: Int = 16
        const val DEFAULT_READER_LINE_HEIGHT: Float = 1.7f

        val SUPPORTED_FONT_SIZES_SP: List<Int> = listOf(14, 15, 16, 18, 20)
        val SUPPORTED_LINE_HEIGHTS: List<Float> = listOf(1.5f, 1.7f, 1.9f)

        fun resolveReaderThemeOption(
            themeMode: ThemeMode,
            useAmoledBlack: Boolean,
        ): ReaderThemeOption = when (themeMode) {
            ThemeMode.SYSTEM -> ReaderThemeOption.SYSTEM
            ThemeMode.LIGHT -> ReaderThemeOption.LIGHT
            ThemeMode.DARK -> if (useAmoledBlack) {
                ReaderThemeOption.AMOLED_BLACK
            } else {
                ReaderThemeOption.DARK
            }
        }

        fun normalizeFontSizeSp(rawSp: Int): Int =
            SUPPORTED_FONT_SIZES_SP.minBy { abs(it - rawSp) }

        fun normalizeLineHeight(rawLineHeight: Float): Float {
            if (!rawLineHeight.isFinite()) return DEFAULT_READER_LINE_HEIGHT
            return SUPPORTED_LINE_HEIGHTS.minBy { abs(it - rawLineHeight) }
        }
    }
}
