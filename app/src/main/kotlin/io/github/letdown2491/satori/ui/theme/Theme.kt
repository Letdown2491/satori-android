package io.github.letdown2491.satori.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.graphics.ColorUtils

val LocalSatoriColors = androidx.compose.runtime.staticCompositionLocalOf {
    SatoriColors(
        backgroundColor = Color.Unspecified,
        zapColor = Color.Unspecified,
        repostColor = Color.Unspecified,
        repostedColor = Color.Unspecified,
        bookmarkColor = Color.Unspecified,
        paidColor = Color.Unspecified,
        linkColor = Color.Unspecified,
        zapTextColor = Color.Unspecified,
        linkDecoration = TextDecoration.None
    )
}

data class SatoriColors(
    val backgroundColor: Color,
    val zapColor: Color,
    val repostColor: Color,
    /** Boost icon on posts you have boosted. [repostColor] also marks connected relays. */
    val repostedColor: Color = repostColor,
    val bookmarkColor: Color,
    val paidColor: Color,
    /** Links and text buttons. Satori underlines links instead of coloring them red. */
    val linkColor: Color,
    /** Zap amounts. [zapColor] is for icons. */
    val zapTextColor: Color,
    val linkDecoration: TextDecoration
)

object SatoriThemeColors {
    val backgroundColor: Color @Composable get() = LocalSatoriColors.current.backgroundColor
    val zapColor: Color @Composable get() = LocalSatoriColors.current.zapColor
    val repostColor: Color @Composable get() = LocalSatoriColors.current.repostColor
    val repostedColor: Color @Composable get() = LocalSatoriColors.current.repostedColor
    val bookmarkColor: Color @Composable get() = LocalSatoriColors.current.bookmarkColor
    val paidColor: Color @Composable get() = LocalSatoriColors.current.paidColor
    val zapTextColor: Color @Composable get() = LocalSatoriColors.current.zapTextColor
    val linkColor: Color @Composable get() = LocalSatoriColors.current.linkColor
    val linkDecoration: TextDecoration @Composable get() = LocalSatoriColors.current.linkDecoration
}

@Composable
fun satoriSwitchColors(): SwitchColors = SwitchDefaults.colors(
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.outline
)

private fun lightenColor(color: Color, fraction: Float = 0.3f): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    hsl[1] = (hsl[1] * 0.7f).coerceIn(0f, 1f)
    hsl[2] = (hsl[2] + (1f - hsl[2]) * fraction).coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun darkenColor(color: Color, fraction: Float = 0.6f): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    hsl[2] = (hsl[2] * (1f - fraction)).coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
}

