package io.github.letdown2491.satori.ui.theme

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.letdown2491.satori.repo.InterfacePreferences
import io.github.letdown2491.satori.repo.MemoryPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SatoriThemeTest {
    private val saved = MemoryPreferences()
    private val preferences = InterfacePreferences(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = saved
    } as Context)

    @Test
    fun `Satori is the default theme`() {
        assertEquals("satori", preferences.getTheme())
        assertEquals("satori", Themes.getTheme("no such theme").name)
    }

    @Test
    fun `a chosen theme is kept`() {
        preferences.setTheme("nord")
        assertEquals("nord", preferences.getTheme())
        preferences.setTheme("custom")
        assertEquals("custom", preferences.getTheme())
    }

    @Test
    fun `a saved accent color keeps the custom theme`() {
        preferences.setAccentColor(0xFF00AA00.toInt())
        assertEquals("custom", preferences.getTheme())
    }

    @Test
    fun `resetting returns to Satori`() {
        preferences.setTheme("nord")
        preferences.setAccentColor(0xFF00AA00.toInt())
        preferences.reset()
        assertEquals("satori", preferences.getTheme())
    }

    @Test
    fun `zaps use the bolt unless the Bitcoin icon was chosen`() {
        assertTrue(preferences.isZapBoltIcon())
        preferences.setZapBoltIcon(false)
        assertFalse(preferences.isZapBoltIcon())
    }

    @Test
    fun `text is easy to read in light and dark mode`() {
        for (palette in listOf(SatoriPalette.Dark, SatoriPalette.Light)) {
            for (surface in listOf(palette.background, palette.panel)) {
                assertContrast(4.5, palette.ink, surface)
                assertContrast(4.5, palette.muted, surface)
                assertContrast(4.5, palette.error, surface)
            }
            assertContrast(4.5, palette.onVermilion, palette.vermilion)
        }
    }

    @Test
    fun `icons stand out in light and dark mode`() {
        for (palette in listOf(SatoriPalette.Dark, SatoriPalette.Light)) {
            assertContrast(3.0, palette.vermilion, palette.background)
            assertContrast(3.0, palette.vermilion, palette.panel)
            assertContrast(3.0, palette.ok, palette.background)
            assertContrast(3.0, palette.warn, palette.background)
        }
    }

    @Test
    fun `sheets look different from the panels inside them`() {
        for ((palette, isDark) in listOf(SatoriPalette.Dark to true, SatoriPalette.Light to false)) {
            val colors = palette.toColorScheme(isDark)
            assertEquals(palette.background, colors.surfaceContainerLow)
            assertEquals(palette.panel, colors.surfaceVariant)
        }
    }

    private fun assertContrast(minimum: Double, first: Color, second: Color) {
        val light = maxOf(first.luminance(), second.luminance())
        val dark = minOf(first.luminance(), second.luminance())
        val ratio = (light + 0.05) / (dark + 0.05)
        assertTrue("Contrast is $ratio but should be at least $minimum", ratio >= minimum)
    }
}
