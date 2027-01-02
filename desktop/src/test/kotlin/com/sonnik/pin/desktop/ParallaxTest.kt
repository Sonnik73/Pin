package com.sonnik.pin.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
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
    fun welcomeLoadsArtworkOnlyWhenAVisiblePaneNeedsIt() {
        val show = mutableStateOf(false)
        val options = PlannerOptions({ "" }, { _, _ -> })
        options.setWallpaperLevel(PinStyle.NORTH, 0)
        lateinit var art: Lazy<ImageBitmap>
        Scene(660, 540, 1f) {
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.NORTH, active = false) {
                art = checkNotNull(LocalWallpaper.current)
                CompositionLocalProvider(LocalPlanner provides options) {
                    if (show.value) Box(Modifier.fillMaxSize().wallpaper()) else Welcome({}, {})
                }
            }
        }.use { window ->
            assertFalse(art.isInitialized())
            show.value = true
            Snapshot.sendApplyNotifications()
            window.render()
            assertFalse(art.isInitialized())
            options.setWallpaperLevel(PinStyle.NORTH, 80)
            Snapshot.sendApplyNotifications()
            repeat(2) { window.render() }
            assertTrue(art.isInitialized())
            val image = art.value
            show.value = false
            Snapshot.sendApplyNotifications()
            window.render()
            assertSame(image, art.value)
        }
    }

    @Test
    fun mouseAndScrollReuseArtworkUntilThemeChanges() {
        val motion = WallpaperMotion(null, true)
        val sky = mutableStateOf(Color.Blue)
        val scroll = mutableStateOf(0f)
        var builds = 0
        Scene(400, 240, 1f) {
            Box(Modifier.fillMaxSize().drawWithCache {
                val color = sky.value
                onDrawWallpaper(IntRect(0, 40, 400, 240), motion, false) {
                    builds++
                    drawRect(color)
                    drawRect(Color.White, Offset(320f, 60f), Size(18f, 180f))
                }
            }.drawWithCache {
                onDrawBehind { drawRect(Color.Red, Offset(0f, scroll.value), Size(20f, 10f)) }
            })
        }.use { window ->
            fun render() {
                Snapshot.sendApplyNotifications()
                window.render()
            }
            fun stripe() = window.image.getRGB(310, 80, 40, 150, null, 0, 40)
            val initial = stripe()
            motion.aim(Offset(1f, 0f))
            repeat(9) {
                motion.advance(50f)
                render()
            }
            val almost = stripe()
            assertNotEquals(motion.target, motion.position)
            repeat(3) {
                motion.advance(50f)
                render()
            }
            assertEquals(motion.target, motion.position)
            val moved = stripe()
            // Последний шаг меньше 0,02 пикселя. При переходе на сохранённый
            // кадр не должно быть скачка или повторного сдвига по вертикали.
            fun red(rgb: Int) = rgb ushr 16 and 255
            assertTrue(moved.indices.all { kotlin.math.abs(red(moved[it]) - red(almost[it])) <= 6 })
            assertFalse(moved.contentEquals(initial))
            scroll.value = 100f
            repeat(2) { render() }
            assertTrue(window.has(10, 105, Color.Red))
            assertTrue(window.has(10, 5, Color.Blue))
            assertArrayEquals(moved, stripe())
            assertEquals(1, builds)
            motion.reset()
            repeat(2) { render() }
            assertArrayEquals(initial, stripe())
            sky.value = Color.Green
            repeat(2) { render() }
            assertTrue(window.has(200, 200, Color.Green))
            assertEquals(2, builds)
        }
    }

    @Test
    fun wheelFreezesIntermediateFrameAndResumesTowardsLatestPointer() {
        val scroll = BackdropScroll()
        lateinit var motion: WallpaperMotion
        Scene(400, 240, 1f) {
            motion = rememberWallpaperMotion(Panorama.LAKE, true, scroll)
            Box(Modifier.fillMaxSize().drawWithCache {
                // На узком экране левый край панорамы за пределами окна.
                onDrawWallpaper(IntRect(-80, 40, 440, 240), motion, false) {
                    drawRect(Color.Black)
                    for (x in 10..380 step 20) drawRect(Color.White, Offset(x.toFloat(), 50f), Size(8f, 190f))
                }
            })
        }.use { window ->
            fun render() {
                Snapshot.sendApplyNotifications()
                window.render()
            }
            fun art() = window.image.getRGB(0, 40, 400, 200, null, 0, 400)
            val original = art()
            motion.aim(Offset(1f, 0f))
            repeat(3) { render() }
            val partial = motion.position
            // Положение уже изменилось в withFrameNanos, а снимок Compose ещё может
            // показывать прошлый кадр. Применяем сдвиг без следующего шага движения.
            Snapshot.sendApplyNotifications()
            window.redraw()
            assertEquals(partial, motion.position)
            val moving = art()
            assertFalse(motion.stationary)
            assertFalse(original.contentEquals(moving))

            scroll.onPreScroll(Offset(0f, 24f), NestedScrollSource.UserInput)
            scroll.frame(0L)
            repeat(2) { render() }
            assertTrue(motion.stationary)
            assertArrayEquals(moving, art())
            motion.aim(Offset(-1f, 0f))
            scroll.frame(140_000_000L)
            repeat(2) { render() }
            assertEquals(partial, motion.position)
            assertArrayEquals(moving, art())

            scroll.frame(160_000_000L)
            assertFalse(motion.stationary)
            repeat(4) { render() }
            assertTrue(motion.position.x < 0f)
            assertFalse(moving.contentEquals(art()))
            repeat(14) { render() }
            assertEquals(motion.target, motion.position)
            assertTrue(motion.stationary)
        }
    }

    @Test
    fun mouseMovesBackgroundGraduallyWithoutStealingClicks() {
        lateinit var motion: WallpaperMotion
        var clicks = 0
        Scene(400, 240, 1f) {
            motion = rememberWallpaperMotion(null, true)
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER, active = false) {
                val image = checkNotNull(LocalWallpaper.current).value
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
    fun scrollPausesBackgroundThroughFling() = com.sonnik.pin.ui.checkScrollPause()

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
