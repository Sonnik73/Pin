package com.sonnik.pin.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.LocalPlanner
import com.sonnik.pin.ui.Panorama
import com.sonnik.pin.ui.PlannerOptions
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.TodayWallpaper
import com.sonnik.pin.ui.WallpaperFields
import com.sonnik.pin.ui.WallpaperLayers
import com.sonnik.pin.ui.frame
import com.sonnik.pin.ui.wallpaperShadow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CityTest {
    @Test
    fun `при обрезке силуэт и передний план остаются на своих местах днём и ночью`() {
        // Координаты внутри объектов и в просветах между ними, в пикселях дневной иллюстрации.
        fun check(scene: Panorama?, far: Pair<Int, Int>, subject: Pair<Int, Int>, front: Pair<Int, Int>) {
            val city = scene == null
            val h = if (city) 887 else 441
            val frame = IntRect(-420, 10, 467, 10 + h / 2)
            for (dark in listOf(false, true)) {
                val layers = WallpaperLayers(scene, frame, dark)
                Scene(420, 460, 1f) {
                    Canvas(Modifier.fillMaxSize()) {
                        // На прозрачном поле щель видна даже при сглаживании в один пиксель.
                        layers.artwork(this, .5f) { drawRect(Color.White, alpha = it) }
                    }
                }.use { window ->
                    fun sample(point: Pair<Int, Int>, expected: IntRange) {
                        val x = frame.left + point.first * frame.width / 1774
                        val y = frame.top + (point.second - if (dark && !city) 3 else 0) * frame.height / h
                        val alpha = window.image.getRGB(x, y) ushr 24
                        assertTrue("$scene / $dark / $point / $alpha", alpha in expected)
                    }
                    sample(far, 115..117)
                    sample(subject, 143..145)
                    sample(front, 126..129)
                    val pixels = window.image.getRGB(0, frame.top, 420, frame.height, null, 0, 420)
                    assertTrue("$scene / $dark", pixels.all { (it ushr 24) in 115..146 })
                }
            }
        }
        check(null, 1431 to 289, 1494 to 420, 1520 to 600)
        check(Panorama.LAKE, 1196 to 404, 1120 to 303, 1196 to 380)
        check(Panorama.TOWN, 1218 to 212, 1181 to 226, 1608 to 286)
        check(Panorama.SKETCH, 1217 to 394, 1112 to 205, 1104 to 381)
        check(Panorama.CLOUDS, 1131 to 243, 1131 to 272, 1658 to 269)
        check(Panorama.WAVES, 1104 to 287, 1146 to 292, 1146 to 371)
    }

    @Test
    fun `рассеянный свет над панорамой следует за интенсивностью без анимации`() {
        val options = PlannerOptions()
        val style = mutableStateOf(PinStyle.HACKER)
        Scene(400, 640, 1f) {
            PinTheme(true, ThemePalette.CRYSTAL, style.value, active = false) {
                CompositionLocalProvider(LocalPlanner provides options) {
                    TodayWallpaper { backdrop -> Box(Modifier.fillMaxSize().then(backdrop)) }
                }
            }
        }.use { window ->
            // Полоса выше всех шести рисунков и их перехода к основному фону.
            fun spread(level: Int): Int {
                options.setWallpaperLevel(style.value, level)
                repeat(2) { window.render() }
                val sky = window.image.getRGB(0, 340, 400, 50, null, 0, 400)
                val brightness = sky.map { (it shr 16 and 255) + (it shr 8 and 255) + (it and 255) }
                return brightness.max() - brightness.min()
            }
            for (s in PinStyle.entries) {
                style.value = s
                assertEquals(s.name, 0, spread(0))
                val half = spread(50)
                assertTrue(s.name, half > 0 && spread(100) > half)
            }
        }
    }

    @Test
    fun `панорама сохраняет пропорции и кота на телефоне и широком экране`() {
        val slice = IntSize(1774, 441)
        val sizes = listOf(Size(320f, 600f), Size(792f, 1528f), Size(1520f, 1080f), Size(2240f, 800f))
        for (scene in Panorama.entries) for (view in sizes) {
            val rect = scene.frame(view, slice)
            assertEquals(view.height.toInt(), rect.bottom)
            // Ширина получается из уже округлённой высоты, ошибка не больше половины пикселя.
            assertEquals(rect.height * slice.width.toFloat() / slice.height, rect.width.toFloat(), .51f)
            val cat = rect.left + rect.width * (if (scene == Panorama.TOWN) .68f else .63f)
            assertTrue("$scene $view", cat in view.width * .20f..view.width * .82f)
            if (view.width < view.height) assertTrue("$scene", cat < view.width * .60f)
        }
    }

    @Test
    fun `панорама каждой темы меняет оттенок вместе с палитрой и режимом`() {
        val style = mutableStateOf(PinStyle.HACKER)
        val palette = mutableStateOf(ThemePalette.CRYSTAL)
        val dark = mutableStateOf(true)
        Scene(400, 300, 1f) {
            // Сравниваем цвета одного неподвижного кадра. Движение проверяет MotionTest.
            PinTheme(dark.value, palette.value, style.value, active = false) {
                TodayWallpaper { canvas -> Box(Modifier.fillMaxSize().then(canvas)) }
            }
        }.use { window ->
            val designs = mutableSetOf<Int>()
            for (theme in PinStyle.entries) {
                style.value = theme
                val nightShots = mutableMapOf<ThemePalette, Int>()
                for (night in listOf(true, false)) {
                    dark.value = night
                    val seen = mutableSetOf<Int>()
                    for (p in ThemePalette.entries - ThemePalette.DYNAMIC) {
                        palette.value = p
                        repeat(2) { window.render() }
                        val label = "$theme / $p / $night"
                        val pixels = window.image.getRGB(60, 211, 320, 86, null, 0, 320)
                        val hash = pixels.contentHashCode()
                        assertTrue(label, pixels.distinct().size > 100)
                        assertTrue(label, seen.add(hash))
                        if (night) {
                            nightShots[p] = hash
                            if (p == ThemePalette.PIN) assertTrue(label, designs.add(hash))
                        } else {
                            assertEquals(label, p == ThemePalette.TEMINAL, hash == nightShots[p])
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `ползунок меняет рисунок и выключатель сохраняет уровень`() {
        val planner = Appearance.planner
        val style = PinStyle.NORTH
        val before = planner["wallpaper"]
        val key = "wallpaper.${style.name}"
        val value = planner[key]
        try {
            planner.wallpaperEnabled = true
            planner.setWallpaperLevel(style, 100)
            Scene(400, 300, 1f) {
                PinTheme(true, ThemePalette.PIN, style) { WallpaperFields() }
            }.use { window ->
                fun sample(): IntArray {
                    repeat(2) { window.render() }
                    return window.image.getRGB(30, 66, 340, 82, null, 0, 340)
                }
                val bright = sample()
                assertTrue(bright.distinct().size > 100)
                window.click(200, 206)
                assertTrue(planner.wallpaperLevel(style) in 45..55)
                val half = sample()
                assertFalse(half.contentEquals(bright))
                window.click(380, 24)
                assertFalse(planner.wallpaperEnabled)
                assertEquals(1, sample().distinct().size)
                window.click(380, 24)
                assertTrue(planner.wallpaperEnabled)
                assertTrue(half.contentEquals(sample()))
                planner.setWallpaperLevel(style, 0)
                assertEquals(1, sample().distinct().size)
            }
        } finally {
            planner["wallpaper"] = before
            planner[key] = value
        }
    }

    @Test
    fun `настройки восстанавливаются для каждой темы без привязки к палитре`() {
        val prefs = mutableMapOf<String, String>()
        fun reopen() = PlannerOptions({ prefs[it].orEmpty() }, { k, v -> prefs[k] = v })
        val options = reopen()
        assertTrue(options.wallpaperEnabled)
        for ((i, style) in PinStyle.entries.withIndex()) {
            assertTrue(options.wallpaperLevel(style) in 1..100)
            options.setWallpaperLevel(style, i * 20)
        }
        options.wallpaperEnabled = false
        val restored = reopen()
        assertFalse(restored.wallpaperEnabled)
        for ((i, style) in PinStyle.entries.withIndex()) assertEquals(i * 20, restored.wallpaperLevel(style))
        restored.setWallpaperLevel(PinStyle.NORTH, 130)
        assertEquals(100, reopen().wallpaperLevel(PinStyle.NORTH))
        restored["wallpaper.NORTH"] = "broken"
        assertEquals(85, reopen().wallpaperLevel(PinStyle.NORTH))
    }

    @Test
    fun `градиент следует за кнопкой и убирается вместе с ней`() {
        val anchor = mutableStateOf<Alignment?>(null)
        Scene(400, 300, 1f) {
            // Между измерениями меняется только расположение элемента, огни за ним стоят.
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER, active = false) {
                TodayWallpaper { canvas ->
                    Box(Modifier.fillMaxSize().then(canvas)) {
                        anchor.value?.let { Box(Modifier.align(it).size(110.dp, 72.dp).wallpaperShadow()) }
                    }
                }
            }
        }.use { window ->
            fun blue(x: Int): Int = window.image.getRGB(x, 248, 30, 26, null, 0, 30).sumOf { it and 255 }
            fun move(to: Alignment?) {
                anchor.value = to
                repeat(2) { window.render() }
            }
            val left = blue(40)
            val right = blue(330)
            move(Alignment.BottomEnd)
            assertTrue(blue(330) < right / 2)
            assertEquals(left, blue(40))
            move(Alignment.BottomStart)
            assertEquals(right, blue(330))
            assertTrue(blue(40) < left / 2)
            move(null)
            assertEquals(left, blue(40))
        }
    }
}
