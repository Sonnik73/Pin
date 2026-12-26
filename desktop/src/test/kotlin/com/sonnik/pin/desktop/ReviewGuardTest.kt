package com.sonnik.pin.desktop

import com.sonnik.pin.data.ReviewAction
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Защита от двойного щелчка и переспрос необратимого. В разборе перенесённых действие и переход — один щелчок: следующая
 * карточка встаёт на то же место за кадр, и второй щелчок двойного попадал в ту же кнопку уже следующей задачи — дважды
 * «Сделано» выполняли две задачи, «Удалить» удалял две. Рисуется без экрана, через тему приложения ([PinTheme]); доступа
 * к элементам у такой сцены нет, поэтому кнопки ищут по снимку.
 */
class ReviewGuardTest {
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun task(id: String) =
        EntryEntity(id = id, type = EntryType.ONE_TIME.name, title = "Задача $id", dueDay = today, originalDay = today - 2, rollovers = 2, createdAt = t0, updatedAt = t0)

    // ---------- Часы защиты ----------

    /** Действие пропускается не раньше паузы после предыдущего принятого; первая попытка — всегда. */
    @Test
    fun `защита пропускает действие не раньше паузы`() {
        val guard = DoubleClickGuard(gapMs = 600)
        assertTrue(guard.admit(1_000))
        for (at in 1_001L..1_599L) assertFalse("щелчок через ${at - 1_000} мс после действия сработал", guard.admit(at))
        assertTrue(guard.admit(1_600))
        // Отклонённый щелчок паузу не продлевает: считается от последнего принятого.
        assertFalse(guard.admit(1_700))
        assertTrue(guard.admit(2_200))
    }

    /** Переспрос: «Да» раньше паузы после показа вопроса ничего не делает, после паузы выполняет один раз; «Нет» закрывает вопрос. */
    @Test
    fun `подтверждение срабатывает только после паузы и только когда спросили`() {
        val clock = AtomicLong(5_000)
        var done = 0
        val ask = Ask(now = clock::get).apply { action = { done++ } }
        ask.yes()
        assertEquals("без вопроса «Да» ничего не делает", 0, done)
        ask.ask()
        assertTrue(ask.open)
        ask.yes()
        ask.yes()
        assertEquals("второй щелчок двойного по «Удалить» не подтверждает удаление", 0, done)
        clock.set(5_000 + DOUBLE_CLICK_GAP_MS)
        ask.yes()
        assertEquals(1, done)
        assertFalse("после «Да» вопрос закрыт", ask.open)
        ask.yes()
        assertEquals("повторное «Да» закрытого вопроса ничего не делает", 1, done)
        ask.ask()
        ask.no()
        assertFalse(ask.open)
        clock.set(9_000)
        ask.yes()
        assertEquals(1, done)
    }

    /** Цвета темы, снятые в композиции, — по ним ищут кнопки на снимке. */
    private class Colors {
        var background = Color.Unspecified
        var error = Color.Unspecified
    }

    /** Отрезок [x] на линии [y] — прямоугольник высотой с кнопку, для щелчка по его центру. */
    private fun Scene.hit(x: IntRange, y: Int): IntRect = IntRect(x.first, y - dp(8f), x.last + 1, y + dp(8f))

    // ---------- Разбор перенесённых ----------

