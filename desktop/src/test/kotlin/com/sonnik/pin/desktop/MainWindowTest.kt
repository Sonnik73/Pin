package com.sonnik.pin.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import java.io.ByteArrayInputStream
import java.time.LocalDate
import javax.imageio.ImageIO
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Главное окно без самого окна: какие состояния держат вкладки и как строится лист человека. */
class MainWindowTest {
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun data() = PinData(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())

    private fun inputs(tag: Int) = PaneInputs(data(), today, tag, Assignments.index(emptyList(), emptyList(), today), null, Actions(), {}, {}, {})

    @Test
    fun `у каждой вкладки из левой колонки своё состояние, архив живёт отдельно, «Фокус» и «Настройки» состояния не держат`() {
        assertEquals(Pane.TODAY, Pane.of(Tab.TODAY))
        assertEquals(Pane.CALENDAR, Pane.of(Tab.CALENDAR))
        assertEquals(Pane.PEOPLE, Pane.of(Tab.PEOPLE))
        assertEquals(Pane.STATS, Pane.of(Tab.STATS))
        assertEquals(Pane.MATRIX, Pane.of(Tab.MATRIX))
        assertEquals("поиск из левой колонки — общий, не архив", Pane.SEARCH, Pane.of(Tab.SEARCH))
        assertFalse(Pane.SEARCH.archive)
        assertEquals("архив живёт во вкладке «Поиск» — своим состоянием", Tab.SEARCH, Pane.ARCHIVE.tab)
        assertTrue(Pane.ARCHIVE.archive)
        assertNull("таймер перерисовывается сам", Pane.of(Tab.FOCUS))
        assertNull("настройки — не вкладка с данными", Pane.of(Tab.SETTINGS))
        // Вкладки с состоянием — ровно по одной на каждую вкладку левой колонки, кроме «Фокуса» и «Настроек».
        assertEquals(
            Tab.entries.filter { it != Tab.FOCUS && it != Tab.SETTINGS }.toSet(),
            Pane.entries.filter { !it.archive }.map { it.tab }.toSet(),
        )
    }

    @Test
    fun `скрытая вкладка держит прежние входы, а вернувшись — получает свежие`() {
        val kept = PaneKeeper()
        var version = 1
        fun fresh() = inputs(version)

        // Вкладку ещё не открывали: скрытая начинается с нынешних входов и с ними живёт, пока её не откроют.
        val hidden = kept.inputs(Pane.CALENDAR, Pane.TODAY) { fresh() }!!
        assertEquals(1, hidden.searchKey)
        // Данные тем временем обновились (правка) — скрытая держит то, с чем ушла, и не пересчитывается.
        version = 2
        assertSame(hidden, kept.inputs(Pane.CALENDAR, Pane.TODAY) { fresh() })
        // Открыли — свежие.
        val opened = kept.inputs(Pane.CALENDAR, Pane.CALENDAR) { fresh() }!!
        assertEquals(2, opened.searchKey)
        // Ушли — с теми же входами; вернулись — данные снова обновились, и открытая получает свежие.
        assertSame(opened, kept.inputs(Pane.CALENDAR, Pane.TODAY) { fresh() })
        version = 3
        assertEquals(3, kept.inputs(Pane.CALENDAR, Pane.CALENDAR) { fresh() }!!.searchKey)
        // Другую вкладку это не задевает: у неё свои входы.
        assertEquals(3, kept.inputs(Pane.PLANS, Pane.CALENDAR) { fresh() }!!.searchKey)
        version = 4
        assertSame("скрытая не пересчиталась из-за чужой перерисовки", kept.inputs(Pane.PLANS, Pane.CALENDAR) { fresh() }, kept.inputs(Pane.PLANS, Pane.CALENDAR) { fresh() })
    }

    @Test
    fun `лист человека — по записям, досчитанным до сегодня`() {
        val (withPerson, pid) = Edits.savePerson(data(), null, "Аня", "жена", "", null, emptyList(), today, t0)
        // Ежедневная уборка три дня назад, два пункта отмечены; человек так и не закрыл её. Плюс чужая задача без человека.
        val (d, _) = Edits.create(
            withPerson, Draft("Уборка", body = "- [x] пыль\n- [ ] пол", day = today - 3, repeat = RepeatRule.Daily, personIds = listOf(pid)), t0 + 1,
        )
        val sheet = personSheet(d, pid, today)!!
        assertEquals("Задачи: Аня", sheet.title)
        val heading = sheet.blocks.filterIsInstance<Markdown.Block.Heading>().single()
        assertEquals(
            "отставшая задача стоит под сегодняшним днём, а не под трёхдневной давностью",
            listOf(RuText.headline(today, year = true)),
            heading.inlines.map { (it as Markdown.Inline.Plain).text },
        )
        // Список показан так, как на экране: чистый список сегодняшнего повтора, весь — под ручку.
        val items = sheet.blocks.filterIsInstance<Markdown.Block.Task>()
        assertEquals(listOf("пыль", "пол"), items.map { (it.inlines.single() as Markdown.Inline.Plain).text })
        assertTrue(items.none { it.checked })
        assertEquals("1 задача, 2 пункта", sheet.details.single())
        assertNull("человека нет — листа нет", personSheet(d, "нет-такого", today))
    }

