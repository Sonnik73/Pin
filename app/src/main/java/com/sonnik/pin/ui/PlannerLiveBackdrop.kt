package com.sonnik.pin.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Прокрутка списка, в том числе по инерции, не должна двигать ещё и панораму.
 * Не забираем ни одного пикселя у дочерних списков. Состояние читается только
 * в часах фона и при слежении за указателем, список не пересобирается. */
internal class BackdropScroll : NestedScrollConnection {
    var paused by mutableStateOf(false)
        private set
    private var moving = false
    private var lastScroll = 0L

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available != Offset.Zero) {
            moving = true
            paused = true
        }
        return Offset.Zero
    }

    fun frame(nanos: Long) {
        if (moving) {
            lastScroll = nanos
            moving = false
        } else if (paused && nanos - lastScroll >= 150_000_000L) {
            paused = false
        }
    }
}

// 360 положений за 24 секунды. Время остановки не прибавляем к фазе бликов.
@Composable
private fun backdropClock(scroll: BackdropScroll): State<Float> {
    val clock = remember(scroll) { mutableFloatStateOf(0f) }
    LaunchedEffect(scroll) {
        var previous: Long? = null
        var phase = 0L
        while (true) withInfiniteAnimationFrameNanos { time ->
            val last = previous
            val stopped = scroll.paused
            scroll.frame(time)
            if (last != null && !stopped) {
                phase = (phase + time - last) % 24_000_000_000L
                clock.floatValue = (phase * 360 / 24_000_000_000L) / 360f
            }
            previous = time
        }
    }
    return clock
}

@Composable
internal fun Modifier.liveBackdrop(
    scene: Panorama?, source: IntSize, opacity: Float, motion: WallpaperMotion?, scroll: BackdropScroll,
): Modifier {
    val clock = backdropClock(scroll)
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val accent = if (scene == null) hackerAccents().first else colors.primary
    val light = lerp(accent, Color.White, if (dark) .32f else .08f)
    // Изменение времени перерисовывает только слой бликов между картинкой и интерфейсом.
    return graphicsLayer().drawWithCache {
        val frame = scene?.frame(size, source) ?: cityFrame(size)
        val width = frame.width.toFloat()
        val height = frame.height.toFloat()
        val lights = SceneLights(frame.size, scene, dark, light, opacity, motion)
        onDrawBehind {
            if (width > 0 && height > 0) clipRect {
                translate(frame.left.toFloat(), frame.top.toFloat()) {
                    clipRect(0f, 0f, width, height) { lights.draw(this, clock.value) }
                }
            }
        }
    }.graphicsLayer()
}

/** Координаты привязаны к исходной панораме, включая её обрезку на телефоне.
 * У неонового города собственное кадрирование (scene == null). */
