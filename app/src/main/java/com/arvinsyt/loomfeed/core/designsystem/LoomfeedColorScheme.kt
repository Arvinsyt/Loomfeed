package com.arvinsyt.loomfeed.core.designsystem

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.arvinsyt.loomfeed.core.model.ThemeMode

enum class ResolvedPaletteKind {
    PAPER_LIGHT,
    WARM_DARK,
    AMOLED_BLACK,
    DYNAMIC_LIGHT,
    DYNAMIC_DARK,
    DYNAMIC_AMOLED_BLACK,
}

val LoomfeedLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF3A5A78),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E4F8),
    onPrimaryContainer = Color(0xFF112E48),
    secondary = Color(0xFF53606E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E3F0),
    onSecondaryContainer = Color(0xFF162432),
    tertiary = Color(0xFF9A6B3E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF7DFC7),
    onTertiaryContainer = Color(0xFF3B220B),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFFBF9F5),
    onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFFBF9F5),
    onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFEDE8DF),
    onSurfaceVariant = Color(0xFF57534C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F0E9),
    surfaceContainer = Color(0xFFEDE8DF),
    surfaceContainerHigh = Color(0xFFE7E1D6),
    surfaceContainerHighest = Color(0xFFE0D9CD),
    outline = Color(0xFF837E75),
    outlineVariant = Color(0xFFD6D0C5),
    inverseSurface = Color(0xFF31302D),
    inverseOnSurface = Color(0xFFF5F1EA),
    inversePrimary = Color(0xFFA6CBEF),
    scrim = Color(0x5C1C1B19),
)

val LoomfeedDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFA3C9EB),
    onPrimary = Color(0xFF06314E),
    primaryContainer = Color(0xFF214360),
    onPrimaryContainer = Color(0xFFD3E4F8),
    secondary = Color(0xFFBAC7D6),
    onSecondary = Color(0xFF25323F),
    secondaryContainer = Color(0xFF2D3946),
    onSecondaryContainer = Color(0xFFD7E3F0),
    tertiary = Color(0xFFE5B689),
    onTertiary = Color(0xFF45270A),
    tertiaryContainer = Color(0xFF633F1D),
    onTertiaryContainer = Color(0xFFFDE4CB),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF6B1E1A),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF141413),
    onBackground = Color(0xFFEAE6DF),
    surface = Color(0xFF141413),
    onSurface = Color(0xFFEAE6DF),
    surfaceVariant = Color(0xFF22211F),
    onSurfaceVariant = Color(0xFFB5AFA4),
    surfaceContainerLowest = Color(0xFF0E0E0D),
    surfaceContainerLow = Color(0xFF1C1C1A),
    surfaceContainer = Color(0xFF22211F),
    surfaceContainerHigh = Color(0xFF2C2B28),
    surfaceContainerHighest = Color(0xFF373531),
    outline = Color(0xFF8D877D),
    outlineVariant = Color(0xFF44403A),
    inverseSurface = Color(0xFFEAE6DF),
    inverseOnSurface = Color(0xFF1C1B19),
    inversePrimary = Color(0xFF3A5A78),
    scrim = Color(0x8F000000),
)

val LoomfeedAmoledColorScheme: ColorScheme = LoomfeedDarkColorScheme.copy(
    primaryContainer = Color(0xFF1D3B55),
    secondaryContainer = Color(0xFF27323E),
    tertiaryContainer = Color(0xFF5A391A),
    errorContainer = Color(0xFF631A16),
).withAmoledBlackSurfaces()

fun ColorScheme.withAmoledBlackSurfaces(): ColorScheme = copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF111110),
    surfaceContainer = Color(0xFF181816),
    surfaceContainerHigh = Color(0xFF22221F),
    surfaceContainerHighest = Color(0xFF2C2B28),
)

fun resolveLoomfeedPalette(
    themeMode: ThemeMode,
    useAmoledBlack: Boolean,
    useDynamicColor: Boolean,
    isSystemDark: Boolean,
    sdkInt: Int = Build.VERSION.SDK_INT,
): ResolvedPaletteKind {
    val effectiveDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemDark
    }
    val supportsDynamic = useDynamicColor && sdkInt >= Build.VERSION_CODES.S
    return when {
        !effectiveDark && supportsDynamic -> ResolvedPaletteKind.DYNAMIC_LIGHT
        !effectiveDark -> ResolvedPaletteKind.PAPER_LIGHT
        supportsDynamic && useAmoledBlack -> ResolvedPaletteKind.DYNAMIC_AMOLED_BLACK
        supportsDynamic -> ResolvedPaletteKind.DYNAMIC_DARK
        useAmoledBlack -> ResolvedPaletteKind.AMOLED_BLACK
        else -> ResolvedPaletteKind.WARM_DARK
    }
}

fun resolveStaticLoomfeedColorScheme(
    themeMode: ThemeMode,
    useAmoledBlack: Boolean,
    isSystemDark: Boolean,
): ColorScheme = when (
    resolveLoomfeedPalette(
        themeMode = themeMode,
        useAmoledBlack = useAmoledBlack,
        useDynamicColor = false,
        isSystemDark = isSystemDark,
        sdkInt = 0,
    )
) {
    ResolvedPaletteKind.PAPER_LIGHT,
    ResolvedPaletteKind.DYNAMIC_LIGHT,
    -> LoomfeedLightColorScheme

    ResolvedPaletteKind.WARM_DARK,
    ResolvedPaletteKind.DYNAMIC_DARK,
    -> LoomfeedDarkColorScheme

    ResolvedPaletteKind.AMOLED_BLACK,
    ResolvedPaletteKind.DYNAMIC_AMOLED_BLACK,
    -> LoomfeedAmoledColorScheme
}
