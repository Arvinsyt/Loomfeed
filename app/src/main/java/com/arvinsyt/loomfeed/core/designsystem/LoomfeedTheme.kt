package com.arvinsyt.loomfeed.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.arvinsyt.loomfeed.core.model.ThemeMode

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoomfeedTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    useAmoledBlack: Boolean = false,
    useDynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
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
    val colorScheme = when (paletteKind) {
        ResolvedPaletteKind.PAPER_LIGHT -> LoomfeedLightColorScheme
        ResolvedPaletteKind.WARM_DARK -> LoomfeedDarkColorScheme
        ResolvedPaletteKind.AMOLED_BLACK -> LoomfeedAmoledColorScheme
        ResolvedPaletteKind.DYNAMIC_LIGHT ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicLightColorScheme(context)
            } else {
                LoomfeedLightColorScheme
            }

        ResolvedPaletteKind.DYNAMIC_DARK ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicDarkColorScheme(context)
            } else {
                LoomfeedDarkColorScheme
            }

        ResolvedPaletteKind.DYNAMIC_AMOLED_BLACK ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicDarkColorScheme(context).withAmoledBlackSurfaces()
            } else {
                LoomfeedAmoledColorScheme
            }
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = LoomfeedTypography,
        content = content,
    )
}
