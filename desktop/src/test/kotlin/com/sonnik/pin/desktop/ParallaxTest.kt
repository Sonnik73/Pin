package com.sonnik.pin.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class ParallaxTest {
    @Test
    fun mouseMovesBackgroundGraduallyWithoutStealingClicks() {
        lateinit var motion: WallpaperMotion
        var clicks = 0
        Scene(400, 240, 1f) {
            motion = rememberWallpaperMotion(null, true)
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER, active = false) {
                val image = checkNotNull(LocalWallpaper.current)
                Box(Modifier.fillMaxSize().parallaxInput(motion)
                    .cityBackdrop(image, 1f, false, false, motion)) {
                    Box(Modifier.fillMaxSize().clickable { clicks++ })
                }
            }
        }.use { window ->
            fun move(x: Int, y: Int, type: PointerEventType = PointerEventType.Move) {
                val point = ComposeScenePointer(PointerId(0), Offset(x.toFloat(), y.toFloat()), false, PointerType.Mouse)
                window.scene.sendPointerEvent(type, listOf(point))
            }
            fun city() = window.image.getRGB(0, 144, 400, 96, null, 0, 400)
            val still = city()
            move(380, 24)
            repeat(2) { window.render() }
            assertTrue(motion.position.x > 0 && motion.position.x < motion.target.x)
            assertTrue(motion.position.y < 0)
            val right = city()
            assertFalse(still.contentEquals(right))
            move(20, 216)
            repeat(4) { window.render() }
            assertTrue(motion.position.x < 0 && motion.position.y > 0)
            assertFalse(right.contentEquals(city()))
            move(-1, -1, PointerEventType.Exit)
            repeat(14) { window.render() }
            assertEquals(Offset.Zero, motion.position)
            assertArrayEquals(still, city())
            window.click(90, 90)
            assertEquals(1, clicks)
        }
    }

    @Test
    fun movingMeshPreservesColorAndIntensity() = checkMovingWallpaper()

    @Test
    fun differentDepthsMoveAtDifferentRatesAndMeshCannotFold() {
        val image = ImageBitmap(1774, 887)
        for (scene in listOf(null) + Panorama.entries) for (dark in listOf(false, true)) {
            val relief = WallpaperRelief(scene, dark)
            val height = if (scene == null) 887 else 441
            val offset = if (dark && scene != null) 446 else 0
            val mesh = WallpaperMesh(image, IntRect(-420, 10, 1354, 10 + height),
                IntOffset(0, offset), IntSize(1774, height))
            val original = mesh.points.copyOf()
            assertTrue(relief.at(.25f, .20f) < 0)
            for (dx in listOf(-1f, 1f)) for (dy in listOf(-1f, 1f)) {
                mesh.move(relief, Offset(dx * 1774 / (2 * MESH_COLUMNS), dy * height / (2 * MESH_ROWS)))
                val v = mesh.points
                val stride = (MESH_COLUMNS + 1) * 2
                for (y in 0..MESH_ROWS) for (x in 0..MESH_COLUMNS) {
                    val a = y * stride + 2 * x
                    if (x == 0 || x == MESH_COLUMNS || y % relief.rows == 0) {
                        assertEquals(original[a], v[a], 0f)
                        assertEquals(original[a + 1], v[a + 1], 0f)
                    }
                    if (x < MESH_COLUMNS && y < MESH_ROWS) {
                        val b = a + 2
                        val c = a + stride
                        val d = c + 2
                        fun cross(i: Int, j: Int, k: Int) = (v[j] - v[i]) * (v[k + 1] - v[i + 1]) -
                            (v[j + 1] - v[i + 1]) * (v[k] - v[i])
                        assertTrue(cross(a, b, c) > 0 && cross(d, c, b) > 0)
                    }
                }
            }
            if (scene == null) {
                val tower = relief.at(.84f, .52f)
                assertTrue(tower > 0 && tower < relief.at(.84f, .90f))
            }
            mesh.move(relief, Offset.Zero)
            assertArrayEquals(original, mesh.points, 0f)
        }
    }

    @Test
    fun parallaxSwitchPersistsSeparatelyFromWallpaperAndAnimations() {
        val map = mutableMapOf<String, String>()
        fun settings() = PlannerOptions({ map[it].orEmpty() }, { k, v -> map[k] = v })
        val options = settings()
        assertTrue(options.parallaxEnabled)
        Scene(400, 340, 1f) {
            PinTheme(true, ThemePalette.PIN, PinStyle.NORTH) {
                CompositionLocalProvider(LocalPlanner provides options) { WallpaperFields() }
            }
        }.use { window ->
            window.click(360, 260)
            assertFalse(settings().parallaxEnabled)
            assertTrue(options.wallpaperEnabled)
            assertEquals(MotionMode.FULL, options.motionMode)
            window.click(365, 24)
            window.click(365, 24)
            assertFalse(options.parallaxEnabled)
            window.click(360, 260)
            assertTrue(settings().parallaxEnabled)
        }
    }
}
