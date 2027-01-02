package com.sonnik.pin.ui

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.exp

/** Указатель и датчик задают цель в диапазоне от -1 до 1. Положение читается
 * только при рисовании. После остановки не запрашиваем дополнительные кадры. */
internal class WallpaperMotion(scene: Panorama?, dark: Boolean, private val scroll: BackdropScroll? = null) {
    // При прокрутке удерживаем и промежуточный кадр, даже если мышь уже указывает дальше.
    val stationary get() = scroll?.paused == true || position == target

    var target by mutableStateOf(Offset.Zero)
        private set
    var position by mutableStateOf(Offset.Zero)
        private set
    val relief by lazy { WallpaperRelief(scene, dark) }

    fun aim(point: Offset) {
        if (!point.x.isFinite() || !point.y.isFinite()) return
        val next = Offset(point.x.coerceIn(-1f, 1f), point.y.coerceIn(-1f, 1f))
        if (next == Offset.Zero || (next - target).getDistanceSquared() >= .0001f) target = next
    }

    fun reset() {
        target = Offset.Zero
        position = Offset.Zero
    }

    fun advance(millis: Float) {
        val next = lerp(position, target, 1f - exp(-millis.coerceIn(0f, 50f) / 85f))
        position = if ((next - target).getDistanceSquared() < .000009f) target else next
    }

    suspend fun follow() {
        snapshotFlow { if (scroll?.paused == true) null else target }.collect { next ->
            if (next == null) return@collect
            var previous = 0L
            while (!stationary) withFrameNanos { time ->
                if (scroll?.paused == true) return@withFrameNanos
                advance(if (previous == 0L) 16f else (time - previous) / 1_000_000f)
                previous = time
            }
        }
    }
}

@Composable
internal fun rememberWallpaperMotion(scene: Panorama?, dark: Boolean, scroll: BackdropScroll? = null): WallpaperMotion {
    val motion = remember(scene, dark, scroll) { WallpaperMotion(scene, dark, scroll) }
    LaunchedEffect(motion) { motion.follow() }
    return motion
}

// Сетка покрывает весь исходник. У каждой половины дневной/ночной панорамы 24 ряда.
internal const val MESH_COLUMNS = 96
internal const val MESH_ROWS = 48

/** Карта из тех же контуров, что у освещения. На границах планов плавно
 * растягиваем соседние пиксели. Так из-под силуэтов не выглядывают их копии.
 * Крайние вершины закреплены, включая шов между днём и ночью. */
internal class WallpaperRelief(scene: Panorama?, dark: Boolean) {
    val rows = if (scene == null) MESH_ROWS else MESH_ROWS / 2
    private val stride = MESH_COLUMNS + 1
    private val depths = FloatArray(stride * (rows + 1))
    private val maskPixels = IntArray(depths.size)

    init {
        val layers = WallpaperLayers(scene, IntRect(0, 0, MESH_COLUMNS, rows), dark)
        val mask = ImageBitmap(stride, rows + 1)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(mask), Size(stride.toFloat(), rows + 1f)) {
            drawRect(Color.Black)
            translate(.5f, .5f) {
                layers.main(this) { drawRect(Color.Red) }
                layers.foreground(this) { drawRect(Color.Green) }
            }
        }
        mask.readPixels(maskPixels)
        fun tone(i: Int) = ((maskPixels[i] shr 16 and 255) * .53f + (maskPixels[i] shr 8 and 255)) / 255f
        for (row in 1 until rows) for (column in 1 until MESH_COLUMNS) {
            val i = row * stride + column
            fun line(j: Int) = tone(j - 1) + 2 * tone(j) + tone(j + 1)
            val average = (line(i - stride) + 2 * line(i) + line(i + stride)) / 16f
            depths[i] = average * 1.4f - .4f
        }
    }

    // Оттенки маски кодируют вклад каждого плана. При движении задаём
    // прозрачность вершинам и рисуем всю сетку за один проход. На Android
    // drawBitmapMesh может игнорировать прозрачность самой кисти.
    fun colors(opacity: Float, firstRow: Int): IntArray {
        val far = distantOpacity(opacity)
        val middle = subjectOpacity(opacity)
        val colors = IntArray(stride * (MESH_ROWS + 1))
        for (i in maskPixels.indices) {
            val mask = maskPixels[i]
            val alpha = 255 * far + (mask shr 16 and 255) * (middle - far) + (mask shr 8 and 255) * (opacity - far)
            colors[firstRow * stride + i] = ((alpha + .5f).toInt() shl 24) or 0xFFFFFF
        }
        return colors
    }

    fun depth(column: Int, row: Int) = depths[row * stride + column]

    // Блики используют то же смещение, что и пиксели под ними.
    fun at(x: Float, y: Float): Float {
        val u = x.coerceIn(0f, 1f) * MESH_COLUMNS
        val v = y.coerceIn(0f, 1f) * rows
        val i = u.toInt().coerceAtMost(MESH_COLUMNS - 1)
        val j = v.toInt().coerceAtMost(rows - 1)
        fun line(row: Int) = depth(i, row) + (depth(i + 1, row) - depth(i, row)) * (u - i)
        return line(j) + (line(j + 1) - line(j)) * (v - j)
    }
}