internal class SceneLights(
    private val sizePx: IntSize, private val scene: Panorama?, dark: Boolean, private val ink: Color,
    private val opacity: Float, private val motion: WallpaperMotion? = null,
) {
    private val w = sizePx.width.toFloat()
    private val h = sizePx.height.toFloat()
    // Здесь начало координат уже перенесено в угол рисунка. Кадр и маски
    // не меняются при движении бликов.
    private val layers = WallpaperLayers(scene, IntRect(IntOffset.Zero, sizePx), dark)
    private val halo = Brush.radialGradient(listOf(ink, ink.copy(alpha = 0f)), Offset.Zero, 1f)
    private fun at(x: Float, y: Float): Offset {
        val point = Offset(w * x, h * y)
        if (layers.shift == Offset.Zero || motion == null) return point
        return point + layers.shift * motion.relief.at(x, y)
    }

    private fun DrawScope.glow(x: Float, y: Float, rx: Float, ry: Float, power: Float) {
        drawHalo(halo, at(x, y), rx * h, ry * h, power * opacity)
    }

    private fun pulse(t: Float) = (.5 - .5 * cos(2 * PI * t)).toFloat()

    fun draw(scope: DrawScope, time: Float) = with(scope) {
        layers.shift = wallpaperShift(sizePx, motion)
        when (scene) {
            null -> {
                // Окна башен и короткие дорожки света на воде.
                for (i in towers.indices) {
                    val x = towers[i].x
                    val y = towers[i].y
                    val power = pulse(time * (4 + i % 4) + i * .37f)
                    glow(x, y, .037f, .037f, power * .72f)
                    drawLine(ink, at(x - .003f, y), at(x + .003f, y), (h * .005f).coerceAtLeast(1f), alpha = opacity * power)
                    glow(x, .84f + .06f * power, .012f, .095f, power * .52f)
                }
                val x = (time * 3f) % 1f
                // Для узкой полоски света не нужна маска всех зданий на всю панораму.
                val center = at(x, .765f)
                val rx = .115f * h
                val ry = .018f * h
                clipRect(center.x - rx - 1f, center.y - ry - 1f, center.x + rx + 1f, center.y + ry + 1f) {
                    layers.distant(this) { drawHalo(halo, center, rx, ry, .8f * opacity) }
                }
            }
            Panorama.TOWN -> {
                // Фонарь на крыше, мансарда и циферблат.
                glow(.819f, .56f, .16f, .18f, .12f + .5f * pulse(time * 5))
                glow(.963f, .63f, .12f, .16f, .46f * pulse(time * 3 + .2f))
                glow(.518f, .49f, .07f, .10f, .5f * pulse(time * 4 + .6f))
            }
            Panorama.LAKE -> layers.distant(this) {
                glow(.35f + .26f * pulse(time), .25f, .91f, .14f, .22f * pulse(time * 2))
                for (i in 0..8) {
                    val t = (time * 3 + i * .381f) % 1f
                    val x = .18f + i * .086f + .047f * t
                    val y = .79f + .15f * ((i * .71f) % 1f)
                    glow(x, y, .18f, .012f, .70f * pulse(t))
                }
            }
            Panorama.SKETCH -> {
                // Короткий штрих карандаша следует по пунктиру за бумажным самолётиком.
                val head = (time * 3f % 1f) * 1.45f
                for (i in 0..8) {
                    val pos = (head - i * .024f) * (trail.size - 1)
                    if (pos < 0f || pos >= trail.size - 1) continue
                    val segment = pos.toInt()
                    val point = androidx.compose.ui.geometry.lerp(trail[segment], trail[segment + 1], pos - segment)
                    drawCircle(ink, h * .009f, at(point.x, point.y), alpha = opacity * (1f - i / 9f))
                }
            }
            Panorama.CLOUDS -> {
                glow(.64f, .38f, .37f, .39f, .34f * pulse(time * 5))
                layers.distant(this) {
                    for (i in 0..5) {
                        val t = (time * 2 + i * .37f) % 1f
                        glow(.19f + i * .12f + .07f * t, .74f - .5f * t, .019f, .019f, .78f * pulse(t))
                    }
                }
            }
            Panorama.WAVES -> {
                val x = (time * 2f) % 1f
                val y = .86f - .086f * cos(2 * PI * (x - .066f) / .81f).toFloat()
                layers.distant(this) { glow(x, y, .25f, .036f, .70f * pulse(x)) }
                glow(.893f, .428f, .19f, .19f, .34f * pulse(time * 4))
            }
        }
    }

    private companion object {
        val towers = listOf(Offset(.107f,.53f), Offset(.192f,.702f), Offset(.618f,.626f),
            Offset(.699f,.51f), Offset(.765f,.47f), Offset(.83f,.55f), Offset(.907f,.49f), Offset(.96f,.53f))
        val trail = listOf(Offset(.535f,.35f), Offset(.555f,.267f), Offset(.59f,.229f), Offset(.637f,.263f),
            Offset(.667f,.26f), Offset(.69f,.18f), Offset(.688f,.118f), Offset(.678f,.10f), Offset(.665f,.145f),
            Offset(.669f,.21f), Offset(.70f,.233f), Offset(.72f,.218f), Offset(.764f,.12f))
    }
}
