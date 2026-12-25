package com.sonnik.pin.ui

import androidx.compose.animation.core.*
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.abs
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlin.math.min

// За один цикл глаза закрываются один раз. На завершение задачи кот кивает,
// приподнимает уши и ненадолго щурится, после последней остаётся улыбка.
internal data class PantherPose(val blink: Float = 0f, val ears: Float = 0f, val nod: Float = 0f)

internal fun pantherPose(idle: Float, reaction: Float): PantherPose {
    fun peak(t: Float, center: Float, radius: Float): Float {
        val x = (1f - abs(t - center) / radius).coerceIn(0f, 1f)
        return x * x * (3 - 2 * x)
    }
    return PantherPose(
        blink = maxOf(peak(idle, .21f, .17f), peak(reaction, .34f, .21f)),
        ears = 5f * peak(idle, .60f, .24f) + 10f * peak(reaction, .28f, .28f) - 4f * peak(reaction, .63f, .28f),
        nod = 5f * peak(reaction, .31f, .31f) - 1.5f * peak(reaction, .68f, .31f),
    )
}

/** Единый вектор для миниатюры, телефона и обеих раскладок настольного окна. */
@Composable
internal fun Panther(modifier: Modifier, primary: Color, second: Color, done: Boolean, reaction: State<Float>? = null) {
    // В миниатюре настроек нет источника реакций, она всегда статична.
    val idle = if (reaction != null && ambientMotion()) {
        rememberInfiniteTransition(label = "panther").animateFloat(0f, 1f, infiniteRepeatable(keyframes {
            durationMillis = 5600
            0f at 3800
            1f at 4600
        }), label = "blink")
    } else null
    val paint = remember(primary, second) { PantherPaint(primary, second) }
    Canvas(modifier) {
        val scale = min(size.width / 220f, min(size.height, 160.dp.toPx()) / 156f)
        if (scale <= 0f) return@Canvas
        withTransform({
            translate(size.width - 220f * scale, size.height - 156f * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            val pose = if (idle == null) PantherPose() else pantherPose(idle.value, reaction?.value ?: 1f)
            paint.draw(this, done, pose)
        }
    }
}

/** Контуры в системе координат 220 × 156. После close используем абсолютный M, чтобы Android и Skia одинаково начинали новый контур. */
private object Mask {
    private fun path(d: String) = PathParser().parsePathString(d).toPath()
    val traces = path("M38 52h15l14 14m-46 6h27L62 86m-26 8h13l6 6m124-49 14-14h27m-26 24h15l9-10M12 46h8m-4-4v8m28 66h8m-4-4v8M201 14v10m-5-5h10M32 126 86 83M66 148l81-66M175 130l48-41M39 36l41-31")
    val sparks = path("M24 52h11v1H24zM32 75h21v1H32zM38 77h7v1h-7zM37 97h8v2h-8zM182 48h30v2h-30zM198 52h11v1h-11zM202 73h15v3h-15z")
    val shoulder = path("M38 130l21-6 10-15 56 18 45-14 39 19 17 24H12Z")
    val jacket = path("M44 130l31-13 46 20-16 7-45-14-23 21 18-7-8 12H15Z")
    val hood = path("M121 135 69 114 47 87l9-34 40-30 30-7 32 9 36 31 7 34-21 25Z")
    val seam = path("m51 85 1-20 11-19 31-23 33-8-17 7-17 10-20 10ZM135 19l24 6 33 25 4 13-22-21Z")
    val ear = path("M66 74 61 14 95 36 83 63Z")
    val earEdge = path("m62 13 34 22-9 5-18-15-1 35-5-8ZM57 5l17 21-12-10 1 11ZM70 28l11 15-6-4-3 6Z")
    val earFold = path("m68 24 20 18-7 11 2-9-10-10 1 11-7 8ZM61 38l3 19-4 8-4-12 3 3-4-21Z")
    val face = path("M63 81 74 58 98 39 125 29 153 38 178 59 185 85 161 112 124 129 88 113Z")
    val brow = path("m61 80 13-29 31-20 20-3-29 15-21 16ZM126 28l29 8 30 28-23-15-13-9Z")
    val crest = path("m125 33 12 6-8 22-5 5-5-5-7-22Z")
    val shine = path("m118 37 6 11 6-11-6 6ZM64 77l13-20 31-19 15-6-27 13-14 14Z")
    val temple = path("m75 60 14-9 27-9-8 9 12 13 4 20-12-10-21-9 12-1Z")
    val cheek = path("m77 65 15 10-10-1 19 14-17-5 20 17-11-3 15 16-26-16-12-19 9 5Z")
    val ridge = path("m74 78 21 17-13-6 8 9-16-10 7 2Z")
    val planes = path("m83 83 15 5 12 11 6-13 3 10-11 8-8-4ZM89 65l18 2 10 12-17-9ZM123 76l-17-19-19 1 16-6-6 7 11 4Z")
    val whiskers = path("m105 101-26-5-24 4 26-7ZM100 103l-20 1-15 6 14-8ZM103 107l-17 1-14 8 13-6Z")
    val snout = path("M110 101 124 91 138 101 142 111 124 124 106 111Z")
    val nose = path("m115 94 9-2 9 2-9 6Z")
    val jaw = path("m108 104 10 4 6-6 6 6 10-4-10 8-6-4-6 4Z")
    val fangs = path("m110 107 5 3-1 7zM138 107l-5 3 1 7ZM115 94l9-2 9 2-9 1Z")
    val eyes = path("m79 64 34 13 6 7-20-2-9-6zM169 64l-34 13-6 7 20-2 9-6Z")
    val light = path("m85 67 22 9 9 6-20-7zM163 67l-22 9-9 6 20-7Z")
    val pupils = path("m99 70 4 2-2 9zM149 70l-4 2 2 9Z")
    val smile = path("m88 83 14-10 11 9-11-4zM160 83l-14-10-11 9 11-4Z")
    val collar = path("m41 102 36 9 44 24 4 21H95l-32-20zM207 102l-38 10-41 24-3 21h31l30-20Z")
    val folds = path("m42 102 36 9 43 25-42-17-22-6 15 19ZM207 102l-37 10-42 24 50-20 13-3-13 19ZM69 123l26 12-19-4 27 17-21-7ZM180 123l-26 12 19-4-27 17 21-7Z")
    val rim = path("m42 102 35 9 26 15-27-12-25-6 4 8ZM207 102l-38 10-23 14 26-11 26-6-6 12Z")
    val prompt = path("M114 140l5 5-5 5M121 149h9")
}

private class PantherPaint(val primary: Color, val second: Color) {
    private val black = Color(0xFF050914)
    private val silver = lerp(primary, Color.White, .72f)
    private val rim = Brush.horizontalGradient(listOf(primary, second), 65f, 182f)
    private val hood = Brush.horizontalGradient(listOf(
        lerp(black, primary, .67f), lerp(black, primary, .28f), Color(0xFF152737),
        Color(0xFF0B1628), lerp(black, second, .36f), lerp(black, second, .80f),
    ), 48f, 201f)
    private val steel = Brush.verticalGradient(listOf(silver, lerp(primary, black, .69f), black), 31f, 72f)
    private fun glow(center: Offset, radius: Float) = Brush.radialGradient(
        listOf(primary.copy(alpha = .46f), primary.copy(alpha = 0f)), center, radius)
    private val halo = glow(Offset(92f, 80f), 80f)
    private val left = glow(Offset(102f, 75f), 20f)
    private val right = glow(Offset(146f, 75f), 20f)

    fun draw(scope: DrawScope, done: Boolean, pose: PantherPose) = with(scope) {
        drawCircle(halo, 80f, Offset(92f, 80f))
        drawCircle(rim, 73f, Offset(124f, 84f), alpha = .45f, style = Stroke(.9f))
        drawPath(Mask.traces, rim, .6f, style = Stroke(1f))
        drawPath(Mask.sparks, rim)
        drawPath(Mask.shoulder, Color(0xFF091525))
        drawPath(Mask.jacket, hood, .45f)
        translate(top = pose.nod) { head(done, pose) }
        drawPath(Mask.collar, Color(0xFF091525))
        drawPath(Mask.folds, hood)
        drawPath(Mask.rim, rim)
        drawPath(Mask.prompt, primary, style = Stroke(2.4f))
    }

    private fun DrawScope.head(done: Boolean, pose: PantherPose) {
        drawPath(Mask.hood, hood)
        drawPath(Mask.seam, rim)
        mirrored { color ->
            rotate(pose.ears, Offset(78f, 59f)) {
                drawPath(Mask.ear, black)
                drawPath(Mask.earFold, Color(0xFF3C5071))
                drawPath(Mask.earEdge, color)
            }
        }
        drawPath(Mask.face, black)
        drawPath(Mask.brow, rim, .6f)
        drawPath(Mask.crest, steel, .65f)
        drawPath(Mask.shine, silver)
        mirrored { color ->
            drawPath(Mask.temple, Color(0xFF17283C))
            drawPath(Mask.cheek, Color(0xFF1E3348))
            drawPath(Mask.ridge, color, .74f)
            drawPath(Mask.planes, color, .24f)
            drawPath(Mask.whiskers, color)
        }
        drawPath(Mask.snout, Color(0xFF101C2C))
        drawPath(Mask.nose, Color(0xFF738C9C))
        drawPath(Mask.jaw, silver, .8f)
        drawPath(Mask.fangs, silver)
        if (done) {
            drawPath(Mask.smile, primary)
        } else scale(1f, 1f - .92f * pose.blink, Offset(124f, 77f)) {
            drawCircle(left, 20f, Offset(102f, 75f))
            drawCircle(right, 20f, Offset(146f, 75f))
            drawPath(Mask.eyes, primary)
            drawPath(Mask.light, silver)
            drawPath(Mask.pupils, black)
        }
    }

    private inline fun DrawScope.mirrored(block: DrawScope.(Color) -> Unit) {
        block(primary)
        withTransform({ scale(-1f, 1f, Offset(124f, 0f)) }) { block(second) }
    }
}