internal fun Density.wallpaperShift(size: IntSize, motion: WallpaperMotion?): Offset {
    val point = motion?.position ?: return Offset.Zero
    // Не больше половины шага сетки даже в маленьком окне.
    return Offset(point.x * minOf(9.dp.toPx(), size.width * .5f / MESH_COLUMNS),
        point.y * minOf(5.dp.toPx(), size.height * .5f / MESH_ROWS))
}

/** Геометрия исходного изображения и текстура живут в drawWithCache. При
 * движении меняются только координаты вершин видимой части изображения. */
internal class WallpaperMesh(
    image: ImageBitmap, frame: IntRect, source: IntOffset, slice: IntSize,
) {
    private val texture = WallpaperTexture(image, MESH_COLUMNS, MESH_ROWS)
    private val original = FloatArray((MESH_COLUMNS + 1) * (MESH_ROWS + 1) * 2) { i ->
        val x = i / 2 % (MESH_COLUMNS + 1)
        val y = i / 2 / (MESH_COLUMNS + 1)
        if (i % 2 == 0) frame.left + frame.width * (x.toFloat() / MESH_COLUMNS)
        else frame.top + (image.height * (y.toFloat() / MESH_ROWS) - source.y) * frame.height / slice.height
    }
    private val firstRow = if (source.y == 0) 0 else MESH_ROWS / 2
    internal val points = original.copyOf()

    fun move(relief: WallpaperRelief, shift: Offset) {
        for (y in 1 until relief.rows) for (x in 1 until MESH_COLUMNS) {
            val i = ((y + firstRow) * (MESH_COLUMNS + 1) + x) * 2
            val weight = relief.depth(x, y)
            points[i] = original[i] + shift.x * weight
            points[i + 1] = original[i + 1] + shift.y * weight
        }
    }

    private var lastAlpha = -1f
    private lateinit var colors: IntArray

    fun draw(scope: DrawScope, relief: WallpaperRelief, alpha: Float, filter: ColorFilter?) {
        if (alpha != lastAlpha) {
            colors = relief.colors(alpha, firstRow)
            lastAlpha = alpha
        }
        texture.draw(scope, points, colors, filter)
    }
}

internal class WallpaperArtwork(
    private val image: ImageBitmap, private val frame: IntRect, private val source: IntOffset,
    private val slice: IntSize, private val filter: ColorFilter?,
) {
    private val mesh by lazy { WallpaperMesh(image, frame, source, slice) }

    fun draw(scope: DrawScope, depth: WallpaperDepth, alpha: Float, motion: WallpaperMotion?) = with(scope) {
        val shift = wallpaperShift(frame.size, motion)
        val relief = if (shift == Offset.Zero) null else motion?.relief
        depth.move(shift, relief)
        if (relief == null) {
            depth.layers.artwork(this, alpha) { level ->
                drawImage(image, srcOffset = source, srcSize = slice, dstOffset = frame.topLeft,
                    dstSize = frame.size, colorFilter = filter, alpha = level)
            }
        } else {
            mesh.move(relief, shift)
            // Android использует весь исходник. Ограничиваем вывод выбранной половиной.
            clipRect(frame.left.toFloat(), frame.top.toFloat(), frame.right.toFloat(), frame.bottom.toFloat()) {
                mesh.draw(this, relief, alpha, filter)
            }
        }
    }
}
