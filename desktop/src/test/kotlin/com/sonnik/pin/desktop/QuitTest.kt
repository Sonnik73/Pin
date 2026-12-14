package com.sonnik.pin.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Выход» спрашивает о несохранённом. Что теряется — чистая функция (все комбинации), окна с набранным — реестр, окно
 * вопроса — сценой без экрана: доступа к элементам у такой сцены нет, поэтому кнопки ищут по снимку ([Scene]).
 */
class QuitTest {
    private fun risk(unsaved: Boolean, broken: Boolean, drafts: Int, typing: Boolean, focusing: Boolean) =
        quitLosses(unsaved, broken, drafts, typing, focusing)

    /** Перечисляются только настоящие потери, в одном и том же порядке; несохранённые правки — не потеря, пока записана копия. */
    @Test
    fun `что теряется при выходе — все комбинации, только настоящее`() {
        for (unsaved in listOf(false, true)) for (broken in listOf(false, true)) for (drafts in listOf(0, 1, 3)) for (typing in listOf(false, true)) for (focusing in listOf(false, true)) {
            val expected = listOfNotNull(
                QuitLoss.EDITS.takeIf { unsaved && broken },
                QuitLoss.DRAFTS.takeIf { drafts > 0 },
                QuitLoss.QUICK_LINE.takeIf { typing },
                QuitLoss.FOCUS.takeIf { focusing },
            )
            assertEquals(
                "unsaved=$unsaved broken=$broken drafts=$drafts typing=$typing focusing=$focusing",
                expected, risk(unsaved, broken, drafts, typing, focusing),
            )
        }
        assertEquals("несохранённые правки лежат в копии — не потеря", emptyList<QuitLoss>(), risk(true, false, 0, false, false))
        assertEquals("а вот копии нет — потеря", listOf(QuitLoss.EDITS), risk(true, true, 0, false, false))
    }

    @Test
    fun `вопрос называет ровно то, что пропадёт`() {
        assertEquals(
            listOf(
                "несохранённые правки — копию на этом компьютере записать не удалось",
                "набранное в окнах правки (2)",
                "набранная строка быстрого добавления",
                "работающий фокус-таймер — сигнал об окончании отрезка не прозвучит",
            ),
            quitLines(quitRisk(unsaved = true, copyBroken = true, drafts = 2, typing = true, focusing = true)),
        )
        assertEquals(listOf("набранное в окне правки"), quitLines(quitRisk(false, false, 1, false, false)))
    }

    /** Окно отмечает себя, пока в нём есть что терять, и снимает отметку; окна задачи — ровно открытые. */
    @Test
    fun `окна с набранным — реестр`() {
        val key = Any()
        try {
            Drafts.set(key)
            Drafts.set("привычка")
            assertEquals(2, Drafts.count)
            Drafts.forget("привычка")
            assertEquals(1, Drafts.count)
            Drafts.taskWindows(listOf(1, 2))
            assertEquals(3, Drafts.count)
            Drafts.taskWindows(listOf(2))
            assertEquals("закрытое окно задачи забывается", 2, Drafts.count)
            Drafts.taskWindows(emptyList())
            assertEquals(1, Drafts.count)
        } finally {
            Drafts.forget(key)
            Drafts.taskWindows(emptyList())
        }
        assertEquals(0, Drafts.count)
    }

    @Test
    fun `просьба выйти — терять нечего без вопроса, а ответ доходит до выхода`() {
        val ask = QuitAsk()
        assertFalse("окно ещё не сказало, что не сохранено, — выходят сразу", ask.ask())
        ask.probe = { quitRisk(false, false, 0, false, false) }
        assertFalse("нечего терять — без вопроса", ask.ask())
        assertFalse(ask.asking)
        ask.probe = { quitRisk(false, false, 0, typing = true, focusing = false) }
        assertTrue("есть что терять — спрашивают", ask.ask())
        assertTrue(ask.asking)
        val answers = mutableListOf<Boolean>()
        ask.onAnswer = { answers += it }
        ask.answer(false)
        assertFalse("«Остаться» закрывает вопрос", ask.asking)
        ask.ask()
        ask.answer(true)
        assertEquals(listOf(false, true), answers)
    }

    /** Вопрос в сцене: ряд кнопок внизу — «Остаться» (надпись) и залитая «Выйти» у правого края. */
    private class Question(density: Float) : AutoCloseable {
        var quit = 0
        var stay = 0
        private var background = Color.Unspecified
        val scene = Scene(560, 260, density) {
            PinTheme(dark = false) {
                background = MaterialTheme.colorScheme.background
                QuitContent(listOf("набранное в окне правки", "набранная строка быстрого добавления"), onQuit = { quit++ }, onStay = { stay++ })
            }
        }

        /** Средняя линия ряда кнопок: ряд — отступ 16 и кнопка высотой 40. */
        private fun rowY() = scene.image.height - scene.dp(36f)

        /** Залитая кнопка «Выйти»: у правого края окна с отступом — идём от края влево до кнопки, затем до её левого края. */
        fun quitButton(): IntRect {
            val y = rowY()
            val right = (scene.image.width - 1 downTo 0).first { !scene.has(it, y, background) }
            var left = right
            while (left > 0 && !scene.has(left, y, background)) left--
            assertTrue("кнопка «Выйти» не нашлась: от $left до $right", right - left >= scene.dp(60f))
            return IntRect(left, y - scene.dp(12f), right + 1, y + scene.dp(12f))
        }

        /** Надпись «Остаться» — последний отрезок «не фон» левее залитой кнопки (с отступом от неё). */
        fun stayButton(): IntRect {
            val quit = quitButton()
            val y = (quit.top + quit.bottom) / 2
            val word = scene.spans(y, from = 0, to = quit.left - scene.dp(8f), ink = { !scene.has(it, y, background) }, gap = scene.dp(7f)).lastOrNull()
            assertTrue("кнопка «Остаться» не нашлась", word != null)
            return IntRect(word!!.first, y - scene.dp(8f), word.last + 1, y + scene.dp(8f))
        }

        /** Выше ряда кнопок что-то написано — вопрос перечисляет потери. */
        fun listsLosses(): Boolean {
            val bottom = rowY() - scene.dp(30f)
            return (0 until bottom).any { y -> (0 until scene.image.width).any { x -> !scene.has(x, y, background) } }
        }

        override fun close() = scene.close()
    }

    @Test
    fun `окно вопроса — «Остаться» закрывает его, «Выйти» выходит`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            Question(density).use { q ->
                assertTrue("$what: вопрос не перечисляет потери", q.listsLosses())
                q.scene.click(q.stayButton())
                assertEquals("$what: «Остаться» не сработала", 1, q.stay)
                assertEquals("$what: «Остаться» вышла из программы", 0, q.quit)
            }
            Question(density).use { q ->
                q.scene.click(q.quitButton())
                assertEquals("$what: «Выйти» не сработала", 1, q.quit)
                assertEquals("$what: «Выйти» ещё и осталась", 0, q.stay)
            }
        }
    }
}
