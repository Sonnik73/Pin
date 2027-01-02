package com.sonnik.pin.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

// В исходнике чёрный — небо, синий — рассеянный свет, циан — вывески, белый — блики.
// Линейное преобразование этих четырёх опорных цветов сохраняет отражения и мелкие детали.
internal fun cityMatrix(sky: Color, glow: Color, neon: Color): ColorMatrix {
    val matrix = ColorMatrix()
    fun channel(row: Int, background: Float, blue: Float, cyan: Float) {
        matrix[row, 0] = 1f - cyan
        matrix[row, 1] = cyan - blue
        matrix[row, 2] = blue - background
        matrix[row, 4] = background * 255f
    }
    channel(0, sky.red, glow.red, neon.red)
    channel(1, sky.green, glow.green, neon.green)
    channel(2, sky.blue, glow.blue, neon.blue)
    return matrix
}

internal fun cityFilter(palette: ThemePalette, background: Color, primary: Color, second: Color, dark: Boolean): ColorFilter? {
    // У «Кристалла» исходный синий ореол. Остальные схемы берут оба акцента из той же пары, что пантера.
    if (dark && palette == ThemePalette.CRYSTAL) return null
    val sky = if (dark) Color.Black else background
    val glow = lerp(sky, lerp(primary, second, .48f), if (dark) .43f else .31f)
    return ColorFilter.colorMatrix(cityMatrix(sky, glow, primary))
}

@Composable
private fun cityFilter(banner: Boolean): ColorFilter? {
    val colors = MaterialTheme.colorScheme
    val palette = LocalPalette.current
    val dark = banner || colors.background.luminance() < .5f
    val (primary, second) = if (banner) hackerAccents() else colors.primary to colors.tertiary
    return remember(palette, colors.background, primary, second, dark) {
        cityFilter(palette, colors.background, primary, second, dark)
    }
}

/** Высокий контраст имени и счётчика сохраняем и при совсем узкой или широкой сводке. */
@Composable
internal fun Modifier.cityBanner(details: Boolean): Modifier {
    val wallpaper = LocalWallpaper.current ?: return this
    val strength = LocalPlanner.current.wallpaperLevel(LocalStyle.current) / 100f
    if (strength == 0f) return this
    val image = wallpaper.value
    val filter = cityFilter(banner = true)
    return drawWithCache {
        val night = Color(0xFF080E17)
        val fade = Brush.horizontalGradient(
            .25f to night, .39f to night.copy(alpha = .71f), .55f to night.copy(alpha = .23f),
            .64f to night.copy(alpha = .36f), .75f to night,
        )
        val bottom = Brush.verticalGradient(listOf(Color.Transparent, night.copy(alpha = .83f)), startY = size.height * .51f)
        val height = (size.height * 1.25f).toInt()
        val width = minOf(size.width * 1.4f, height * 3.06f).toInt()
        val origin = IntOffset((size.width * .755f).toInt() - width, 0)
        onDrawBehind {
            drawImage(image, dstOffset = origin, dstSize = IntSize(width, height), colorFilter = filter, alpha = .8f * strength)
            drawRect(fade, alpha = strength)
            if (details) drawRect(bottom, alpha = strength)
        }
    }
}

internal fun cityFrame(size: Size, preview: Boolean = false): IntRect {
    val portrait = size.width < size.height
    val w = (size.width * if (portrait) 1.04f else 1f).toInt()
    val h = if (preview) size.height.toInt() else minOf(size.width * (if (portrait) .615f else .405f), size.height * .56f).toInt()
    val top = (size.height - h + if (portrait) size.height * .014f else 0f).toInt()
    return IntRect(size.width.toInt() - w, top, size.width.toInt(), top + h)
}

@Composable
internal fun Modifier.cityBackdrop(
    image: ImageBitmap, strength: Float, muted: Boolean, preview: Boolean, motion: WallpaperMotion?,
): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val filter = cityFilter(banner = false)
    val sky = when {
        !dark || colors.background == Color.Black -> colors.background
        else -> lerp(colors.background, Color.Black, .25f * strength)
    }
    return drawWithCache {
        val frame = cityFrame(size, preview)
        val depth = WallpaperDepth(null, frame, dark, sky == Color.Black) { if (filter == null) it else colors.primary }
        val artwork = WallpaperArtwork(image, frame, IntOffset.Zero, IntSize(image.width, image.height), filter)
        val top = frame.top.toFloat()
        val h = frame.height
        val fade = Brush.verticalGradient(listOf(sky, sky.copy(alpha = 0f)), startY = top, endY = top + h * .22f)
        val side = Brush.horizontalGradient(listOf(sky.copy(alpha = .37f), sky.copy(alpha = .03f)), endX = size.width * .6f)
        val alpha = strength * (if (muted) .18f else if (dark) .96f else .76f)
        onDrawWallpaper(frame, motion, preview) { movement ->
            drawRect(sky)
            if (h > 0 && frame.width > 0) clipRect {
                artwork.draw(this, depth, alpha, movement)
                drawRect(fade)
                drawRect(side)
                depth.drawLight(this, alpha)
            }
        }
    }
}
