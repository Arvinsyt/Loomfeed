package com.arvinsyt.loomfeed.core.designsystem

import androidx.compose.ui.graphics.Color
import com.arvinsyt.loomfeed.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class LoomfeedThemeResolutionTest {

    @Test
    fun resolvePalette_selectsPaperLightWarmDarkAndAmoledWithoutDynamicColor() {
        assertEquals(
            ResolvedPaletteKind.PAPER_LIGHT,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.LIGHT,
                useAmoledBlack = true,
                useDynamicColor = false,
                isSystemDark = true,
                sdkInt = 34,
            ),
        )
        assertEquals(
            ResolvedPaletteKind.WARM_DARK,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.DARK,
                useAmoledBlack = false,
                useDynamicColor = false,
                isSystemDark = false,
                sdkInt = 34,
            ),
        )
        assertEquals(
            ResolvedPaletteKind.AMOLED_BLACK,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.DARK,
                useAmoledBlack = true,
                useDynamicColor = false,
                isSystemDark = false,
                sdkInt = 34,
            ),
        )
    }

    @Test
    fun resolvePalette_systemModeRespectsSystemDarkAndAmoledSetting() {
        assertEquals(
            ResolvedPaletteKind.PAPER_LIGHT,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.SYSTEM,
                useAmoledBlack = true,
                useDynamicColor = false,
                isSystemDark = false,
                sdkInt = 30,
            ),
        )
        assertEquals(
            ResolvedPaletteKind.AMOLED_BLACK,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.SYSTEM,
                useAmoledBlack = true,
                useDynamicColor = false,
                isSystemDark = true,
                sdkInt = 30,
            ),
        )
    }

    @Test
    fun resolvePalette_gatesDynamicColorToApi31AndAbove() {
        assertEquals(
            ResolvedPaletteKind.PAPER_LIGHT,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.LIGHT,
                useAmoledBlack = false,
                useDynamicColor = true,
                isSystemDark = false,
                sdkInt = 30,
            ),
        )
        assertEquals(
            ResolvedPaletteKind.DYNAMIC_LIGHT,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.LIGHT,
                useAmoledBlack = false,
                useDynamicColor = true,
                isSystemDark = false,
                sdkInt = 31,
            ),
        )
        assertEquals(
            ResolvedPaletteKind.DYNAMIC_DARK,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.DARK,
                useAmoledBlack = false,
                useDynamicColor = true,
                isSystemDark = false,
                sdkInt = 31,
            ),
        )
        assertEquals(
            ResolvedPaletteKind.DYNAMIC_AMOLED_BLACK,
            resolveLoomfeedPalette(
                themeMode = ThemeMode.SYSTEM,
                useAmoledBlack = true,
                useDynamicColor = true,
                isSystemDark = true,
                sdkInt = 34,
            ),
        )
    }

    @Test
    fun staticColorSchemes_matchPaperLightWarmDarkAndAmoledSpecTokens() {
        val light = resolveStaticLoomfeedColorScheme(
            themeMode = ThemeMode.LIGHT,
            useAmoledBlack = false,
            isSystemDark = false,
        )
        assertEquals(Color(0xFFFBF9F5), light.surface)
        assertEquals(Color(0xFFF4F0E9), light.surfaceContainerLow)
        assertEquals(Color(0xFFEDE8DF), light.surfaceContainer)
        assertEquals(Color(0xFF3A5A78), light.primary)
        assertEquals(Color(0xFF9A6B3E), light.tertiary)

        val dark = resolveStaticLoomfeedColorScheme(
            themeMode = ThemeMode.DARK,
            useAmoledBlack = false,
            isSystemDark = true,
        )
        assertEquals(Color(0xFF141413), dark.surface)
        assertEquals(Color(0xFF1C1C1A), dark.surfaceContainerLow)
        assertEquals(Color(0xFF22211F), dark.surfaceContainer)
        assertEquals(Color(0xFFA3C9EB), dark.primary)
        assertEquals(Color(0xFFE5B689), dark.tertiary)

        val amoled = resolveStaticLoomfeedColorScheme(
            themeMode = ThemeMode.DARK,
            useAmoledBlack = true,
            isSystemDark = true,
        )
        assertEquals(Color(0xFF000000), amoled.surface)
        assertEquals(Color(0xFF000000), amoled.surfaceContainerLowest)
        assertEquals(Color(0xFF111110), amoled.surfaceContainerLow)
        assertEquals(Color(0xFF181816), amoled.surfaceContainer)
        assertEquals(Color(0xFF22221F), amoled.surfaceContainerHigh)
    }
}
