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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle
import kotlin.math.roundToInt

/** У всех окон и вкладок одной темы один источник. При отключении рисунок не загружается. */
// Первому кадру загрузки, приветствию и диалогам рисунок не нужен.
// Панорама и заголовок используют один экземпляр в пределах темы.
internal val LocalWallpaper = staticCompositionLocalOf<Lazy<ImageBitmap>?> { null }

@Composable
internal fun hasWallpaper() = LocalWallpaper.current != null && LocalPlanner.current.wallpaperLevel(LocalStyle.current) > 0

// Высота относительно ширины телефона, фокус горизонтальной обрезки и переход к однотонному небу.
internal enum class Panorama(
    val level: Int, val height: Float, val focus: Float, val fade: Float, val day: Color, val night: Color,
) {
    TOWN(84, .53f, .895f, .21f, Color(0xFFFBEDDB), Color(0xFF14243D)),
    LAKE(85, .55f, .864f, .24f, Color(0xFFC4EBD8), Color(0xFF042B4D)),
    SKETCH(78, .53f, .802f, .09f, Color(0xFFFBEDDA), Color(0xFF153054)),
    CLOUDS(86, .45f, .857f, .025f, Color(0xFFEADDD8), Color(0xFF272D48)),
    WAVES(83, .53f, .899f, .18f, Color(0xFFFDF3EB), Color(0xFF191C22)),
}

internal val PinStyle.panorama: Panorama? get() = when (this) {
    PinStyle.ENAMEL -> Panorama.TOWN
    PinStyle.NORTH -> Panorama.LAKE
    PinStyle.NOTEBOOK -> Panorama.SKETCH
    PinStyle.SOFT -> Panorama.CLOUDS
    PinStyle.CLASSIC -> Panorama.WAVES
    PinStyle.HACKER -> null // У неона собственное преобразование цветов.
}

/** Координаты относятся только к текущей вкладке. При прокрутке меняется рисунок под списком, не его разметка. */
private class WallpaperShadows {
    var origin by mutableStateOf(Offset.Zero)
    val controls = mutableStateMapOf<Any, Rect>()
}
private val LocalShadows = staticCompositionLocalOf<WallpaperShadows?> { null }

