package com.sonnik.pin.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.forPalette
import com.sonnik.pin.ui.staticColorScheme
import com.sonnik.pin.ui.withDepth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftDepthTest {
    fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return maxOf(x, y) / minOf(x, y)
    }

    @Test
    fun `в напоминании читаются заголовок, основной текст и все кнопки`() {
        for (palette in ThemePalette.entries) for (dark in listOf(false, true)) {
            for (black in listOf(false, true)) for (soft in listOf(false, true)) {
                val c = staticColorScheme(palette, dark, black).withDepth(soft)
                val name = "$palette dark=$dark black=$black soft=$soft"
                assertTrue(name, contrast(c.alertTitle, c.surfaceContainerHigh) >= 4.5f)
                assertTrue(name, contrast(c.onSurface, c.surfaceContainerHigh) >= 4.5f)
                assertTrue(name, contrast(c.onPrimary, c.primary) >= 4.5f)
            }
        }
    }

    @Test
    fun `новые палитры сохраняют контраст текста и кнопок`() {
        for (p in listOf(ThemePalette.CYBERSEC, ThemePalette.TEMINAL)) {
            for (dark in listOf(false, true)) for (black in listOf(false, true)) for (soft in listOf(false, true)) {
                val c = staticColorScheme(p, dark, black).withDepth(soft)
                fun readable(a: Color, b: Color) {
                    assertTrue("$p dark=$dark black=$black soft=$soft $a / $b", contrast(a, b) >= 4.5f)
                }
                if (p == ThemePalette.TEMINAL) {
                    assertEquals(Color.Black, c.background)
                    assertEquals(Color.Black, c.surface)
                    assertEquals(p.darkPrimary, c.primary)
                }
                for (bg in listOf(c.background, c.surfaceContainerLow, c.surfaceContainer)) {
                    readable(c.onSurface, bg)
                    readable(c.onSurfaceVariant, bg)
                    readable(c.primary, bg)
                    readable(c.tertiary, bg)
                }
                readable(c.onPrimary, c.primary)
                readable(c.onPrimaryContainer, c.primaryContainer)
                readable(c.onSecondaryContainer, c.secondaryContainer)
                readable(c.onTertiaryContainer, c.tertiaryContainer)
            }
        }
    }

    @Test
    fun `только Teminal меняет шрифт и сохраняет пиксельное позиционирование Windows`() {
        val base = desktopTypography
        for (p in ThemePalette.entries - ThemePalette.TEMINAL) assertSame(base, base.forPalette(p))
        val mono = base.forPalette(ThemePalette.TEMINAL)
        assertEquals(FontFamily.Monospace, mono.headlineLarge.fontFamily)
        assertEquals(FontFamily.Monospace, mono.bodyLarge.fontFamily)
        assertEquals(FontFamily.Monospace, mono.labelSmall.fontFamily)
        assertEquals(base.bodyLarge.platformStyle, mono.bodyLarge.platformStyle)
        assertEquals(base.bodyLarge.fontSize, mono.bodyLarge.fontSize)
    }

    @Test
    fun `Кристалл сохраняет фон Стали и контраст основного акцента`() {
        for (dark in listOf(false, true)) for (soft in listOf(false, true)) {
            val steel = staticColorScheme(ThemePalette.STEEL, dark).withDepth(soft)
            val crystal = staticColorScheme(ThemePalette.CRYSTAL, dark).withDepth(soft)
            assertEquals(steel.background, crystal.background)
            assertEquals(steel.surfaceContainer, crystal.surfaceContainer)
            assertEquals(steel.tertiary, crystal.tertiary)
            assertTrue(crystal.primary != steel.primary)
            if (dark) assertEquals(ThemePalette.CYBER.darkTertiary, crystal.primary)
            assertTrue(contrast(crystal.primary, crystal.background) >= 4.5f)
            assertTrue(contrast(crystal.primary, crystal.onPrimary) >= 4.5f)
            assertTrue(contrast(crystal.primaryContainer, crystal.onPrimaryContainer) >= 4.5f)
        }
    }

    @Test
    fun `стили сохраняют цвета палитры и чёрный фон`() {
        for (palette in ThemePalette.entries) {
            for (dark in listOf(false, true)) for (black in listOf(false, true)) {
                val base = staticColorScheme(palette, dark, black)
                assertSame(base, base.withDepth(false))
                val soft = base.withDepth(true)
                assertEquals(base.primary, soft.primary)
                assertEquals(base.tertiary, soft.tertiary)
                assertEquals(base.onSurface, soft.onSurface)
                assertEquals(if (dark && black) Color.Black else base.background, soft.background)
            }
        }
    }
}
