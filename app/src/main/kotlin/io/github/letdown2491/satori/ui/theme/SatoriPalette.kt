package io.github.letdown2491.satori.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * The colors from Satori for desktop. [muted] is darker than on desktop in light
 * mode and one step lighter in dark mode, and so is [error] in dark mode. That
 * way, gray and error text reach 4.5:1 on both [background] and [panel]. Don't put gray text on [hairline].
 */
internal data class SatoriPalette(
    val background: Color,
    val panel: Color,
    val hairline: Color,
    val ink: Color,
    val muted: Color,
    val vermilion: Color,
    val onVermilion: Color,
    val ok: Color,
    val warn: Color,
    val error: Color
) {
    fun toThemeColors() = ThemeColors(
        primary = vermilion,
        secondary = muted,
        background = background,
        surface = background,
        surfaceVariant = panel,
        onBackground = ink,
        onSurface = ink,
        onSurfaceVariant = muted,
        outline = hairline,
        zapColor = vermilion,
        repostColor = ok,
        bookmarkColor = vermilion,
        paidColor = warn
    )

    /** Sets every color a component can fall back to, so Material's purple never shows. */
    fun toColorScheme(isDark: Boolean): ColorScheme {
        val base = if (isDark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = vermilion,
            onPrimary = onVermilion,
            primaryContainer = panel,
            onPrimaryContainer = ink,
            inversePrimary = vermilion,
            secondary = muted,
            onSecondary = background,
            secondaryContainer = panel,
            onSecondaryContainer = ink,
            tertiary = ok,
            onTertiary = background,
            tertiaryContainer = panel,
            onTertiaryContainer = ink,
            background = background,
            onBackground = ink,
            surface = background,
            onSurface = ink,
            surfaceVariant = panel,
            onSurfaceVariant = muted,
            // Raised surfaces stay flat instead of turning red.
            surfaceTint = Color.Transparent,
            inverseSurface = ink,
            inverseOnSurface = background,
            error = error,
            onError = if (isDark) background else onVermilion,
            errorContainer = panel,
            onErrorContainer = ink,
            outline = hairline,
            outlineVariant = hairline,
            surfaceBright = panel,
            surfaceDim = background,
            surfaceContainerLowest = background,
            surfaceContainerLow = background,
            surfaceContainer = panel,
            surfaceContainerHigh = panel,
            surfaceContainerHighest = panel
        )
    }

    companion object {
        val Dark = SatoriPalette(
            background = Color(0xFF15140F),
            panel = Color(0xFF1E1C16),
            hairline = Color(0xFF322E25),
            ink = Color(0xFFE9E3D6),
            muted = Color(0xFF8C8376),
            vermilion = Color(0xFFDF6A4F),
            onVermilion = Color(0xFF15140F),
            ok = Color(0xFF8A9A7B),
            warn = Color(0xFFCFA14E),
            error = Color(0xFFDC5C43)
        )
        val Light = SatoriPalette(
            background = Color(0xFFE3DAC4),
            panel = Color(0xFFD9CFB5),
            hairline = Color(0xFFC9BD9F),
            ink = Color(0xFF191714),
            muted = Color(0xFF5C574E),
            vermilion = Color(0xFFB23A26),
            onVermilion = Color(0xFFFBF6EA),
            ok = Color(0xFF6F7D5E),
            warn = Color(0xFF9A7320),
            error = Color(0xFF9E2B1C)
        )
    }
}
