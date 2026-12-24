package com.sonnik.pin.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Один исходник для панорамы и сводки. В остальных стилях он не загружается. */
internal val LocalCity = staticCompositionLocalOf<ImageBitmap?> { null }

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

@Composable
private fun cityFilter(banner: Boolean): ColorFilter? {
    val colors = MaterialTheme.colorScheme
    val dark = banner || colors.background.luminance() < .5f
    // У «Кристалла» исходный синий ореол. Остальные схемы берут оба акцента из той же пары, что пантера.
    if (dark && LocalPalette.current == ThemePalette.CRYSTAL) return null
    val (primary, second) = if (banner) hackerAccents() else colors.primary to colors.tertiary
    val sky = if (dark) Color.Black else colors.background
    return remember(sky, primary, second) {
        val glow = lerp(sky, lerp(primary, second, .48f), if (dark) .43f else .31f)
        ColorFilter.colorMatrix(cityMatrix(sky, glow, primary))
    }
}

/** Высокий контраст имени и счётчика сохраняем и при совсем узкой или широкой сводке. */
@Composable
internal fun Modifier.cityBanner(details: Boolean): Modifier {
    val image = LocalCity.current ?: return this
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
            drawImage(image, dstOffset = origin, dstSize = IntSize(width, height), colorFilter = filter, alpha = .8f)
            drawRect(fade)
            if (details) drawRect(bottom)
        }
    }
}

/** Координаты относятся только к текущей вкладке. При прокрутке меняется рисунок под списком, не его разметка. */
private class CityShadows {
    var origin by mutableStateOf(Offset.Zero)
    val controls = mutableStateMapOf<Any, Rect>()
}
private val LocalShadows = staticCompositionLocalOf<CityShadows?> { null }

@Composable
internal fun Modifier.cityShadow(heading: Boolean = false): Modifier {
    val shadows = LocalShadows.current ?: return this
    val key = remember { Any() }
    DisposableEffect(shadows) { onDispose { shadows.controls.remove(key) } }
    val extra = if (heading) with(androidx.compose.ui.platform.LocalDensity.current) { 36.dp.toPx() } else 0f
    return onGloballyPositioned { layout ->
        val p = layout.positionInRoot()
        // В заголовке после текста ещё идут число и стрелка раскрытия.
        shadows.controls[key] = Rect(p.x, p.y, p.x + layout.size.width + extra, p.y + layout.size.height)
    }
}

private fun DrawScope.drawShadow(rect: Rect, color: Color) {
    val rx = rect.width / 2 + 62.dp.toPx()
    val ry = rect.height / 2 + 34.dp.toPx()
    val fade = Brush.radialGradient(
        .34f to color, .51f to color.copy(alpha = .84f), .7f to color.copy(alpha = .42f),
        .87f to color.copy(alpha = .1f), 1f to color.copy(alpha = 0f),
        center = rect.center, radius = rx,
    )
    scale(1f, ry / rx, rect.center) { drawCircle(fade, rx, rect.center) }
}

/** На «Сегодня» локальные градиенты защищают кнопки. На вкладках с таблицами приглушаем всю панораму. */
@Composable
internal fun CityToday(content: @Composable (Modifier) -> Unit) {
    val shadows = if (LocalCity.current != null) remember { CityShadows() } else null
    CompositionLocalProvider(LocalShadows provides shadows) {
        content(Modifier.cityBackdrop())
    }
}

@Composable
internal fun Modifier.cityBackdrop(): Modifier {
    val image = LocalCity.current ?: return this
    val shadows = LocalShadows.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val filter = cityFilter(banner = false)
    val sky = when {
        !dark || colors.background == Color.Black -> colors.background
        else -> lerp(colors.background, Color.Black, .25f)
    }
    val shade = if (dark) lerp(sky, Color.Black, .35f) else colors.surfaceContainerLow
    val positioned = if (shadows == null) this else onGloballyPositioned { shadows.origin = it.positionInRoot() }
    return positioned.drawWithCache {
        val portrait = size.width < size.height
        val w = (size.width * if (portrait) 1.04f else 1f).toInt()
        val h = minOf(size.width * (if (portrait) .615f else .405f), size.height * .56f).toInt()
        val top = size.height - h + if (portrait) size.height * .014f else 0f
        val origin = IntOffset(size.width.toInt() - w, top.toInt())
        val fade = Brush.verticalGradient(listOf(sky, sky.copy(alpha = 0f)), startY = top, endY = top + h * .22f)
        val side = Brush.horizontalGradient(listOf(sky.copy(alpha = .37f), sky.copy(alpha = .03f)), endX = size.width * .6f)
        val alpha = if (shadows == null) .18f else if (dark) .96f else .76f
        onDrawBehind {
            drawRect(sky)
            if (h > 0 && w > 0) {
                drawImage(image, dstOffset = origin, dstSize = IntSize(w, h), colorFilter = filter, alpha = alpha)
                drawRect(fade)
                drawRect(side)
            }
            if (shadows != null) {
                for (bounds in shadows.controls.values) {
                    val rect = bounds.translate(-shadows.origin)
                    if (rect.bottom + 34.dp.toPx() >= top && rect.top < size.height) drawShadow(rect, shade)
                }
            }
        }
    }
}
