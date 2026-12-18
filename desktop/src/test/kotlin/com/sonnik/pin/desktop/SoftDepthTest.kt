package com.sonnik.pin.desktop

import androidx.compose.ui.graphics.Color
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.staticColorScheme
import com.sonnik.pin.ui.withDepth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SoftDepthTest {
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
