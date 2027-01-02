package com.sonnik.pin.ui

import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.Surface
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.engine.PinStyle
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSensor

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w360dp-h720dp-mdpi")
class WallpaperParallaxTest {
    @get:Rule val compose = createAndroidComposeRule<QuickAddActivity>()

    @Test
    fun neutralPoseNoiseAndRotation() {
        val tilt = WallpaperTilt()
        assertNull(tilt.sample(0f, 0f, 0f, Surface.ROTATION_0))
        assertEquals(Offset.Zero, tilt.sample(0f, 8f, 6f, Surface.ROTATION_0))
        assertEquals(Offset.Zero, tilt.sample(.02f, 8f, 6f, Surface.ROTATION_0))
        val moved = checkNotNull(tilt.sample(3f, 9f, 3f, Surface.ROTATION_0))
        assertEquals(Offset(1f, 1f), moved)
        assertEquals(Offset.Zero, tilt.sample(9.8f, 0f, 0f, Surface.ROTATION_90))
        val landscape = checkNotNull(tilt.sample(9.8f, -2f, 0f, Surface.ROTATION_90))
        assertTrue(landscape.x > .5f)
        assertEquals(0f, landscape.y, .01f)
        assertEquals(Offset.Zero, tilt.sample(0f, 0f, 9.8f, Surface.ROTATION_180))
        assertTrue(tilt.sample(2f, 0f, 9.8f, Surface.ROTATION_180)!!.x < 0)
        assertEquals(Offset.Zero, tilt.sample(-9.8f, 0f, 0f, Surface.ROTATION_270))
        assertTrue(tilt.sample(-9.8f, -2f, 0f, Surface.ROTATION_270)!!.x < 0)
    }

    @Test
    fun onlyActiveFullWallpaperUsesTheSensor() {
        val manager = shadowOf(compose.activity.getSystemService(SensorManager::class.java)!!)
        val gravity = ShadowSensor.newInstance(Sensor.TYPE_GRAVITY)
        val accelerometer = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        manager.addSensor(gravity)
        manager.addSensor(accelerometer)
        val options = PlannerOptions()
        val focus = mutableStateOf(true)
        val window = object : WindowInfo { override val isWindowFocused get() = focus.value }
        val visible = mutableStateOf(true)
        val preview = mutableStateOf<Int?>(null)
        val image = Bitmap.createBitmap(32, 16, Bitmap.Config.ARGB_8888).asImageBitmap()
        compose.runOnUiThread {
            compose.activity.setContent {
                CompositionLocalProvider(
                    LocalWindowInfo provides window, LocalPaneVisible provides visible.value,
                    LocalPlanner provides options, LocalStyle provides PinStyle.HACKER,
                    LocalWallpaper provides if (options.wallpaperEnabled) lazyOf(image) else null,
                ) { Box(Modifier.fillMaxSize().wallpaper(preview.value)) }
            }
        }
        fun count(sensor: Sensor) = compose.runOnIdle { manager.listeners.count { manager.hasListener(it, sensor) } }
        assertEquals(1, count(gravity))
        assertEquals(0, count(accelerometer))
        val gates = listOf<(Boolean) -> Unit>(
            { options.parallaxEnabled = it },
            { focus.value = it },
            { visible.value = it },
            { options.wallpaperEnabled = it },
            { options.setWallpaperLevel(PinStyle.HACKER, if (it) 100 else 0) },
            { options.motionMode = if (it) MotionMode.FULL else MotionMode.MINIMAL },
            { options.motionMode = if (it) MotionMode.FULL else MotionMode.OFF },
            { preview.value = if (it) null else 75 },
        )
        for (gate in gates) {
            compose.runOnIdle { gate(false) }
            assertEquals(0, count(gravity))
            compose.runOnIdle { gate(true) }
            assertEquals(1, count(gravity))
        }
        compose.runOnIdle { options.parallaxEnabled = false }
        assertEquals(0, count(gravity))
        manager.removeSensor(gravity)
        compose.runOnIdle { options.parallaxEnabled = true }
        assertEquals(1, count(accelerometer))
        compose.runOnIdle { options.parallaxEnabled = false }
        assertEquals(0, count(accelerometer))
        manager.removeSensor(accelerometer)
        compose.runOnIdle { options.parallaxEnabled = true }
        assertEquals(0, count(accelerometer))
    }

    @Test
    fun movingMeshPreservesColorAndIntensity() = checkMovingWallpaper()

    @Test
    fun scrollPausesBackgroundThroughFling() = com.sonnik.pin.ui.checkScrollPause()
}
