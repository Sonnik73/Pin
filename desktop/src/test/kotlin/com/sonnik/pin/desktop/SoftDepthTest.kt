package com.sonnik.pin.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.staticColorScheme
import com.sonnik.pin.ui.withDepth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftDepthTest {
    @Test
    fun `Кристалл сохраняет фон Стали и контраст основного акцента`() {
        fun contrast(a: Color, b: Color): Float {
            val x = a.luminance() + 0.05f
            val y = b.luminance() + 0.05f
            return maxOf(x, y) / minOf(x, y)
        }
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
