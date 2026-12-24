package com.sonnik.pin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle
import kotlin.math.min

/** Текст получает всю ширину. Рисунок занимает только свободный край, даже при увеличенном шрифте. */
@Composable
internal fun ProgressArt(enabled: Boolean, content: @Composable () -> Unit) {
    val style = LocalStyle.current
    if (!enabled || !style.illustrated) {
        content()
        return
    }
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val night = colors.background.luminance() < .5f
    val tint = when (style) {
        PinStyle.NORTH -> if (night) Color(0xFF173947) else Color(0xFFD5EEEF)
        PinStyle.NOTEBOOK -> lerp(colors.background, colors.onSurface, .04f)
        else -> Color.Transparent
    }
    val paper = Modifier.drawBehind {
        if (style != PinStyle.ENAMEL) drawRect(tint)
        if (style == PinStyle.NOTEBOOK) {
            val step = 19.dp.toPx()
            var y = step
            while (y < size.height) {
                drawLine(colors.onSurface.copy(alpha = .06f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                y += step
            }
        }
    }
    Layout(modifier = paper, content = {
        Box { content() }
        Canvas(Modifier) {
            if (size.height == 0f || size.width < 32.dp.toPx()) return@Canvas
            when (style) {
                PinStyle.ENAMEL -> {
                    drawRect(Brush.radialGradient(
                        listOf(accent.copy(alpha = .14f), Color.Transparent),
                        center = Offset(size.width - size.minDimension / 2, size.height / 2),
                        radius = size.minDimension / 2,
                    ))
                    illustration(70f, 76f, 68f) { pushPin(accent, note = true) }
                }
                PinStyle.NOTEBOOK -> illustration(104f, 70f, 106f) { plane(accent, colors.surfaceContainer) }
                PinStyle.NORTH -> landscape(night, tint)
                else -> Unit
            }
        }
    }) { parts, bounds ->
        val text = parts[0].measure(bounds.copy(minWidth = 0))
        val width = if (bounds.hasBoundedWidth) bounds.maxWidth else text.width
        val art = parts[1].measure(Constraints.fixed(width - text.width, text.height))
        layout(width, text.height) {
            text.placeRelative(0, 0)
            art.placeRelative(text.width, 0)
        }
    }
}

internal inline fun DrawScope.illustration(width: Float, height: Float, maxDp: Float, block: DrawScope.() -> Unit) {
    val scale = min(min(size.width, maxDp.dp.toPx()) / width, size.height / height)
    val gap = size.width - width * scale
    val left = gap - min(8.dp.toPx(), gap / 2)
    withTransform({
        translate(left, (size.height - height * scale) / 2)
        scale(scale, scale, Offset.Zero)
    }, block)
}

internal fun DrawScope.pushPin(accent: Color, note: Boolean) {
    if (note) rotate(-13f, Offset(27f, 46f)) {
        drawRoundRect(Color(0x30000000), Offset(4f, 25f), Size(41f, 45f), CornerRadius(5f))
        drawRoundRect(Color(0xFFFFF1D6), Offset(4f, 22f), Size(41f, 45f), CornerRadius(5f))
        repeat(5) {
            val y = 33f + it * 6
            drawLine(Color(0xFFD0AF8B), Offset(10f, y), Offset(39f, y), .7f)
        }
    }
    val light = lerp(accent, Color.White, .42f)
    val deep = lerp(accent, Color.Black, .32f)
    val bevel = Brush.verticalGradient(listOf(light, accent, deep), 28f, 41f)
    rotate(40f, Offset(36f, 35f)) {
        drawLine(Color(0xFF708599), Offset(36f, 39f), Offset(36f, 67f), 3f, StrokeCap.Round)
        drawRoundRect(Brush.horizontalGradient(listOf(deep, accent, light), 26f, 46f),
            Offset(26f, 14f), Size(20f, 20f), CornerRadius(4f))
        drawRoundRect(bevel, Offset(17f, 28f), Size(38f, 13f), CornerRadius(7f))
        drawRoundRect(Brush.verticalGradient(listOf(light, accent, deep), 5f, 20f),
            Offset(21f, 5f), Size(30f, 15f), CornerRadius(7f))
        drawLine(Color.White.copy(alpha = .6f), Offset(27f, 8f), Offset(36f, 8f), 2f, StrokeCap.Round)
    }
}

private fun DrawScope.plane(ink: Color, paper: Color) {
    val trail = Path().apply {
        moveTo(2f, 63f)
        cubicTo(19f, 42f, 31f, 75f, 44f, 51f)
        cubicTo(53f, 33f, 23f, 50f, 40f, 57f)
        quadraticTo(54f, 64f, 65f, 43f)
    }
    drawPath(trail, ink, style = Stroke(1.3f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 3f))))
    val sheet = polygon(34f, 23f, 94f, 5f, 80f, 55f, 66f, 42f, 56f, 49f, 54f, 32f)
    drawPath(sheet, paper)
    drawPath(sheet, ink, style = Stroke(1.8f))
    drawPath(polygon(56f, 49f, 60f, 36f, 94f, 5f, 54f, 32f), ink)
    drawLine(ink, Offset(60f, 36f), Offset(80f, 55f), 1.6f)
}

