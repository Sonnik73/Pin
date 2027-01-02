package com.sonnik.pin.ui

import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntRect
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import kotlin.math.roundToInt

// Compose Desktop повторно проигрывает команды рисования при прокрутке. Skia
// хранит результат шейдера Picture в своём кэше и может освободить его при нехватке памяти.
private fun record(bounds: Rect, draw: (Canvas) -> Unit) = PictureRecorder().use { recorder ->
    draw(recorder.beginRecording(bounds))
    recorder.finishRecordingAsPicture()
}

private fun Picture.texture(filter: FilterMode): Shader {
    // Начало текстуры — левый верхний угол записанной области. Возвращаем
    // нижнюю часть фона на место, когда кэшируем её отдельно от неба.
    val origin = Matrix33.makeTranslate(cullRect.left, cullRect.top)
    return makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, filter, origin, null)
}

internal fun CacheDrawScope.onDrawWallpaper(
    frame: IntRect, motion: WallpaperMotion?, preview: Boolean, paint: DrawScope.(WallpaperMotion?) -> Unit,
): DrawResult {
    if (preview || size.isEmpty() || frame.width <= 0 || frame.height <= 0) {
        return onDrawBehind { paint(motion) }
    }
    // Рисунок, тонировка, силуэты и свет зависят от размера и темы. Блики,
    // тени под заголовками и содержимое списка остаются снаружи.
    val bounds = Rect.makeWH(size.width, size.height)
    val picture = record(bounds) {
        CanvasDrawScope().draw(this, layoutDirection, it.asComposeCanvas(), size) { paint(null) }
    }
    val base = Paint().apply { shader = picture.texture(FilterMode.NEAREST) }
    if (motion == null) return onDrawBehind { drawContext.canvas.nativeCanvas.drawRect(bounds, base) }

    val sky = Rect.makeWH(size.width, frame.top.toFloat())
    val art = Rect.makeLTRB(0f, frame.top.toFloat(), size.width, size.height)
    val warp by lazy { WallpaperWarp(picture, frame, motion.relief) }
    var last = Offset.Zero
    var settled: Paint? = null
    return onDrawBehind {
        val shift = wallpaperShift(frame.size, motion)
        val canvas = drawContext.canvas.nativeCanvas
        if (shift == Offset.Zero) {
            canvas.drawRect(bounds, base)
        } else {
            canvas.drawRect(sky, base)
            if (last != shift) {
                warp.move(shift)
                settled = null
                last = shift
            }
            // Во время прокрутки сохраняем даже промежуточный кадр.
            // После паузы первый же новый сдвиг сбросит кэш.
            if (settled == null && motion.stationary) {
                settled = Paint().apply {
                    record(art) { it.drawRect(art, warp.paint) }.use { shader = it.texture(FilterMode.NEAREST) }
                }
            }
            canvas.drawRect(art, settled ?: warp.paint)
        }
    }
}

// В каждом кадре читаем готовую глубину по координатам пикселя.
// Сам рисунок по-прежнему смещается с субпиксельной точностью.
private val parallaxEffect by lazy {
    RuntimeEffect.makeForShader("""
        uniform shader picture;
        uniform shader relief;
        uniform float2 shift;
        half4 main(float2 p) {
            float depth = (relief.eval(p).a * 255.0 - 128.0) / 127.0;
            return picture.eval(p - shift * depth);
        }
    """)
}

private class WallpaperWarp(image: Picture, frame: IntRect, relief: WallpaperRelief) {
    private val builder = RuntimeShaderBuilder(parallaxEffect)
    val paint = Paint()

    init {
        val w = MESH_COLUMNS + 1
        val h = relief.rows + 1
        // Значение 128 соответствует точно нулевому смещению на границе кадра.
        val pixels = ByteArray(w * h) {
            (128 + (relief.depth(it % w, it / w) * 127).roundToInt()).toByte()
        }
        image.texture(FilterMode.LINEAR).use { builder.child("picture", it) }
        val info = ImageInfo(w, h, ColorType.ALPHA_8, ColorAlphaType.PREMUL)
        // Интерполируем от центров крайних вершин, как WallpaperRelief.at.
        // Один байт на пиксель, один раз на размер и тему, только при первом движении.
        val area = Rect.makeWH(frame.width.toFloat(), frame.height.toFloat())
        val source = Rect.makeLTRB(.5f, .5f, w - .5f, h - .5f)
        val origin = Matrix33.makeTranslate(frame.left.toFloat(), frame.top.toFloat())
        Surface.makeRaster(ImageInfo(frame.width, frame.height, ColorType.ALPHA_8, ColorAlphaType.PREMUL)).use { mask ->
            Image.makeRaster(info, pixels, w).use { field ->
                mask.canvas.drawImageRect(field, source, area, SamplingMode.LINEAR, null, false)
            }
            mask.makeImageSnapshot().use { cached ->
                cached.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.DEFAULT, origin).use {
                    builder.child("relief", it)
                }
            }
        }
    }

    fun move(shift: Offset) {
        builder.uniform("shift", shift.x, shift.y)
        builder.makeShader(null).use { paint.shader = it }
    }
}
