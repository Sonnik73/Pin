package com.sonnik.pin.ui

import androidx.compose.ui.graphics.compositeOver
import com.sonnik.pin.engine.ListColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.sonnik.pin.engine.PinStyle
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return maxOf(x, y) / minOf(x, y)
}

/** Раньше проверяли только сборку desktop. Динамическая палитра здесь — резервная, без обоев ОС. */
class PaletteContrastTest {
    @Test
    fun readableControls() {
        for (palette in ThemePalette.entries) for (style in PinStyle.entries) {
            for (dark in listOf(false, true)) for (black in listOf(false, true)) {
                val c = staticColorScheme(palette, dark, black).forStyle(style, palette)
                fun checkInk(ink: Color, bg: Color) {
                    val ratio = contrast(ink, bg)
                    assertTrue("$style $palette dark=$dark black=$black $ink / $bg = $ratio", ratio >= 4.5f)
                }
                for (bg in listOf(c.background, c.surface, c.surfaceContainer, c.surfaceContainerLow)) {
                    checkInk(c.onSurface, bg)
                    checkInk(c.onSurfaceVariant, bg)
                }
                for (ink in listOf(c.primaryInk, c.tertiaryInk)) {
                    checkInk(ink, c.surface)
                    checkInk(ink, c.surfaceContainerHigh)
                }
                for (color in habitColors) {
                    checkInk(c.readableInk(color), c.surfaceContainerLow)
                }
                for (list in listOf(ListColor.RED, ListColor.BLUE, ListColor.AMBER, ListColor.GRAY)) {
                    val accent = Color(if (dark) list.dark else list.light)
                    val card = accent.copy(alpha = if (dark) 0.16f else 0.10f).compositeOver(c.surface)
                    checkInk(c.readableInk(accent, card), card)
                }
                checkInk(c.onPrimary, c.primary)
                checkInk(c.onSecondaryContainer, c.secondaryContainer)
                checkInk(c.error, c.surface)
            }
        }
    }
}
