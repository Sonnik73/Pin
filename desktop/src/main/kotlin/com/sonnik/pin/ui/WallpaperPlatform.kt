package com.sonnik.pin.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import com.sonnik.pin.engine.tr
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.VertexMode

internal fun parallaxHint() = tr("Слои смещаются при движении мыши")

// Только наблюдаем до обработки события дочерними кнопками и списками.
@Composable
internal fun Modifier.parallaxInput(motion: WallpaperMotion): Modifier = pointerInput(motion) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            when (event.type) {
                PointerEventType.Exit -> motion.aim(Offset.Zero)
                PointerEventType.Enter, PointerEventType.Move -> {
                    val point = event.changes.firstOrNull { it.type == PointerType.Mouse }?.position ?: continue
                    if (size.width > 0 && size.height > 0) {
                        motion.aim(Offset(2f * point.x / size.width - 1f, 2f * point.y / size.height - 1f))
                    }
                }
            }
        }
    }
}

internal class WallpaperTexture(image: ImageBitmap, columns: Int, rows: Int) {
    private val paint = Paint().apply {
        shader = image.asSkiaBitmap().makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, null)
    }
    private val uv = FloatArray((columns + 1) * (rows + 1) * 2) { i ->
        if (i % 2 == 0) (i / 2 % (columns + 1)) * image.width.toFloat() / columns
        else (i / 2 / (columns + 1)) * image.height.toFloat() / rows
    }
    private val triangles = ShortArray(columns * rows * 6).apply {
        var i = 0
        for (y in 0 until rows) for (x in 0 until columns) {
            val a = y * (columns + 1) + x
            val b = a + columns + 1
            this[i++] = a.toShort()
            this[i++] = b.toShort()
            this[i++] = (a + 1).toShort()
            this[i++] = (a + 1).toShort()
            this[i++] = b.toShort()
            this[i++] = (b + 1).toShort()
        }
    }

    fun draw(scope: DrawScope, points: FloatArray, colors: IntArray, filter: ColorFilter?) {
        paint.colorFilter = filter
        scope.drawContext.canvas.nativeCanvas.drawVertices(
            VertexMode.TRIANGLES, points, colors, uv, triangles, BlendMode.MODULATE, paint.asFrameworkPaint(),
        )
    }
}
