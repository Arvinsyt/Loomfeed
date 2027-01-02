package com.arvinsyt.loomfeed.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import com.arvinsyt.loomfeed.core.model.ThemeMode

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoomfeedTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    useAmoledBlack: Boolean = false,
    useDynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    reduceMotion: Boolean = rememberSystemReduceMotion(),
    talkBackEnabled: Boolean = rememberTalkBackEnabled(),
    content: @Composable () -> Unit,
) {
    val isSystemDark = isSystemInDarkTheme()
    val paletteKind = resolveLoomfeedPalette(
        themeMode = themeMode,
        useAmoledBlack = useAmoledBlack,
        useDynamicColor = useDynamicColor,
        isSystemDark = isSystemDark,
    )
    val context = LocalContext.current
    val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        when (paletteKind) {
            ResolvedPaletteKind.DYNAMIC_LIGHT -> dynamicLightColorScheme(context)
            ResolvedPaletteKind.DYNAMIC_DARK -> dynamicDarkColorScheme(context)
            ResolvedPaletteKind.DYNAMIC_AMOLED_BLACK ->
                dynamicDarkColorScheme(context).withAmoledBlackSurfaces()

            ResolvedPaletteKind.PAPER_LIGHT,
            ResolvedPaletteKind.WARM_DARK,
            ResolvedPaletteKind.AMOLED_BLACK,
            -> staticLoomfeedColorSchemeFor(paletteKind)
        }
    } else {
        staticLoomfeedColorSchemeFor(paletteKind)
    }

    CompositionLocalProvider(
        LocalReduceMotion provides reduceMotion,
        LocalTalkBackEnabled provides talkBackEnabled,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = resolveLoomfeedMotionScheme(reduceMotion),
            typography = LoomfeedTypography,
            content = content,
        )
    }
}