    /**
     * Две вкладки, как в главном окне: каждая всегда в композиции, скрытая — [UNPLACED]. Проверяется в сцене без экрана:
     * снятая с места не рисуется, не ловит щелчок и фокус, а её состояние переживает уход и возвращение.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `скрытая вкладка не рисуется, не ловит щелчки и фокус, а состояние держит`() {
        var selected by mutableIntStateOf(0)
        val clicks = IntArray(2)
        val seen = IntArray(2)
        val focused = BooleanArray(2)
        /** Скрытая вкладка хоть раз получила фокус — по просьбе или как-то ещё. */
        var wrongFocus = false
        val requesters = Array(2) { FocusRequester() }
        val scene = ImageComposeScene(400, 300, Density(1f)) {
            for (pane in 0..1) {
                key(pane) {
                    Box(if (pane == selected) Modifier.fillMaxSize() else UNPLACED) {
                        // Состояние самой вкладки: сколько раз по ней щёлкнули, пока её показывали.
                        var taps by remember { mutableIntStateOf(0) }
                        SideEffect { seen[pane] = taps }
                        Box(
                            Modifier.fillMaxSize()
                                .background(if (pane == 0) Color.Red else Color.Blue)
                                .onFocusChanged {
                                    focused[pane] = it.isFocused
                                    if (it.isFocused && pane != selected) wrongFocus = true
                                }
                                .focusRequester(requesters[pane])
                                .focusable()
                                .clickable { taps++; clicks[pane]++ },
                        )
                    }
                }
            }
        }
        /** Каждый кадр — на секунду вперёд: анимация щелчка успевает закончиться. */
        var clock = 0L
        fun frame() {
            clock += 1_000_000_000L
            scene.render(clock)
            Thread.sleep(20)
        }
        fun frames(n: Int) = repeat(n) { frame() }
        /**
         * Кадры — пока [condition] не станет верным (каждый с 20 мс настоящего времени: анимация стартует в своём потоке
         * и на медленной машине приходит позже, чем на быстрой). Не стало за [limit] кадров — false.
         */
        fun await(limit: Int = 60, condition: () -> Boolean): Boolean {
            repeat(limit) {
                if (condition()) return true
                frame()
            }
            return condition()
        }
        /** Какая вкладка видна в центре сцены (прочитав новый кадр); цвет — с запасом: наведённый курсор слегка притемняет. */
        fun shownIs(first: Boolean): Boolean {
            clock += 1_000_000_000L
            val png = scene.render(clock).encodeToData(EncodedImageFormat.PNG) ?: error("снимок не закодировался")
            val c = ImageIO.read(ByteArrayInputStream(png.bytes)).getRGB(200, 150)
            val r = (c shr 16) and 255
            val b = c and 255
            return if (first) r > 200 && b < 60 else b > 200 && r < 60
        }
        fun pointer(down: Boolean) = listOf(ComposeScenePointer(PointerId(0), Offset(200f, 150f), down, PointerType.Mouse))
        fun click() {
            scene.sendPointerEvent(PointerEventType.Move, pointer(down = false))
            scene.sendPointerEvent(PointerEventType.Press, pointer(down = true), buttons = PointerButtons(isPrimaryPressed = true))
            scene.sendPointerEvent(PointerEventType.Release, pointer(down = false))
            frames(3)
        }
        try {
            assertTrue("открыта первая — красная", await { shownIs(first = true) })
            click()
            assertEquals("щелчок достался открытой вкладке", 1 to 0, clicks[0] to clicks[1])

            // Открытая вкладка берёт фокус; скрытой (ещё не открытой) он не даётся, даже если она сама его просит.
            requesters[0].requestFocus()
            assertTrue("открытая вкладка берёт фокус", await { focused[0] })
            requesters[1].requestFocus()
            frames(6)
            assertFalse("скрытая вкладка фокус не берёт", wrongFocus)

            // Перешли на вторую: первая снята с места — не рисуется, фокус у неё отбирается и обратно не даётся.
            selected = 1
            assertTrue("открыта вторая — синяя: первая не рисуется поверх", await { shownIs(first = false) })
            frames(3)
            assertTrue("открыта вторая и осталась", shownIs(first = false))
            assertFalse("у снятой с места вкладки фокус отбирается", focused[0])
            requesters[0].requestFocus()
            frames(6)
            assertFalse("снятая вкладка фокус не берёт", wrongFocus)
            requesters[1].requestFocus()
            assertTrue("открытая — берёт", await { focused[1] })
            click()
            assertEquals(1 to 1, clicks[0] to clicks[1])

            // Вернулись: первая — с тем состоянием, с которым ушла (один щелчок), вторая — со своим (тоже один).
            selected = 0
            assertTrue("снова открыта первая", await { shownIs(first = true) })
            frames(3)
            assertEquals(1, seen[0])
            assertEquals(1, seen[1])
        } finally {
            scene.close()
        }
    }
}
