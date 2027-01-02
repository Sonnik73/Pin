package com.sonnik.pin.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import com.sonnik.pin.data.LoadData
import com.sonnik.pin.engine.SearchState
import org.jetbrains.skia.Bitmap
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Время до результата в реальной композиции поиска и длительность кадров списка.
 * На Windows замеры попадают в windows-matrix. Время зависит от машины и не служит порогом выпуска. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SearchFramesTest {
    @Test
    fun searchAndScroll() {
        assumeTrue(System.getenv("PIN_FRAMES") == "1" || System.getProperty("os.name").startsWith("Windows"))
        val today = 20_769L
        val profile = LoadData.generate(today, today * 86_400_000L)
        val data = PinData(profile.entries, profile.people, profile.lists, profile.journal, emptyMap())
        val samples = StringBuilder("operation\titeration\tns\n")
        Scene(1120, 820, 1f) {
            PinTheme(dark = true) { SearchPane(data, today, SearchState.ALL, 0) }
        }.use { window ->
            val scene = window.scene
            window.click(440, 104)
            // Без совпадений правая часть списка ниже надписи однотонна. С задачами там границы карточек.
            fun frame() = scene.render(System.nanoTime())
            fun strip(): List<Int> = frame().use { image ->
                Bitmap().use { bitmap ->
                    bitmap.allocN32Pixels(1, 380)
                    check(image.readPixels(bitmap, 730, 410))
                    (0 until 380 step 2).map { bitmap.getColor(0, it) }
                }
            }
            fun empty() = strip().distinct().size == 1
            fun sample(name: String, i: Int, start: Long) {
                val ns = System.nanoTime() - start
                if (i >= 0) samples.append("$name\t$i\t$ns\n")
            }
            val keyboard = Canvas()
            fun input(add: Boolean, i: Int) {
                val start = System.nanoTime()
                if (add) {
                    val typed = AwtKeyEvent(keyboard, AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, '\u9f98')
                    scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, '\u9f98'.code, nativeEvent = typed))
                } else {
                    for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) {
                        val event = if (type == KeyEventType.KeyDown) AwtKeyEvent.KEY_PRESSED else AwtKeyEvent.KEY_RELEASED
                        val back = AwtKeyEvent(keyboard, event, 0, 0, AwtKeyEvent.VK_BACK_SPACE, AwtKeyEvent.CHAR_UNDEFINED)
                        scene.sendKeyEvent(KeyEvent(Key.Backspace, type, 0, nativeEvent = back))
                    }
                }
                frame().close()
                sample(if (add) "key" else "backspace", i, start)
                while (empty() != add) {
                    check(System.nanoTime() - start < 10_000_000_000L) { "Не дождались результата поиска" }
                    Thread.sleep(8)
                }
                sample(if (add) "result" else "clear", i, start)
            }
            check(!empty())
            for (i in -1..4) {
                input(true, i)
                input(false, i)
            }
            val initial = strip()
            val pointer = listOf(ComposeScenePointer(PointerId(0), Offset(500f, 530f), false, PointerType.Mouse))
            for (i in -10 until 60) {
                val start = System.nanoTime()
                scene.sendPointerEvent(PointerEventType.Scroll, pointer, scrollDelta = Offset(0f, 1f))
                frame().close()
                sample("scroll", i, start)
                Thread.sleep(12)
            }
            check(strip() != initial) { "Список не прокрутился" }
        }
        val report = File("build/visual/search-frames.tsv")
        report.parentFile.mkdirs()
        report.writeText(samples.toString())
    }
}
