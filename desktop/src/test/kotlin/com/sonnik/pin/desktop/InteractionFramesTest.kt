package com.sonnik.pin.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.scene.ComposeScenePointer
import com.sonnik.pin.data.LoadData
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.ThemePalette
import java.io.File
import kotlin.math.abs
import org.jetbrains.skia.Bitmap
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Программная отрисовка Compose без дисплея. Время в отчёте не служит порогом выпуска. */
@OptIn(ExperimentalComposeUiApi::class)
class InteractionFramesTest {
    @Test
    fun mouseThenWheelOnToday() {
        assumeTrue(System.getenv("PIN_FRAMES") == "1")
        val today = 20_769L
        val profile = LoadData.generate(today, today * 86_400_000L)
        val data = PinData(profile.entries, profile.people, profile.lists, profile.journal, emptyMap())
        val samples = StringBuilder("operation\titeration\tdispatch_ns\trender_ns\tns\n")
        val dir = File("build/visual").apply { mkdirs() }
        val focus = object : WindowInfo { override val isWindowFocused = true }
        Scene(1120, 820, 1f) {
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER) {
                CompositionLocalProvider(LocalWindowInfo provides focus) { TodayPane(data, today) }
            }
        }.use { window ->
            val scene = window.scene
            // Одинаковый шаг анимации даже на медленной машине. Время замеряем по реальным часам.
            var clock = 2_000_000_000L
            fun frame() {
                clock += 16_666_667L
                scene.render(clock).close()
            }
            fun sample(name: String, i: Int, point: Offset, wheel: Boolean = false) {
                val pointer = listOf(ComposeScenePointer(PointerId(0), point, false, PointerType.Mouse))
                val start = System.nanoTime()
                if (wheel) scene.sendPointerEvent(PointerEventType.Scroll, pointer, scrollDelta = Offset(0f, 1f))
                else scene.sendPointerEvent(PointerEventType.Move, pointer)
                val sent = System.nanoTime()
                frame()
                val end = System.nanoTime()
                if (i >= 0) samples.append("$name\t$i\t${sent - start}\t${end - sent}\t${end - start}\n")
            }
            // Снимки и проверка перемещения не входят в замер. Справа от списка
            // виден город, в левой части окна — строки задач.
            fun strip(name: String, x: Int) = scene.render(clock).use { image ->
                image.encodeToData()!!.use { dir.resolve("interaction-$name.png").writeBytes(it.bytes) }
                Bitmap().use { bitmap ->
                    bitmap.allocN32Pixels(1, 260)
                    check(image.readPixels(bitmap, x, 540))
                    IntArray(260) { bitmap.getColor(0, it) }
                }
            }
            repeat(10) { frame() }
            val city = strip("start", 782)
            for (i in -16 until 60) {
                val t = (abs(30 - i) / 30f).coerceAtMost(1f)
                sample("mouse", i, Offset(40f + 1020f * t, 80f + 650f * t))
            }
            check(!city.contentEquals(strip("mouse", 782))) { "Фон остался неподвижен" }
            val tasks = strip("list", 120)
            // Вернуться с правого края в список и сразу прокрутить, пока фон ещё движется.
            repeat(15) { sample("mouse", -1, Offset(1060f - it * 50, 730f - it * 15)) }
            val at = Offset(360f, 520f)
            for (i in -10 until 60) {
                sample("wheel", i, at, true)
                Thread.sleep(12)
            }
            check(!tasks.contentEquals(strip("wheel", 120))) { "Список не прокрутился" }
        }
        dir.resolve("interaction-frames.tsv").writeText(samples.toString())
    }
}
