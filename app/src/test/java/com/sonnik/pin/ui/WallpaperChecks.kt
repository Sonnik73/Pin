package com.sonnik.pin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertTrue

/** Проверяем оба графических движка на одинаковом двухцветном рисунке.
 * Красная и синяя половины выявляют сдвиг среза, зелёный канал проверяет
 * сохранение фильтра палитры, прозрачность — интенсивность и отсутствие дыр. */
internal fun checkMovingWallpaper() {
    val picture = ImageBitmap(1774, 887)
    val density = Density(1f)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(picture), Size(1774f, 887f)) {
        drawRect(Color.Blue)
        drawRect(Color.Red, size = Size(1774f, 443f))
    }
    val tint = ColorFilter.colorMatrix(ColorMatrix().apply {
        this[1, 0] = 1f
        this[1, 2] = 1f
    })
    val frame = IntRect(-420, 0, 467, 220)
    for (dark in listOf(false, true)) for (filter in listOf(null, tint)) {
        val motion = WallpaperMotion(Panorama.LAKE, dark)
        val depth = WallpaperDepth(Panorama.LAKE, frame, dark, false) { it }
        val artwork = WallpaperArtwork(picture, frame, IntOffset(0, if (dark) 446 else 0),
            IntSize(1774, 441), filter)
        for (sign in listOf(0f, -1f, 1f)) {
            motion.aim(Offset(sign, -sign))
            repeat(12) { motion.advance(50f) }
            val target = ImageBitmap(420, 220)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(target), Size(420f, 220f)) {
                artwork.draw(this, depth, .5f, motion)
            }
            val pixels = IntArray(420 * 220)
            target.readPixels(pixels)
            val bad = pixels.indexOfFirst { pixel ->
                val red = pixel shr 16 and 255
                val green = pixel shr 8 and 255
                val blue = pixel and 255
                (pixel ushr 24) !in 114..147 || (if (dark) red != 0 || blue < 250 else blue != 0 || red < 250) ||
                    (if (filter == null) green != 0 else green < 250)
            }
            if (bad >= 0) error("$dark / ${filter != null} / $sign / (${bad % 420}, ${bad / 420}) = ${pixels[bad].toUInt().toString(16)}")
            assertTrue(pixels.any { (it ushr 24) > 130 })
        }
    }
}

internal fun checkScrollPause() {
    val pause = BackdropScroll()
    val drag = androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput
    val fling = androidx.compose.ui.input.nestedscroll.NestedScrollSource.SideEffect
    check(pause.onPreScroll(Offset.Zero, drag) == Offset.Zero && !pause.paused)
    check(pause.onPreScroll(Offset(0f, 20f), drag) == Offset.Zero && pause.paused)
    pause.frame(0L)
    check(pause.onPreScroll(Offset(0f, -5f), fling) == Offset.Zero)
    pause.frame(110_000_000L)
    pause.frame(250_000_000L)
    check(pause.paused)
    pause.frame(270_000_000L)
    check(!pause.paused)
}
