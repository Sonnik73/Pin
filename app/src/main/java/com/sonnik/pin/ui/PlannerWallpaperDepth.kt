package com.sonnik.pin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntRect

/** Растягиваем единичную кисть по осям. Неподвижный свет и анимация используют один приём. */
internal fun DrawScope.drawHalo(brush: Brush, at: Offset, rx: Float, ry: Float, opacity: Float) {
    if (opacity <= 0f || rx <= 0f || ry <= 0f) return
    withTransform({
        translate(at.x, at.y)
        scale(rx, ry, Offset.Zero)
    }) { drawCircle(brush, 1f, Offset.Zero, alpha = opacity) }
}

/** Неподвижный свет рисуется вместе с панорамой, под бликами и защитой текста.
 * Все точки заданы в координатах рисунка, поэтому при обрезке и в настройках
 * свет остаётся у своего источника. Кисти создаются только в drawWithCache. */
internal class WallpaperDepth(
    scene: Panorama?, private val frame: IntRect, dark: Boolean, black: Boolean, tint: (Color) -> Color,
) {
    val layers = WallpaperLayers(scene, frame, dark)
    private val width = frame.width.toFloat()
    private val height = frame.height.toFloat()
    private fun point(x: Float, y: Float) = Offset(frame.left + width * x, frame.top + height * y)

    // Шпиль, луна над крышами, северное сияние или солнце, луна на бумаге,
    // просвет в облаках и диск над волнами.
    private val source = when (scene) {
        null -> point(.84f, .085f)
        Panorama.TOWN -> point(.806f, .16f)
        Panorama.LAKE -> if (dark) point(.60f, .31f) else point(.65f, .195f)
        Panorama.SKETCH -> point(.50f, .15f)
        Panorama.CLOUDS -> point(.823f, .185f)
        Panorama.WAVES -> point(.893f, .428f)
    }
    private val light = tint(when (scene) {
        null -> Color(0xFF149FFF)
        Panorama.LAKE -> if (dark) Color(0xFF54F7CA) else Color(0xFFFFF2BA)
        Panorama.TOWN, Panorama.CLOUDS -> Color(0xFFFFBB6A)
        Panorama.SKETCH -> if (dark) Color(0xFFBADBFF) else Color(0xFFFFDB93)
        Panorama.WAVES -> Color(0xFFFF8774)
    })
    // В режиме AMOLED оставляем чистый чёрный над верхней кромкой рисунка.
    private val air = if (black) null else glow(light, if (dark) .22f else .26f)
    private val radius = (height * .30f).let { if (black) minOf(it, source.y - frame.top) else it }
    private val beacon = if (scene == null) glow(lerp(light, Color.White, .84f), .95f) else null
    private val radiance = when {
        !dark -> glow(lerp(light, Color.White, .86f), .74f)
        scene == null -> glow(light, .36f)
        else -> glow(lerp(light, Color.White, .30f), .47f)
    }
    private val mist = glow(lerp(light, Color.White, if (dark) .22f else .64f), if (dark) .25f else .38f)
    private val horizon = when (scene) {
        null -> point(.40f, .72f)
        Panorama.LAKE -> point(.42f, .72f)
        Panorama.WAVES, Panorama.CLOUDS -> point(.49f, .76f)
        Panorama.TOWN, Panorama.SKETCH -> point(.44f, .54f)
    }
    private val shade = lerp(Color.Black, light, if (dark) .035f else .14f)
    // Свет за силуэтом не попадает на него. Для города берём центр башни,
    // на остальных рисунках — кота, в «Мягком объёме» — корзину шара.
    private val focus = when (scene) {
        null -> point(.84f, .52f)
        Panorama.TOWN -> point(.673f, .62f)
        Panorama.LAKE -> point(.628f, .76f)
        Panorama.SKETCH -> point(.624f, .56f)
        Panorama.CLOUDS -> point(.638f, .65f)
        Panorama.WAVES -> point(.64f, .73f)
    }
    private val backlight = glow(lerp(light, Color.White, if (dark) .12f else .7f), if (dark) .48f else .66f)
    private val highlight = glow(lerp(light, Color.White, .46f), if (dark) .25f else .14f)
    private val reflection = if (scene == null) glow(light, .44f) else null
    private val shore = point(.84f, .79f)
    private val foreground = Brush.verticalGradient(
        0f to shade.copy(alpha = 0f), .38f to shade.copy(alpha = if (dark) .10f else .04f),
        .80f to shade.copy(alpha = if (dark) .18f else .105f),
        1f to shade.copy(alpha = if (dark) .66f else .28f),
        startY = frame.top.toFloat(), endY = frame.bottom.toFloat(),
    )

    private fun glow(color: Color, power: Float) = Brush.radialGradient(
        0f to color.copy(alpha = power), .24f to color.copy(alpha = power * .60f),
        .56f to color.copy(alpha = power * .20f), .84f to color.copy(alpha = power * .032f),
        1f to color.copy(alpha = 0f),
        center = Offset.Zero, radius = 1f,
    )

    private var lightPosition = source
    fun move(shift: Offset, relief: WallpaperRelief?) {
        layers.shift = shift
        lightPosition = if (relief == null) source else source + shift *
            relief.at((source.x - frame.left) / width, (source.y - frame.top) / height)
    }

    fun drawLight(scope: DrawScope, opacity: Float) {
        layers.distant(scope) {
            if (air != null) drawHalo(air, lightPosition, width * .59f, height * 1.26f, opacity)
            drawHalo(radiance, lightPosition, radius, radius, opacity)
            drawHalo(mist, horizon, width * .29f, height * .155f, opacity)
            drawHalo(backlight, focus, height * .57f, height * .51f, opacity)
        }
        layers.main(scope) {
            drawHalo(highlight, lightPosition, height * .65f, height * .76f, opacity)
        }
        layers.foreground(scope) {
            drawRect(foreground, alpha = opacity)
            if (reflection != null) drawHalo(reflection, shore, height * .13f, height * .25f, opacity)
        }
        // Точка на антенне излучает свет в обе стороны от контура шпиля.
        if (beacon != null) with(scope) {
            drawHalo(beacon, lightPosition, height * .13f, height * .008f, opacity)
            drawHalo(beacon, lightPosition, height * .014f, height * .045f, opacity)
        }
    }
}