@Composable
internal fun Modifier.wallpaperShadow(heading: Boolean = false): Modifier {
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
internal fun TodayWallpaper(content: @Composable (Modifier) -> Unit) {
    val shadows = if (hasWallpaper()) remember { WallpaperShadows() } else null
    CompositionLocalProvider(LocalShadows provides shadows) {
        content(Modifier.wallpaper())
    }
}

internal class PanoramaTint(palette: ThemePalette, background: Color, primary: Color, tertiary: Color, dark: Boolean) {
    private val accent = lerp(primary, tertiary, .20f)
    private val low = if (dark) background else lerp(Color.Black, accent, .63f)
    private val high = if (dark) accent else background
    private val amount = when (palette) {
        ThemePalette.PIN -> 0f
        ThemePalette.TEMINAL -> .94f
        ThemePalette.GRAPHITE -> .85f
        else -> .58f
    }
    val filter = if (amount == 0f) null else panoramaFilter(low, high, amount)

    fun sky(original: Color): Color {
        val brightness = .2126f * original.red + .7152f * original.green + .0722f * original.blue
        return lerp(original, lerp(low, high, brightness), amount)
    }
}

/** В «Булавке» оставляем исходные краски. В остальных схемах тонируем по яркости пикселя,
 * сохраняя часть исходного цвета и все полутона. Это работает и с системной палитрой Android. */
private fun panoramaFilter(low: Color, high: Color, amount: Float): ColorFilter {
    val matrix = ColorMatrix()
    fun channel(row: Int, start: Float, end: Float) {
        val scale = (end - start) * amount
        matrix[row, 0] = .2126f * scale
        matrix[row, 1] = .7152f * scale
        matrix[row, 2] = .0722f * scale
        matrix[row, row] += 1f - amount
        matrix[row, 4] = start * amount * 255f
    }
    channel(0, low.red, high.red)
    channel(1, low.green, high.green)
    channel(2, low.blue, high.blue)
    return ColorFilter.colorMatrix(matrix)
}

@Composable
internal fun Modifier.wallpaper(previewLevel: Int? = null): Modifier {
    val wallpaper = LocalWallpaper.current ?: return this
    val style = LocalStyle.current
    val strength = (previewLevel ?: LocalPlanner.current.wallpaperLevel(style)) / 100f
    if (strength == 0f) return this
    val image = wallpaper.value
    val shadows = LocalShadows.current
    val muted = shadows == null && previewLevel == null
    val scene = style.panorama
    val scroll = if (previewLevel == null && ambientMotion()) remember { BackdropScroll() } else null
    val motion = if (scroll != null && LocalPlanner.current.parallaxEnabled) {
        rememberWallpaperMotion(scene, MaterialTheme.colorScheme.background.luminance() < .5f, scroll)
    } else null
    val input = if (motion != null) parallaxInput(motion) else this
    val opacity = strength * (if (muted) .18f else 1f)
    val still = if (scene == null) input.cityBackdrop(image, strength, muted, previewLevel != null, motion)
        else input.panoramaBackdrop(image, scene, opacity, previewLevel != null, motion)
    val base = if (scroll != null) {
        still.nestedScroll(scroll).liveBackdrop(scene, IntSize(image.width, image.height / 2 - 2), opacity, motion, scroll)
    } else still
    if (shadows == null) return base
    val colors = MaterialTheme.colorScheme
    val shade = if (style != PinStyle.HACKER) colors.background
        else if (colors.background.luminance() < .5f) lerp(colors.background, Color.Black, .5f * strength)
        else lerp(colors.background, colors.surfaceContainerLow, strength)
    return base.onGloballyPositioned { shadows.origin = it.positionInRoot() }.drawWithCache {
        onDrawBehind {
            for (bounds in shadows.controls.values) {
                val rect = bounds.translate(-shadows.origin)
                if (rect.bottom + 34.dp.toPx() >= size.height * .44f && rect.top < size.height) drawShadow(rect, shade)
            }
        }
    }
}

/** На телефоне обрезаем по фокусу, а в сверхшироком окне оставляем поля по бокам.
 * У всех пропорций окна один масштаб по обеим осям. */
internal fun Panorama.frame(view: Size, source: IntSize, preview: Boolean = false): IntRect {
    val aspect = source.width.toFloat() / source.height
    val preferred = minOf(view.width * height, view.height * .28f)
    val h = if (preview) view.height.roundToInt() else {
        maxOf(view.width / aspect, preferred).coerceAtMost(view.height * .48f).roundToInt()
    }
    val w = (h * aspect).roundToInt()
    val left = ((view.width - w) * if (w < view.width) .5f else focus).roundToInt()
    val bottom = view.height.roundToInt()
    return IntRect(left, bottom - h, left + w, bottom)
}

@Composable
private fun Modifier.panoramaBackdrop(
    image: ImageBitmap, scene: Panorama, alpha: Float, preview: Boolean, motion: WallpaperMotion?,
): Modifier {
    val colors = MaterialTheme.colorScheme
    val palette = LocalPalette.current
    val background = colors.background
    val dark = background.luminance() < .5f
    val original = if (dark) scene.night else scene.day
    return drawWithCache {
        // Один ресурс на тему. Берём половину без центрального шва, без второй копии пикселей.
        val slice = IntSize(image.width, image.height / 2 - 2)
        val source = IntOffset(0, if (dark) image.height - slice.height else 0)
        val frame = scene.frame(size, slice, preview)
        val top = frame.top.toFloat()
        val h = frame.height.toFloat()
        val edges = if (frame.left > 1) Brush.horizontalGradient(
            0f to background, .12f to background.copy(alpha = 0f),
            .88f to background.copy(alpha = 0f), 1f to background,
            startX = frame.left.toFloat(), endX = frame.right.toFloat(),
        ) else null
        val tint = PanoramaTint(palette, background, colors.primary, colors.tertiary, dark)
        val depth = WallpaperDepth(scene, frame, dark, background == Color.Black, tint::sky)
        val artwork = WallpaperArtwork(image, frame, source, slice, tint.filter)
        val sky = lerp(background, tint.sky(original), alpha)
        val start = top - h * if (size.width < size.height) .10f else .32f
        val upper = Brush.verticalGradient(listOf(background, sky), startY = start, endY = top)
        val fade = Brush.verticalGradient(listOf(sky, sky.copy(alpha = 0f)), startY = top, endY = top + h * scene.fade)
        onDrawWallpaper(frame, motion, preview) { movement ->
            drawRect(background)
            if (frame.width > 0 && frame.height > 0) clipRect {
                drawRect(upper, size = size.copy(height = top))
                artwork.draw(this, depth, alpha, movement)
                drawRect(fade, topLeft = Offset(0f, top), size = size.copy(height = h))
                depth.drawLight(this, alpha)
                if (edges != null) drawRect(edges)
            }
        }
    }
}