private fun polygon(vararg points: Float) = Path().apply {
    moveTo(points[0], points[1])
    for (i in 2 until points.size step 2) lineTo(points[i], points[i+1])
    close()
}

/** В Windows фон рисуется только под последней карточкой в правой колонке. */
@Composable
internal fun NorthShore(modifier: Modifier) {
    val background = MaterialTheme.colorScheme.background
    val night = background.luminance() < .5f
    Canvas(modifier) {
        if (size.width > 0 && size.height >= 80.dp.toPx()) landscape(night, background, fadeTop = true)
    }
}

private fun DrawScope.landscape(night: Boolean, background: Color, fadeTop: Boolean = false) {
    val scale = min(size.width / (if (fadeTop) 156f else 104f), size.height / 96f)
    val width = size.width / scale
    fun tone(day: Long, dark: Long) = Color(if (night) dark else day)
    clipRect {
        withTransform({
            translate(0f, size.height - 96 * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            drawRect(Brush.verticalGradient(listOf(tone(0xFF8DCCE6, 0xFF183455), tone(0xFFFFE9BC, 0xFF69BFB4)), 0f, 68f), size = Size(width, 96f))
            if (night) repeat(28) {
                drawCircle(Color.White.copy(alpha = .7f), .45f, Offset((it * 79f) % width, it * 13f % 39f))
            }
            val sun = Offset(width - 62f, 35f)
            drawCircle(Brush.radialGradient(listOf(Color(0xA6FFF6C5), Color.Transparent), sun, 30f), 30f, sun)
            drawCircle(Color(0xFFFFF6D5), 10f, sun)
            drawPath(polygon(0f, 45f, width*.26f, 34f, width*.54f, 50f, width, 35f, width, 67f, 0f, 67f),
                tone(0xFF92BFC7, 0xFF4CA1AC))
            drawPath(polygon(0f, 36f, width*.26f, 48f, width*.46f, 55f, width-32, 24f, width-24, 28f,
                width-10, 20f, width, 31f, width, 66f, 0f, 66f), tone(0xFF6191A7, 0xFF38768C))
            drawPath(polygon(width-47, 38f, width-32, 24f, width-24, 28f, width-10, 20f, width, 31f,
                width-9, 26f, width-16, 34f, width-22, 30f, width-30, 36f, width-31, 29f),
                tone(0xFFFFFCF2, 0xFFA3D8EA))
            drawPath(polygon(0f, 53f, width*.5f, 61f, width, 39f, width, 72f, 0f, 72f),
                tone(0xFF488395, 0xFF235674))
            drawRect(tone(0xFF8ECBD2, 0xFF266278), Offset(0f, 65f), Size(width, 31f))
            repeat(10) {
                val x = sun.x + (it*7 % 11 - 7)
                val y = 66f + it * 2.2f
                drawLine(Color(0xA6FFF6C5), Offset(x, y), Offset(x + 4f + it % 8, y), .7f)
            }
            val shore = tone(0xFF104455, 0xFF081922)
            drawPath(polygon(0f, 61f, width*.46f, 75f, width*.24f, 79f, width*.58f, 94f, width-28, 83f,
                width-45, 80f, width, 64f, width, 96f, 0f, 96f), shore)
            repeat(10) {
                val x = width - 4f - it * 3.6f
                val y = 71f + it * 2.1f
                val h = 12f + (it*11 % 19)
                for (j in 0..2) {
                    val r = 2f + j
                    val base = y - j*h*.20f
                    drawPath(polygon(x-r, base, x, base-h*.55f, x+r, base), shore)
                }
            }
            drawRect(Brush.horizontalGradient(listOf(background, background.copy(alpha = 0f)), 0f, width*.47f), size = Size(width, 96f))
            drawRect(Brush.verticalGradient(listOf(background, background.copy(alpha = 0f)), 0f, if (fadeTop) 40f else 10f), size = Size(width, 96f))
        }
    }
}
