package com.sonnik.pin.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sonnik.pin.engine.tr
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal fun parallaxHint() = tr("Слои смещаются при наклоне телефона")

/** Отсчёт от того, как пользователь держал телефон при открытии экрана.
 * Оси датчика привязаны к корпусу и сами при повороте экрана не меняются. */
internal class WallpaperTilt {
    private var orientation = -1
    private var neutral = Offset.Zero

    fun sample(x: Float, y: Float, z: Float, rotation: Int): Offset? {
        val length = sqrt(x * x + y * y + z * z)
        if (length !in 7f..13f) return null
        val (right, up) = when (rotation) {
            Surface.ROTATION_90 -> Offset(-y, x)
            Surface.ROTATION_180 -> Offset(-x, -y)
            Surface.ROTATION_270 -> Offset(y, -x)
            else -> Offset(x, y)
        }
        val angles = Offset(atan2(right, sqrt(up * up + z * z)), atan2(up, z))
        if (orientation != rotation) {
            orientation = rotation
            neutral = angles
        }
        // Мелкую дрожь игнорируем. При наклоне на 15° достигаем предела.
        fun axis(delta: Float): Float {
            val angle = atan2(sin(delta), cos(delta))
            val magnitude = ((abs(angle) - .015f) / .245f).coerceIn(0f, 1f)
            return if (angle < 0f && magnitude > 0f) -magnitude else magnitude
        }
        return Offset(axis(angles.x - neutral.x), axis(angles.y - neutral.y))
    }
}

@Composable
internal fun Modifier.parallaxInput(motion: WallpaperMotion): Modifier {
    val manager = LocalContext.current.getSystemService(SensorManager::class.java) ?: return this
    val view = LocalView.current
    LifecycleResumeEffect(manager, view, motion) {
        val tilt = WallpaperTilt()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val v = event.values
                val rotation = view.display?.rotation ?: return
                tilt.sample(v[0], v[1], v[2], rotation)?.let { motion.aim(it) }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        fun listen(type: Int): Boolean {
            val sensor = manager.getDefaultSensor(type) ?: return false
            return manager.registerListener(listener, sensor, 33_333)
        }
        if (!listen(Sensor.TYPE_GRAVITY)) listen(Sensor.TYPE_ACCELEROMETER)
        onPauseOrDispose {
            manager.unregisterListener(listener)
            motion.reset()
        }
    }
    return this
}

// Android хранит команды рисования в аппаратном слое самой системы.
@Suppress("UNUSED_PARAMETER")
internal fun CacheDrawScope.onDrawWallpaper(
    frame: IntRect, motion: WallpaperMotion?, preview: Boolean, paint: DrawScope.(WallpaperMotion?) -> Unit,
) = onDrawBehind { paint(motion) }

// drawBitmapMesh поддерживает аппаратную отрисовку и на Android 8–9.
internal class WallpaperTexture(image: ImageBitmap, private val columns: Int, private val rows: Int) {
    private val bitmap = image.asAndroidBitmap()
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val tint = Paint()

    fun draw(scope: DrawScope, points: FloatArray, colors: IntArray, filter: ColorFilter?) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        // Некоторые реализации Canvas не выводят сетку с ColorFilter.
        // Тонируем только видимую часть панорамы после отрисовки сетки.
        if (filter != null) {
            tint.colorFilter = filter
            canvas.saveLayer(null, tint.asFrameworkPaint())
        }
        try {
            canvas.drawBitmapMesh(bitmap, columns, rows, points, 0, colors, 0, paint)
        } finally {
            if (filter != null) canvas.restore()
        }
    }
}