    /**
     * Окно разбора в сцене: три перенесённые задачи одного вида (карточки одной высоты — кнопки следующей на тех же местах),
     * часы двигает тест. Кнопки лежат в два ряда: «Оставить на сегодня», «На завтра», «Сделано» — в первом, «В планы» и
     * «Удалить» — во втором.
     */
    private inner class Review(density: Float) : AutoCloseable {
        val clock = AtomicLong(1_000)
        val decisions = mutableListOf<ReviewAction>()
        val acted = mutableListOf<String>()
        private val colors = Colors()
        val scene = Scene(560, 620, density) {
            PinTheme(dark = false) {
                colors.background = MaterialTheme.colorScheme.background
                colors.error = MaterialTheme.colorScheme.error
                CompositionLocalProvider(
                    LocalActions provides Actions(
                        reviewTask = { e, action ->
                            decisions += action
                            acted += when (action) {
                                is ReviewAction.Keep -> "перенесено ${e.id} на ${action.day - today}"
                                is ReviewAction.Done -> "отмечено ${e.id} true"
                                is ReviewAction.ToPlans -> "в планы ${e.id}"
                                is ReviewAction.SkipOccurrence -> "пропуск ${e.id}"
                                ReviewAction.Delete -> "удалено ${e.id}"
                            }
                        },
                    ),
                ) {
                    ReviewContent(PinData((0..2).map { task("$it") }, emptyList(), emptyList(), emptyList(), emptyMap()), today, LocalActions.current, onClose = {}, now = clock::get)
                }
            }
        }

        /**
         * Средняя линия первого ряда кнопок. Залитая кнопка «Оставить на сегодня» — единственное широкое красное место ниже
         * полосы прогресса: ищут снизу её чистый нижний край (надпись разрывает заливку на середине) и отходят вверх почти на
         * полкнопки. По кнопке уже щёлкали — она подсвечена, поэтому заливку узнают по [Scene.redFill].
         */
        fun firstRowY(): Int {
            val s = scene
            val bottom = (s.image.height - 1 downTo 0).firstOrNull { y ->
                s.spans(y, ink = { s.redFill(it, y) }).any { it.last - it.first >= s.dp(100f) }
            }
            assertTrue("кнопка «Оставить на сегодня» в окне разбора не нашлась", bottom != null)
            return bottom!! - s.dp(19f)
        }

        /** Отрезки «не фон» на линии [y]: кнопки ряда слева направо (надпись кнопки с её рамкой — один отрезок). */
        fun row(y: Int): List<IntRange> {
            val s = scene
            return s.spans(y, ink = { !s.has(it, y, colors.background) }, gap = s.dp(7f))
        }

        /** Кнопка первого ряда: 0 — «Оставить на сегодня», 1 — «На завтра», 2 — «Сделано». Кнопки ищут по верхней грани ряда:
         *  там каждая кнопка — один цельный отрезок (заливка или рамка), а на середине контурная кнопка распадается на рамку,
         *  надпись и рамку. */
        fun button(index: Int): IntRect {
            val s = scene
            val mid = firstRowY()
            val bottom = mid + s.dp(19f)
            val top = (bottom - s.dp(42f)..bottom - s.dp(34f)).map { y -> y to row(y) }
                .firstOrNull { (_, spans) -> spans.size == 3 && spans.all { it.last - it.first >= s.dp(30f) } }
            assertTrue("верхние грани трёх кнопок первого ряда не нашлись", top != null)
            return s.hit(top!!.second[index], mid)
        }

        /** Кнопка «В планы» — во втором ряду, левее красной кнопки удаления (на середине ряда она — рамка, надпись и рамка). */
        fun plans(): IntRect {
            val red = delete()
            val y = (red.top + red.bottom) / 2
            val spans = row(y).filter { it.last < red.left }
            assertTrue("кнопка «В планы» во втором ряду не нашлась: отрезков ${spans.size}", spans.isNotEmpty())
            return scene.hit(spans.first().first..spans.last().last, y)
        }

        /** Красная кнопка удаления ниже карточки — «Удалить», а после вопроса «Да, удалить» (по ней уже щёлкали — она подсвечена). */
        fun delete(): IntRect {
            val box = scene.box(colors.error, yFrom = firstRowY() + scene.dp(30f), tolerance = FOCUSED_TEXT_TOLERANCE)
            assertTrue("кнопка удаления не нашлась", box != null)
            return box!!
        }

        fun afterPause() = clock.set(clock.get() + DOUBLE_CLICK_GAP_MS)

        override fun close() = scene.close()
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun reviewReasonTypedInCardAppliesOnce() {
        Review(1f).use { r ->
            // Поле закреплено внизу карточки над кнопками, пока видны и заголовок, и действия.
            r.scene.click(120, r.firstRowY() - r.scene.dp(82f))
            for (ch in "  Жду ответ  ") {
                val typed = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, ch)
                r.scene.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, ch.code, nativeEvent = typed))
            }
            repeat(2) { r.scene.render() }
            r.scene.click(r.button(1))
            assertEquals(ReviewAction.Keep(today + 1, "Жду ответ"), r.decisions.single())
            r.afterPause()
            r.scene.click(r.button(0))
            assertEquals(ReviewAction.Keep(today, ""), r.decisions.last())
            assertEquals(2, r.decisions.size)
        }
    }

    /** Двойной щелчок по кнопке разбора действует на одну задачу, а не на две; после паузы кнопка снова работает. */
    @Test
    fun `двойной щелчок в разборе действует на одну задачу`() {
        // Где искать кнопку → что записывает первое нажатие и второе (второе — уже по следующей задаче).
        val actions = listOf<(Review) -> IntRect>({ it.button(0) }, { it.button(1) }, { it.button(2) }, { it.plans() })
        val expected = listOf(
            "перенесено 0 на 0" to "перенесено 1 на 0",
            "перенесено 0 на 1" to "перенесено 1 на 1",
            "отмечено 0 true" to "отмечено 1 true",
            "в планы 0" to "в планы 1",
        )
        for (density in listOf(1f, 2f)) for ((index, find) in actions.withIndex()) {
            val (once, twice) = expected[index]
            val what = "масштаб ${(density * 100).toInt()}%, кнопка $index"
            Review(density).use { r ->
                r.scene.click(find(r))
                r.scene.click(find(r))
                assertEquals("", r.decisions.single().reason)
                assertEquals("$what: второй щелчок двойного сработал по следующей задаче", listOf(once), r.acted)
                r.afterPause()
                r.scene.click(find(r))
                assertEquals("$what: после паузы кнопка снова работает", listOf(once, twice), r.acted)
            }
        }
    }

    /** «Удалить» в разборе спрашивает: первый щелчок — вопрос, второй щелчок двойного (по «Да, удалить») не удаляет, после паузы удаляет одну. */
    @Test
    fun `удаление в разборе спрашивает и не срабатывает от двойного щелчка`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            Review(density).use { r ->
                val before = r.delete()
                r.scene.click(before)
                assertTrue("$what: первый щелчок по «Удалить» удалил без вопроса", r.acted.isEmpty())
                val yes = r.delete()
                assertTrue("$what: вопрос не длиннее кнопки — на её месте оказалось «Да, удалить»", yes.left > before.left + r.scene.dp(40f))
                r.scene.click(yes)
                assertTrue("$what: второй щелчок двойного удалил задачу без подтверждения", r.acted.isEmpty())
                r.afterPause()
                r.scene.click(r.delete())
                assertEquals("$what: «Да, удалить» после паузы", listOf("удалено 0"), r.acted)
            }
        }
    }

    // ---------- Окно правки: нижний ряд ----------

    /** Нижний ряд окна правки в сцене. Часы у ряда настоящие — подтверждение ждёт настоящей паузы ([Thread.sleep]). */
    private inner class Footer(density: Float) : AutoCloseable {
        var saved = 0
        val deleted = mutableListOf<String>()
        private val colors = Colors()
        val scene = Scene(620, 80, density) {
            PinTheme(dark = false) {
                colors.background = MaterialTheme.colorScheme.background
                colors.error = MaterialTheme.colorScheme.error
                EditorFooter(
                    EditTarget("1", today), task("1"), today,
                    canSave = false, markEnabled = true,
                    onPrint = {}, onMark = {}, onDelete = { deleted += it }, onClose = {}, onSave = { saved++ },
                )
            }
        }

        /** Красная кнопка удаления — «Удалить», а после вопроса «Да, удалить» (вопрос и «Нет» — обычным текстом). */
        fun delete(): IntRect {
            val box = scene.box(colors.error, tolerance = FOCUSED_TEXT_TOLERANCE)
            assertTrue("кнопка «Удалить» в нижнем ряду не нашлась", box != null)
            return box!!
        }

        private fun rowY(red: IntRect = delete()): Int = (red.top + red.bottom) / 2

        /** Кнопка «Нет» — первая надпись справа от красной кнопки (не считая подсветки и отступов самой красной). */
        fun no(): IntRect {
            val red = delete()
            val y = rowY(red)
            val bg = colors.background
            val from = red.right + scene.dp(16f)
            val start = scene.spans(y, from = from, ink = { !scene.has(it, y, bg) }, gap = scene.dp(7f)).firstOrNull { it.last - it.first >= scene.dp(10f) }
            assertTrue("кнопка «Нет» не нашлась", start != null)
            return scene.hit(start!!, y)
        }

        /** Последняя кнопка ряда — «Сохранить» (залитая, у правого края окна, с отступом от него). */
        fun save(): IntRect {
            val y = rowY()
            val bg = colors.background
            // От правого края окна до кнопки — отступ: идём влево до кнопки, затем до её левого края.
            val right = (scene.image.width - 1 downTo 0).first { !scene.has(it, y, bg) }
            var left = right
            while (left > 0 && !scene.has(left, y, bg)) left--
            assertTrue("кнопка «Сохранить» не нашлась: от $left до $right", right - left >= scene.dp(60f))
            return scene.hit((left + scene.dp(6f))..(right - scene.dp(6f)), y)
        }

        override fun close() = scene.close()
    }

    /** «Удалить» в окне задачи — в два шага: первый щелчок спрашивает, второй щелчок двойного не удаляет, после паузы «Да, удалить» удаляет. */
    @Test
    fun `удаление в окне задачи в два шага и не срабатывает от двойного щелчка`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            Footer(density).use { f ->
                // «Сохранить» недоступна (ничего не менялось): щелчок по ней ничего не сохраняет.
                f.scene.click(f.save())
                assertEquals("$what: недоступная «Сохранить» сохранила", 0, f.saved)
                val before = f.delete()
                f.scene.click(before)
                assertTrue("$what: первый щелчок по «Удалить» удалил без вопроса", f.deleted.isEmpty())
                val yes = f.delete()
                assertTrue("$what: вопрос не длиннее кнопки — на её месте оказалось «Да, удалить»", yes.left > before.left + f.scene.dp(40f))
                // Щелчок туда же, где была кнопка «Удалить»: там теперь текст вопроса.
                f.scene.click(before)
                assertTrue("$what: второй щелчок двойного удалил задачу", f.deleted.isEmpty())
                Thread.sleep(DOUBLE_CLICK_GAP_MS + 200)
                f.scene.click(f.delete())
                assertEquals("$what: «Да, удалить» после паузы", listOf("1"), f.deleted)
            }
        }
    }

    /** «Да, удалить» не срабатывает сразу после вопроса, даже если щёлкнуть точно по ней: у подтверждения своя пауза. «Нет» закрывает вопрос. */
    @Test
    fun `подтверждение удаления не срабатывает раньше паузы даже точным щелчком`() {
        Footer(1f).use { f ->
            val before = f.delete()
            f.scene.click(before)
            val yes = f.delete()
            f.scene.click(yes)
            f.scene.click(yes)
            assertTrue("два быстрых щелчка по «Да, удалить» удалили задачу", f.deleted.isEmpty())
            f.scene.click(f.no())
            val again = f.delete()
            assertTrue("после «Нет» на месте кнопки снова «Удалить» (${again.left} против ${before.left})", Math.abs(again.left - before.left) <= f.scene.dp(2f))
        }
    }

    // ---------- Строка ошибки над кнопками ----------

    /** Сообщение проверки стоит отдельной строкой над кнопками: поля прокручиваются, а сообщение остаётся в окне. */
    @Test
    fun `сообщение ошибки видно над кнопками даже когда поля не помещаются`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            val colors = Colors()
            fun form(withError: String?) = Scene(560, 320, density) {
                PinTheme(dark = false) {
                    colors.error = MaterialTheme.colorScheme.error
                    DialogBody(
                        buttons = {
                            Spacer(Modifier.weight(1f))
                            OutlinedButton(onClick = {}) { Text("Отмена") }
                            Button(onClick = {}) { Text("Сохранить") }
                        },
                        error = withError,
                    ) {
                        repeat(40) { Text("Поле $it") }
                    }
                }
            }
            form(null).use { s -> assertNull("$what: без ошибки красной строки нет", s.box(colors.error)) }
            form("Напишите, что сделать").use { s ->
                val box = s.box(colors.error)
                assertTrue("$what: сообщение об ошибке не нарисовано", box != null)
                // Сообщение — над рядом кнопок: ряд занимает низ окна (кнопка 40 и отступы по 16), сообщение целиком выше него.
                assertTrue("$what: сообщение не над кнопками (низ ${box!!.bottom} из ${s.image.height})", box.bottom <= s.image.height - s.dp(48f))
            }
        }
    }
}