@Composable
fun SatoriTheme(
    isDarkTheme: Boolean = true,
    accentColor: Color = Color(0xFFFF9800),
    isLargeText: Boolean = false,
    themeName: String = "satori",
    content: @Composable () -> Unit
) {
    val themePreset = remember(themeName) { Themes.getTheme(themeName) }
    val isCustomTheme = themeName == "custom"
    val satoriPalette = when {
        themePreset.name != "satori" -> null
        isDarkTheme -> SatoriPalette.Dark
        else -> SatoriPalette.Light
    }

    val primary = if (isCustomTheme) accentColor else themePreset.dark.primary
    val secondary = remember(primary) { lightenColor(primary) }
    val primaryContainerDark = remember(primary) { darkenColor(primary, 0.6f) }
    val primaryContainerLight = remember(primary) { lightenColor(primary, 0.7f) }

    // iOS systemRed (#FF3B30) for destructive / error UI. Material 3's
    // default `error` renders pinkish in dark mode (`#F2B8B5`) and a
    // muted brick red in light mode (`#B3261E`); both read "off" next
    // to the iOS counterpart. Setting `error` explicitly propagates to
    // every `MaterialTheme.colorScheme.error` consumer (logout, alerts,
    // destructive labels).
    val iosRed = Color(0xFFFF3B30)
    val colorScheme = if (satoriPalette != null) {
        satoriPalette.toColorScheme(isDarkTheme)
    } else if (isDarkTheme) {
        if (isCustomTheme) {
            darkColorScheme(
                primary = accentColor,
                onPrimary = Color.White,
                primaryContainer = primaryContainerDark,
                onPrimaryContainer = lightenColor(accentColor, 0.5f),
                secondary = secondary,
                background = Color(0xFF0A0A0B),
                surface = Color(0xFF1C1C1E),
                surfaceVariant = Color(0xFF2C2C2E),
                onBackground = Color(0xFFE0E0E0),
                onSurface = Color(0xFFE0E0E0),
                onSurfaceVariant = Color(0xFF9998A0),
                outline = Color(0xFF38383A),
                error = iosRed,
                onError = Color.White
            )
        } else {
            val colors = themePreset.dark
            val presetContainerDark = remember(colors.primary) { darkenColor(colors.primary, 0.6f) }
            darkColorScheme(
                primary = colors.primary,
                onPrimary = Color.White,
                primaryContainer = presetContainerDark,
                onPrimaryContainer = lightenColor(colors.primary, 0.5f),
                secondary = colors.secondary,
                background = colors.background,
                surface = colors.surface,
                surfaceVariant = colors.surfaceVariant,
                onBackground = colors.onBackground,
                onSurface = colors.onSurface,
                onSurfaceVariant = colors.onSurfaceVariant,
                outline = colors.outline,
                error = iosRed,
                onError = Color.White
            )
        }
    } else {
        if (isCustomTheme) {
            lightColorScheme(
                primary = accentColor,
                onPrimary = Color.White,
                primaryContainer = primaryContainerLight,
                onPrimaryContainer = darkenColor(accentColor, 0.4f),
                secondary = secondary,
                background = Color(0xFFECECEC),
                surface = Color(0xFFF5F5F5),
                surfaceVariant = Color(0xFFE0E0E0),
                onBackground = Color(0xFF1C1B1F),
                onSurface = Color(0xFF1C1B1F),
                onSurfaceVariant = Color(0xFF6B6B6B),
                outline = Color(0xFFCCCCCC),
                error = iosRed,
                onError = Color.White
            )
        } else {
            val colors = themePreset.light
            val presetContainerLight = remember(colors.primary) { lightenColor(colors.primary, 0.7f) }
            lightColorScheme(
                primary = colors.primary,
                onPrimary = Color.White,
                primaryContainer = presetContainerLight,
                onPrimaryContainer = darkenColor(colors.primary, 0.4f),
                secondary = colors.secondary,
                background = colors.background,
                surface = colors.surface,
                surfaceVariant = colors.surfaceVariant,
                onBackground = colors.onBackground,
                onSurface = colors.onSurface,
                onSurfaceVariant = colors.onSurfaceVariant,
                outline = colors.outline,
                error = iosRed,
                onError = Color.White
            )
        }
    }

    val linkColor = satoriPalette?.ink ?: colorScheme.primary
    val linkDecoration = if (satoriPalette != null) TextDecoration.Underline else TextDecoration.None

    val satoriColors = if (isDarkTheme) {
        if (isCustomTheme) {
            SatoriColors(
                backgroundColor = Color(0xFF0A0A0B),
                zapColor = accentColor,
                zapTextColor = satoriPalette?.ink ?: accentColor,
                repostColor = Color(0xFF4CAF50),
                bookmarkColor = accentColor,
                paidColor = Color(0xFFFFD54F),
                linkColor = linkColor,
                linkDecoration = linkDecoration
            )
        } else {
            val colors = themePreset.dark
            SatoriColors(
                backgroundColor = colors.background,
                zapColor = colors.zapColor,
                zapTextColor = satoriPalette?.ink ?: colors.zapColor,
                repostColor = colors.repostColor,
                repostedColor = satoriPalette?.vermilion ?: colors.repostColor,
                bookmarkColor = colors.bookmarkColor,
                paidColor = colors.paidColor,
                linkColor = linkColor,
                linkDecoration = linkDecoration
            )
        }
    } else {
        if (isCustomTheme) {
            SatoriColors(
                backgroundColor = Color(0xFFECECEC),
                zapColor = Color(0xFFB85C00),
                zapTextColor = satoriPalette?.ink ?: Color(0xFFB85C00),
                repostColor = Color(0xFF2E7D32),
                bookmarkColor = Color(0xFFB85C00),
                paidColor = Color(0xFFC9A000),
                linkColor = linkColor,
                linkDecoration = linkDecoration
            )
        } else {
            val colors = themePreset.light
            SatoriColors(
                backgroundColor = colors.background,
                zapColor = colors.zapColor,
                zapTextColor = satoriPalette?.ink ?: colors.zapColor,
                repostColor = colors.repostColor,
                repostedColor = satoriPalette?.vermilion ?: colors.repostColor,
                bookmarkColor = colors.bookmarkColor,
                paidColor = colors.paidColor,
                linkColor = linkColor,
                linkDecoration = linkDecoration
            )
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = remember(isLargeText) { satoriTypography(isLargeText) },
        shapes = SatoriShapes,
        content = {
            CompositionLocalProvider(LocalSatoriColors provides satoriColors) {
                content()
            }
        }
    )
}

/** Corner sizes for chips, menus, cards, dialogs and sheets. */
private val SatoriShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(14.dp)
)
