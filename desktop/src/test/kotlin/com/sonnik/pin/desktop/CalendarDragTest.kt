package com.sonnik.pin.desktop

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MarkKind
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.ui.ThemePalette
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class CalendarDragTest {
    private val today = LocalDate.of(2026, 12, 30).toEpochDay()
    private val now = today * 86_400_000
    private fun task(id: String, day: Long = today) = EntryEntity(
        id = id, type = "ONE_TIME", title = "Отчёт", dueDay = day, originalDay = day,
        createdAt = now, updatedAt = now,
    )

    @Test
    fun `кнопка в календаре каждой темы открывает задачу на выбранный день или сегодня`() {
        val added = mutableListOf<Long>()
        val actions = Actions(add = { added += it })
        val data = PinData(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())
        val drag = CalendarDrag(today) { _, _ -> }
        val palette = ThemePalette.CRYSTAL
        for (style in PinStyle.entries) for (day in listOf(today - 1, today + 1)) {
            Scene(340, 210, 1f) {
                PinTheme(true, palette, style) {
                    CompositionLocalProvider(LocalActions provides actions) {
                        DayDetails(data, day, today, emptyList(), Modifier, drag)
                    }
                }
            }.use { window ->
                val button = checkNotNull(window.box(palette.darkPrimary))
                assertTrue(style.name, button.width > window.dp(100f))
                if (style == PinStyle.HACKER) {
                    assertTrue(window.has(button.left + 2, button.top + 2, palette.darkPrimary))
                    assertFalse(window.has(button.right - 3, button.top + 2, palette.darkPrimary))
                }
                window.click(button)
            }
        }
        assertEquals(PinStyle.entries.flatMap { listOf(today, today + 1) }, added)
    }

    @Test
    fun `переносить можно только открытую задачу с показанного дня`() {
        val e = task("a")
        assertTrue(movableTask(e, today, today))
        assertTrue(movableTask(task("b", today - 1), today, today))
        assertFalse(movableTask(e.copy(status = "DONE"), today, today))
        assertFalse(movableTask(e.copy(deleted = true), today, today))
        assertFalse(movableTask(e.copy(disabled = true), today, today))
        for (type in EntryType.entries - EntryType.ONE_TIME - EntryType.RECURRING) {
            assertFalse(movableTask(e.copy(type = type.name), today, today))
        }
        val daily = e.copy(type = "RECURRING", repeatRule = "daily", repeatAnchor = today)
        assertFalse(movableTask(daily, today + 1, today))
    }

    @Test
    fun `после ночи переносится текущий повтор с его временем, расписание сохраняется, действие отменяется`() {
        val weekly = RepeatRule.Weekly(setOf(DayOfWeek.WEDNESDAY))
        val (original, id) = Edits.create(PinData.EMPTY, Draft("Отчёт", day = today - 7, timeMinutes = 600, repeat = weekly), now)
        val before = original.byId.getValue(id)
        val moved = Edits.reschedule(original, id, today + 3, now + 1, today = today, reason = "Жду ответ")
        val after = moved.byId.getValue(id)
        assertEquals(600, after.timeMinutes)
        assertEquals(today, after.originalDay)
        assertEquals(before.repeatAnchor, after.repeatAnchor)
        assertEquals(before.repeatRule, after.repeatRule)
        assertEquals(listOf(today + 3 to MarkKind.OPEN, today + 7 to MarkKind.PROJECTED),
            moved.dayItemsBetween(today, today + 8, today).map { it.day to it.kind })
        val restored = Edits.undoTask(moved, before, after, emptyList(), now + 2)
        assertEquals(today, restored.dayItemsBetween(today, today + 4, today).single().day)
    }

    private fun Scene.drag(x: Int, y: Int, toX: Int, toY: Int) {
        fun send(kind: PointerEventType, px: Int, py: Int, pressed: Boolean) {
            val p = ComposeScenePointer(PointerId(0), Offset(px.toFloat(), py.toFloat()), pressed, PointerType.Mouse)
            scene.sendPointerEvent(kind, listOf(p), buttons = PointerButtons(isPrimaryPressed = pressed))
        }
        send(PointerEventType.Move, x, y, false)
        send(PointerEventType.Press, x, y, true)
        send(PointerEventType.Move, x + 12, y - 6, true)
        send(PointerEventType.Move, toX, toY, true)
        render()
        send(PointerEventType.Release, toX, toY, false)
        render()
    }

    @Test
    fun `мышь переносит заголовок и карточку между годами, обычный щелчок открывает и не переносит`() {
        val a = task("a").copy(timeMinutes = 600)
        val b = task("b")
        val data = mutableStateOf(PinData(listOf(a, b), emptyList(), emptyList(), emptyList(), emptyMap()))
        val moves = mutableListOf<Pair<String, Long>>()
        val opened = mutableListOf<String>()
        val prompt = com.sonnik.pin.ui.MovePrompt()
        val actions = Actions(open = { opened += it.id }, reschedule = { e, day, minute, reason ->
            moves += e.id to day
            data.value = Edits.reschedule(data.value, e.id, day, now + moves.size, minute = minute, today = today, reason = reason)
        })
        Scene(1260, 900, 1f) {
            PinTheme(dark = true) {
                Surface {
                    CompositionLocalProvider(LocalActions provides actions, com.sonnik.pin.ui.LocalMovePrompt provides prompt) {
                        CalendarPane(data.value, today)
                    }
                }
            }
        }.use { s ->
            s.click(984, 167)
            assertEquals(listOf("a"), opened)
            s.drag(984, 167, 1120, 480) // мимо сетки
            s.drag(984, 167, 178, 680) // вчера
            s.drag(984, 167, 305, 680) // тот же день
            assertTrue(moves.isEmpty())
            // Из двух одинаковых названий берём второе. 30 декабря → 2 января.
            s.drag(304, 682, 650, 690)
            assertTrue(moves.isEmpty())
            prompt.cancel()
            s.render()
            assertEquals(today, data.value.byId.getValue("b").dueDay)
            s.drag(304, 682, 650, 690)
            prompt.confirm("   ")
            prompt.confirm("Повторный щелчок")
            s.render()
            assertTrue(data.value.byId.getValue("b").shownComments().isEmpty())
            assertEquals(listOf("b" to today + 3), moves)
            // Панель переключилась на 2 января. Возвращаем его карточку на 31 декабря в первой неделе.
            s.drag(984, 167, 426, 175)
            prompt.confirm("Успею раньше")
            assertTrue(data.value.byId.getValue("b").shownComments().single().text.endsWith("Успею раньше"))
            assertEquals(listOf("b" to today + 3, "b" to today + 1), moves)
            assertEquals(listOf("a"), opened)
            assertEquals(today, data.value.byId.getValue("a").dueDay)
        }
    }

    @Test
    @OptIn(InternalComposeUiApi::class)
    fun moveDialogAcceptsKeyboardInputInShortWindow() {
        val scale = Appearance.uiScale
        val language = com.sonnik.pin.engine.Strings.lang
        try {
            Appearance.changeUiScale(110)
            com.sonnik.pin.engine.Strings.setLang(com.sonnik.pin.engine.Lang.RU)
            lateinit var moves: com.sonnik.pin.ui.MovePrompt
            val accepted = mutableListOf<String>()
            Scene(580, 310, 1f) {
                PinTheme(dark = true, palette = ThemePalette.CRYSTAL, style = PinStyle.HACKER) {
                    moves = com.sonnik.pin.ui.rememberMovePrompt()
                }
            }.use { scene ->
                val old = task("a").copy(timeMinutes = 660)
                fun open() {
                    moves.ask(old, today + 1, 660) { accepted += it }
                    repeat(3) { scene.render() }
                }
                open()
                // Центры кнопок «Перенести» и «Отмена» при масштабе 110 %.
                scene.click(385, 244)
                assertEquals(listOf(""), accepted)
                assertNull(moves.pending)
                open()
                scene.click(273, 244)
                assertNull(moves.pending)
                assertEquals(listOf(""), accepted)
                open()
                for (ch in "Жду ответ") {
                    val typed = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, ch)
                    scene.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, ch.code, nativeEvent = typed))
                }
                repeat(2) { scene.render() }
                scene.click(385, 244)
                assertEquals(listOf("", "Жду ответ"), accepted)
                assertNull(moves.pending)
            }
        } finally {
            Appearance.changeUiScale(scale)
            com.sonnik.pin.engine.Strings.setLang(language)
        }
    }
}
