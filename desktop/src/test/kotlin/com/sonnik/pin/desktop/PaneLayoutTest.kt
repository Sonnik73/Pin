package com.sonnik.pin.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.TaskStatus
import java.awt.image.BufferedImage
import java.time.LocalDate
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Раскладка панелей Windows-версии (1.18): «Сегодня» в две колонки на широкой панели, разбор перенесённых — действием
 * в заголовке раздела, названия задач в клетках календаря, окно задачи в две колонки. Рисуется без экрана, через тему
 * приложения ([PinTheme]); доступа к элементам у такой сцены нет, поэтому всё считается по снимку.
 */
@OptIn(ExperimentalComposeUiApi::class)
class PaneLayoutTest {
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun task(id: String, title: String, day: Long? = today, type: EntryType = EntryType.ONE_TIME) =
        EntryEntity(id = id, type = type.name, title = title, dueDay = day, originalDay = day, createdAt = t0, updatedAt = t0)

    /** Только перенесённая задача: на «Сегодня» один раздел — «Перенесённые · 1» с разбором в заголовке. */
    private fun rolledOver() = PinData(
        listOf(task("1", "Отправить отчёт по серверам").copy(originalDay = today - 3, rollovers = 3)),
        emptyList(), emptyList(), emptyList(), emptyMap(),
    )

    /** День с прогрессом, событием и привычкой: перенесённая, сегодняшняя, выполненная задачи, привычка и день рождения через три дня. */
    private fun fullDay() = PinData(
        entries = listOf(
            task("1", "Отправить отчёт по серверам").copy(originalDay = today - 3, rollovers = 3),
            task("2", "Записаться к стоматологу").copy(originalDay = today - 1, rollovers = 1),
            task("6", "Полить цветы").copy(status = TaskStatus.DONE.name, completedDay = today, completedAt = t0),
            task("h", "Зарядка 15 минут", null, EntryType.HABIT).copy(repeatAnchor = today - 30, timeMinutes = 7 * 60),
            task("b", "Поздравить: Аня", today + 3, EntryType.BIRTHDAY).copy(personId = "p1", birthYear = 1990, repeatAnchor = today + 3),
        ),
        people = listOf(PersonEntity("p1", "Аня", "FRIEND", createdAt = t0, updatedAt = t0)),
        lists = emptyList(),
        journal = emptyList(),
        blobs = emptyMap(),
    )

    /** Задача со временем и человек в файле: напоминания доступны — в левой колонке окна восемь остановок Tab, а под колонками — выбор ответственного. */
    private fun timed() = PinData(
        listOf(task("3", "Созвон с поставщиком").copy(timeMinutes = 11 * 60)),
        listOf(PersonEntity("p1", "Аня", "FRIEND", createdAt = t0, updatedAt = t0)),
        emptyList(), emptyList(), emptyMap(),
    )

    // ---------- Поиск по снимку ----------

    /** Цвета темы, снятые в композиции, — по ним ищут карточки и надписи на снимке. */
    private class Colors {
        var background = Color.Unspecified
        var onSurface = Color.Unspecified
        var progress = Color.Unspecified
        var primary = Color.Unspecified
        var secondaryContainer = Color.Unspecified
        var surfaceContainer = Color.Unspecified
        var surfaceContainerLow = Color.Unspecified
        var tertiary = Color.Unspecified
        var tertiaryContainer = Color.Unspecified
    }

    @Composable
    private fun Colors.capture() {
        val scheme = MaterialTheme.colorScheme
        background = scheme.background
        onSurface = scheme.onSurface
        progress = androidx.compose.ui.graphics.lerp(scheme.surfaceContainer, scheme.primary, 0.09f)
        primary = scheme.primary
        secondaryContainer = scheme.secondaryContainer
        surfaceContainer = scheme.surfaceContainer
        surfaceContainerLow = scheme.surfaceContainerLow
        tertiary = scheme.tertiary
        tertiaryContainer = scheme.tertiaryContainer
    }

    /**
     * Карточка, залитая цветом [color], в полосе от [xFrom] до [xTo] и от [yFrom]: строки, где цвет идёт сплошной полосой
     * не короче [minRun]. Края чипов и сглаженный текст близки к цвету карточки, но полосой не идут — в расчёт не попадают.
     */
    private fun Scene.card(
        color: Color,
        xFrom: Int = 0,
        xTo: Int = image.width,
        minRun: Int = 200,
        yFrom: Int = 0,
    ): IntRect? {
        var left = image.width
        var top = -1
        var right = -1
        var bottom = -1
        for (y in yFrom until image.height) {
            var rowLeft = xTo
            var rowRight = xFrom
            var run = 0
            var best = 0
            for (x in xFrom until xTo) {
                // Нижний блик у задач в «Эмали» отличается от заливки сводок всего на два шага RGB.
                run = if (has(x, y, color, tolerance = 1)) run + 1 else 0
                best = maxOf(best, run)
                // Кольцо и текст разрывают строку. Учитываем заливку с обеих сторон,
                // пропуская отдельные пиксели тени и сглаженных краёв.
                if (run >= 8) {
                    rowLeft = minOf(rowLeft, x + 1 - run)
                    rowRight = x + 1
                }
            }
            if (best < minRun) continue
            left = minOf(left, rowLeft)
            right = maxOf(right, rowRight)
            if (top < 0) top = y
            bottom = y
        }
        return if (top < 0) null else IntRect(left, top, right, bottom + 1)
    }

    /**
     * Надпись или заливка цвета [color] — прямоугольник её пикселей в полосе от [xFrom] до [xTo] и от [yFrom] до [yTo];
     * null — такой нет. Строку сведений карточки («перенесено 3 раза» — тем же цветом, что и заголовок) отсекают
     * границей карточки.
     */
    private fun Scene.ink(color: Color, xFrom: Int = 0, xTo: Int = image.width, yFrom: Int = 0, yTo: Int = image.height): IntRect? {
        var left = image.width
        var top = image.height
        var right = -1
        var bottom = -1
        for (y in yFrom until yTo) for (x in xFrom until xTo) {
            if (!has(x, y, color)) continue
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
        }
        return if (right < 0) null else IntRect(left, top, right + 1, bottom + 1)
    }

    /** Край карточки: сглаженный край её скругления может сдвинуться на пиксель. */
    private fun assertEdge(what: String, expected: Int, actual: Int) =
        assertTrue("$what: ждали $expected, вышло $actual", abs(expected - actual) <= 1)

    /** «Сегодня» в сцене заданной ширины (плотность 1: пиксели равны dp). */
    private inner class Today(width: Int, data: PinData, actions: Actions = Actions()) : AutoCloseable {
        val colors = Colors()
        val scene = Scene(width, 820, 1f) {
            PinTheme(dark = false, style = com.sonnik.pin.engine.PinStyle.ENAMEL) {
                colors.capture()
                CompositionLocalProvider(LocalActions provides actions) { TodayPane(data, today) }
            }
        }

        fun card(color: Color, xFrom: Int = 0, xTo: Int = scene.image.width, minRun: Int = 200) = scene.card(color, xFrom, xTo, minRun)
        fun ink(color: Color, xFrom: Int = 0, xTo: Int = scene.image.width, yFrom: Int = 0, yTo: Int = scene.image.height) =
            scene.ink(color, xFrom, xTo, yFrom, yTo)

        override fun close() = scene.close()
    }

    // ---------- «Сегодня» в две колонки ----------

    /** Панель от 1000 dp — две колонки: прогресс, событие и привычки уходят направо и начинаются вровень с шапкой; уже — одна колонка. */
    @Test
    fun `«Сегодня» — от 1000 dp две колонки, уже одна`() {
        val data = fullDay()
        Today(1120, data).use { t ->
            // Правая колонка: 320 dp да 16 dp до неё, внутри отступ 20 — карточка прогресса занимает 800..1100.
            val progress = requireNotNull(t.card(t.colors.progress)) { "нет карточки прогресса" }
            assertEdge("левый край прогресса", 800, progress.left)
            assertEdge("правый край прогресса", 1100, progress.right)
            assertEdge("прогресс начинается вровень с шапкой", 20, progress.top)
            val events = requireNotNull(t.card(t.colors.tertiaryContainer, xFrom = 800)) { "события не в правой колонке" }
            assertEdge("левый край событий", 800, events.left)
            assertTrue("события — под прогрессом", events.top >= progress.bottom + 10)
            val habit = requireNotNull(t.card(t.colors.surfaceContainerLow, xFrom = 800)) { "привычки не в правой колонке" }
            assertEdge("правый край привычек", 1100, habit.right)
            // Слева — задачи: карточки начинаются вровень с шапкой (20 dp от края) и не заходят в правую колонку.
            val card = requireNotNull(t.card(t.colors.surfaceContainerLow, xTo = 784)) { "нет карточек задач слева" }
            assertEdge("левый край карточек задач", 20, card.left)
            assertEdge("правый край карточек задач", 764, card.right)
            assertNull("в левой колонке не осталось карточки прогресса", t.card(t.colors.progress, xTo = 784))
        }
        // Граница: ровно 1000 dp — ещё две колонки, на пиксель уже — одна.
        Today(1000, data).use { t -> assertEdge("левый край прогресса на границе", 680, requireNotNull(t.card(t.colors.progress)).left) }
        Today(999, data).use { t ->
            val progress = requireNotNull(t.card(t.colors.progress)) { "нет карточки прогресса" }
            assertTrue("уже 1000 dp — одна колонка по центру: ${progress.left}", progress.left in 100..120)
        }
        Today(760, data).use { t ->
            val progress = requireNotNull(t.card(t.colors.progress)) { "нет карточки прогресса" }
            assertEdge("левый край прогресса в одной колонке", 20, progress.left)
            assertEdge("правый край прогресса в одной колонке", 740, progress.right)
            assertTrue("в одной колонке прогресс сразу под быстрым добавлением", progress.top in 136..170)
            val events = requireNotNull(t.card(t.colors.surfaceContainer, xTo = 380)) { "нет сводки событий" }
            val habits = requireNotNull(t.card(t.colors.surfaceContainer, xFrom = 380)) { "нет сводки привычек" }
            assertEdge("сводки на одной линии", events.top, habits.top)
            assertEdge("правый край привычек", 740, habits.right)
            assertTrue("между сводками есть зазор", habits.left > events.right)
            assertEdge("события под прогрессом, от того же края", 20, events.left)
            assertTrue("между прогрессом и сводками мало места: $progress, $events", events.top >= progress.bottom + 10)
            val tasksTop = requireNotNull(t.card(t.colors.surfaceContainerLow)).top
            // Перемещение строк LazyColumn начинается после переразметки. Сравниваем
            // положение карточек до нажатия и после завершения анимации.
            fun clickSummary(bounds: IntRect) {
                t.scene.click(bounds)
                t.scene.settle()
            }
            assertNull("карточка событий изначально свёрнута", t.card(t.colors.tertiaryContainer))
            clickSummary(events)
            assertTrue("по нажатию события раскрываются", requireNotNull(t.card(t.colors.tertiaryContainer)).top > events.bottom)
            clickSummary(events)
            assertNull("повторное нажатие сворачивает события", t.card(t.colors.tertiaryContainer))
            assertEdge("после сворачивания событий задачи вернулись на место", tasksTop, requireNotNull(t.card(t.colors.surfaceContainerLow)).top)
            clickSummary(habits)
            assertTrue("привычки раскрываются перед задачами", requireNotNull(t.card(t.colors.surfaceContainerLow)).top < tasksTop)
            clickSummary(habits)
            assertEdge("после сворачивания задачи вернулись на место", tasksTop, requireNotNull(t.card(t.colors.surfaceContainerLow)).top)
        }
    }

    /** Разбор перенесённых — кнопка «Разобрать →» в строке заголовка раздела, той же линией, что и заголовок, и правым краем вровень со строками; отдельной плашки больше нет. Ссылка «Архив выполненных →» — под разделами, от того же края, что и карточки. */
    @Test
    fun `разбор перенесённых — действием в заголовке раздела`() {
        for (width in listOf(1120, 760)) {
            var reviews = 0
            var archived: com.sonnik.pin.engine.SearchState? = null
            Today(width, rolledOver(), Actions(review = { reviews++ }, search = { archived = it })).use { t ->
                val mid = width / 2
                assertNull("ширина $width: отдельная плашка разбора на месте", t.card(t.colors.tertiaryContainer))
                val card = requireNotNull(t.card(t.colors.surfaceContainerLow)) { "ширина $width: нет карточки перенесённой задачи" }
                val title = requireNotNull(t.ink(t.colors.onSurface, xTo = mid, yFrom = card.top - 44, yTo = card.top)) { "ширина $width: нет заголовка «Перенесённые»" }
                val action = requireNotNull(t.ink(t.colors.tertiary, xFrom = mid, yFrom = card.top - 44, yTo = card.top)) { "ширина $width: нет кнопки «Разобрать →» справа в строке заголовка" }
                assertTrue(
                    "ширина $width: кнопка не в той же строке, что и заголовок (${title.top}..${title.bottom} и ${action.top}..${action.bottom})",
                    abs((title.top + title.bottom) - (action.top + action.bottom)) <= 6,
                )
                // Край текста — не край его клетки: у стрелки «→» правый вынос в несколько пикселей.
                assertTrue("ширина $width: правый край кнопки (${action.right}) не вровень со строками (${card.right})", abs(action.right - card.right) <= 4)
                assertTrue("ширина $width: первая задача сразу под заголовком", card.top - title.bottom in 1..24)
                // Под разделами — ссылка в архив; её текст начинается от того же края, что и карточки.
                val archive = requireNotNull(t.ink(t.colors.primary, yFrom = card.bottom)) { "ширина $width: нет ссылки «Архив выполненных →» под разделами" }
                assertTrue("ширина $width: текст ссылки «Архив выполненных →» (${archive.left}) не от края карточек (${card.left})", abs(archive.left - card.left) <= 2)
                assertTrue("ширина $width: ссылка не там, где раздел", archive.top > card.bottom)
                t.scene.click(action)
                assertEquals("ширина $width: щелчок по кнопке не открыл разбор", 1, reviews)
                t.scene.click(archive)
                assertEquals("ширина $width: щелчок по ссылке не открыл архив", com.sonnik.pin.engine.SearchState.DONE, archived)
            }
        }
    }

    // ---------- Календарь: названия задач в клетках месяца ----------

    /** В клетках — только открытые задачи дня: дни рождения и праздники (они — события), будущие повторы и выполненное не считаются; внутри дня важные и утренние первыми. */
    @Test
    fun `в клетках месяца — открытые задачи дня, важные и утренние первыми`() {
        val data = PinData(
            entries = listOf(
                task("a", "Отчёт").copy(timeMinutes = 18 * 60),
                task("b", "Созвон").copy(priority = Priority.HIGH.level),
                task("c", "Зарядка").copy(timeMinutes = 9 * 60),
                task("d", "Уборка", today - 5).copy(type = EntryType.RECURRING.name, repeatRule = "daily", repeatAnchor = today - 10),
                task("h", "Поздравить: Аня", today + 3, EntryType.BIRTHDAY).copy(repeatAnchor = today + 3),
                task("x", "Уже сделано").copy(status = TaskStatus.DONE.name, completedDay = today),
            ),
            people = emptyList(),
            lists = emptyList(),
            journal = listOf(JournalEntity(entryId = "x", event = JournalEvent.DONE, day = today, at = t0, kind = "ONE_TIME", priority = 1, rollovers = 0)),
            blobs = emptyMap(),
        )
        val byDay = monthOpenTasks(data.dayItemsBetween(today - 10, today + 10, today))
        assertEquals(listOf("b", "c", "a", "d"), byDay.getValue(today).map { it.id })
        assertNull("день рождения — событие, не задача", byDay[today + 3])
        assertNull("будущий повтор — точкой, не названием", byDay[today + 1])
    }

    /** Строки клетки: события, затем задачи, всего не больше влезающего; что не влезло — строкой «+N» на месте последней. */
    @Test
    fun `строки клетки месяца — события, задачи и «+N» за не влезшим`() {
        fun monthCellLines(events: List<String>, tasks: List<String>, room: Int) =
            monthCellLines(events, tasks, room) { "+$it" }
        val events = listOf("🎉 Первое", "🎉 Второе", "🎉 Третье", "🎉 Четвёртое")
        val tasks = listOf("Задача 1", "Задача 2", "Задача 3", "Задача 4")
        assertEquals(emptyList<String>(), monthCellLines(emptyList(), emptyList(), 3))
        assertEquals(listOf("Задача 1", "Задача 2"), monthCellLines(emptyList(), tasks.take(2), 3))
        assertEquals(listOf("Задача 1", "Задача 2", "+2"), monthCellLines(emptyList(), tasks, 3))
        assertEquals(listOf("Задача 1", "+3"), monthCellLines(emptyList(), tasks, 2))
        assertEquals(listOf("+4"), monthCellLines(emptyList(), tasks, 1))
        assertEquals(listOf("🎉 Первое", "Задача 1", "Задача 2"), monthCellLines(events.take(1), tasks.take(2), 3))
        assertEquals(listOf("🎉 Первое", "🎉 Второе", "Задача 1"), monthCellLines(events.take(2), tasks.take(1), 3))
        assertEquals(listOf("🎉 Первое", "🎉 Второе", "+4"), monthCellLines(events.take(2), tasks, 3))
        assertEquals(listOf("🎉 Первое", "🎉 Второе", "+1"), monthCellLines(events.take(3), emptyList(), 3))
        assertEquals(listOf("🎉 Первое", "🎉 Второе", "+2"), monthCellLines(events, emptyList(), 3))
        assertEquals(listOf("🎉 Первое", "Задача 1"), monthCellLines(events.take(1), tasks.take(1), 2))
        assertEquals(listOf("🎉 Первое", "+4"), monthCellLines(events.take(1), tasks, 2))
    }

    // ---------- Окно задачи: короткие поля в две колонки ----------

    /** Окно задачи в сцене: никуда не пишет, файл не спрашивает; [focus] — менеджер фокуса сцены. */
    private inner class Editor(width: Int, height: Int, data: PinData, id: String?) : AutoCloseable {
        val colors = Colors()
        var focus: FocusManager? = null
        val scene = Scene(width, height, 1f) {
            PinTheme(dark = false) {
                colors.capture()
                focus = LocalFocusManager.current
                EditorContent(
                    data, EditTarget(id, today), today, onClose = {}, onSave = {}, onDelete = {}, onAttach = { _, _, _ -> }, onRemoveAttachment = { _, _ -> },
                    onCreateList = {}, onPrint = { _, _, _, _ -> }, pickFile = { null },
                )
            }
        }

        override fun close() = scene.close()
    }

    /** Две колонки, пока каждой достаётся не меньше 330 dp: выбранному приоритету — справа от даты и времени, на их уровне; в узком окне — под ними. */
    @Test
    fun `короткие поля окна задачи — в две колонки, пока каждой достаётся 330 dp`() {
        assertFalse(editorTwoColumns(687.9.dp))
        assertTrue(editorTwoColumns(688.dp))
        assertTrue(editorTwoColumns(712.dp))
        for ((width, column) in listOf(EDITOR_WIDTH to true, 620 to false)) {
            Editor(width, 1100, timed(), "3").use { e ->
                val s = e.scene
                // Выбранный приоритет «Обычный»: в двух колонках его ищут правее раздела колонок, в узком окне — ниже
                // напоминаний (выбранный быстрый выбор дня «Сегодня» — того же цвета).
                val chip = requireNotNull(
                    if (column) s.card(e.colors.secondaryContainer, xFrom = 380, minRun = 60) else s.card(e.colors.secondaryContainer, minRun = 60, yFrom = 450),
                ) { "ширина $width: нет выбранного приоритета «Обычный»" }
                if (column) {
                    assertTrue("ширина $width: приоритет (${chip.left}, ${chip.top}) не в правой колонке на уровне полей даты", chip.left > 400 && chip.top < 200)
                } else {
                    // «Обычный» — второй из трёх чипов: первый начинается от края формы.
                    assertTrue("ширина $width: приоритет в узком окне (${chip.left}) не у левого края", chip.left in 100..125)
                    assertTrue("ширина $width: приоритет в узком окне не под напоминаниями (${chip.top})", chip.top > 450)
                }
            }
        }
    }

    /**
     * Полоса двух колонок на снимке 760×900: под полем названия и до выбора ответственного; левая колонка — левее [SPLIT].
     * Сразу под полосой (от [BOTTOM] до [RESPONSIBLE_BOTTOM], 499..539) стоит выбор ответственного «Не задано ▾», левее
     * раздела, — и только за ним поле тегов (564..621).
     * Фокус в сцене без экрана виден только по снимку: после каждого Tab считается, в какой колонке изменились пиксели.
     */
    private object Band {
        const val TOP = 95
        const val BOTTOM = 460
        const val SPLIT = 380
        const val RESPONSIBLE_BOTTOM = 550
    }

    /** Сколько пикселей полосы изменилось между кадрами: в левой колонке и в правой. */
    private fun changed(a: BufferedImage, b: BufferedImage): Pair<Int, Int> {
        var left = 0
        var right = 0
        for (y in Band.TOP until Band.BOTTOM) for (x in 0 until a.width) {
            if (a.getRGB(x, y) == b.getRGB(x, y)) continue
            if (x < Band.SPLIT) left++ else right++
        }
        return left to right
    }

    /** Сколько пикселей горизонтальной полосы снимка (от [yFrom] до [yTo], от края до [xTo]) изменилось между кадрами. */
    private fun changedIn(a: BufferedImage, b: BufferedImage, yFrom: Int, yTo: Int, xTo: Int = a.width): Int {
        var n = 0
        for (y in yFrom until yTo) for (x in 0 until minOf(xTo, a.width)) if (a.getRGB(x, y) != b.getRGB(x, y)) n++
        return n
    }

    /** Кадры — пока снимок не перестанет меняться (не меньше [first] и не больше [frames]): смена фокуса видна не сразу — сначала она доходит до композиции, потом заканчиваются анимации рамок. */
    private fun Scene.settle(first: Int = 3, frames: Int = 10): BufferedImage {
        repeat(first) { render() }
        var last = copy(image)
        repeat(frames - first) {
            render()
            var same = true
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    if (last.getRGB(x, y) != image.getRGB(x, y)) { same = false; break }
                }
                if (!same) break
            }
            if (same) return image
            last = copy(image)
        }
        return image
    }

    /** Фокус в сцене без экрана виден только по снимку: кадр после каждого Tab ([FocusDirection.Next]) или Shift+Tab и что изменилось в полосе колонок с предыдущим кадром; [before] и [after] — кадры до и после последнего шага. */
    private inner class TabWalk(private val s: Scene, private val focus: () -> FocusManager?) {
        var before: BufferedImage
        var after: BufferedImage

        init {
            s.click(380, 56) // поле названия: с него начинается обход по Tab
            s.settle()
            before = copy(s.image)
            after = before
        }

        fun tab(direction: FocusDirection): Pair<Int, Int> {
            before = after
            focus()?.moveFocus(direction)
            after = copy(s.settle())
            return changed(before, after)
        }
    }

    /** Взяло ли поле тегов фокус: рамка поля у левого края формы (20..30) стала цветом акцента. */
    private fun Scene.tagsFocused(primary: Color, yFrom: Int, yTo: Int) = ink(primary, xFrom = 20, xTo = 30, yFrom = yFrom, yTo = yTo) != null

    /**
     * Tab идёт сначала по всей левой колонке, затем по правой, из «Повтор» — в выбор ответственного и только потом в теги
     * (порядок до двух колонок); Shift+Tab из тегов возвращается через ответственного в правую колонку, а из её начала — в конец левой.
     */
    @Test
    fun `Tab в окне задачи идёт сначала по левой колонке, затем по правой`() {
        Editor(EDITOR_WIDTH, 900, timed(), "3").use { e ->
            val s = e.scene
            fun tagsFocused() = s.tagsFocused(e.colors.primary, yFrom = 555, yTo = 640)
            val walk = TabWalk(s) { e.focus }
            // Вперёд: дата, время, три быстрых выбора дня, выбор напоминания, его снятие и «+ Добавить напоминание» — восемь
            // остановок левой колонки; правая всё это время не тронута.
            repeat(8) { step ->
                val (left, right) = walk.tab(FocusDirection.Next)
                assertTrue("Tab ${step + 1}: в левой колонке ничего не изменилось", left > 0)
                assertEquals("Tab ${step + 1}: фокус ушёл в правую колонку раньше конца левой", 0, right)
            }
            run {
                val (left, right) = walk.tab(FocusDirection.Next)
                assertTrue("Tab 9: левая колонка не отпустила фокус", left > 0)
                assertTrue("Tab 9: из конца левой колонки фокус не пришёл в правую", right > 0)
            }
            // В правой: «Низкий», «Обычный», «Важный», выбор списка, новый список, «Создать» — шесть переходов внутри неё.
            repeat(6) { step ->
                val (left, right) = walk.tab(FocusDirection.Next)
                assertEquals("Tab ${10 + step}: фокус вернулся в левую колонку", 0, left)
                assertTrue("Tab ${10 + step}: в правой колонке ничего не изменилось", right > 0)
            }
            // Из «Повтор» — в выбор ответственного (в полосе колонок лишь «Повтор» отпустил фокус), из него — в теги.
            run {
                val (left, right) = walk.tab(FocusDirection.Next)
                assertEquals("Tab 16: фокус вернулся в левую колонку", 0, left)
                assertTrue("Tab 16: «Повтор» не отпустил фокус", right > 0)
                assertTrue("Tab 16: из «Повтор» фокус не пришёл к выбору ответственного", changedIn(walk.before, walk.after, Band.BOTTOM, Band.RESPONSIBLE_BOTTOM, Band.SPLIT) > 0)
                assertFalse("Tab 16: фокус перескочил в теги, минуя ответственного", tagsFocused())
            }
            run {
                walk.tab(FocusDirection.Next)
                assertTrue("Tab 17: из ответственного фокус не пришёл в теги", tagsFocused())
            }
            // Назад: из тегов — в выбор ответственного (полоса колонок не тронута), из него — в «Повтор», затем по правой
            // колонке (в ней семь остановок), и не раньше её начала — в конец левой.
            run {
                val (left, right) = walk.tab(FocusDirection.Previous)
                assertEquals("Shift+Tab 1: из тегов фокус ушёл мимо ответственного, прямо в колонку", 0, left + right)
                assertTrue("Shift+Tab 1: выбор ответственного не получил фокус", changedIn(walk.before, walk.after, Band.BOTTOM, Band.RESPONSIBLE_BOTTOM, Band.SPLIT) > 0)
                assertFalse("Shift+Tab 1: теги не отпустили фокус", tagsFocused())
            }
            run {
                val (left, right) = walk.tab(FocusDirection.Previous)
                assertEquals("Shift+Tab 2: из ответственного фокус ушёл в левую колонку", 0, left)
                assertTrue("Shift+Tab 2: из ответственного фокус не пришёл в «Повтор»", right > 0)
            }
            repeat(6) { step ->
                val (left, right) = walk.tab(FocusDirection.Previous)
                assertEquals("Shift+Tab ${3 + step}: фокус вернулся в левую колонку раньше конца правой", 0, left)
                assertTrue("Shift+Tab ${3 + step}: в правой колонке ничего не изменилось", right > 0)
            }
            run {
                val (left, right) = walk.tab(FocusDirection.Previous)
                assertTrue("Shift+Tab 9: правая колонка не отпустила фокус", right > 0)
                assertTrue("Shift+Tab 9: из начала правой колонки фокус не пришёл в конец левой", left > 0)
            }
        }
    }

    /**
     * В узком окне (одна колонка, 620×1100 — всё поле тегов видно, окно не прокручивается) порядок Tab тот же, что был до
     * двух колонок: «Повтор» → выбор ответственного → теги, и обратно — через ответственного, а не напрямик.
     * Полосы снимка: «Повтор» (692..731) — 665..760, выбор ответственного (787..827) — 760..842.
     */
    @Test
    fun `Tab в узком окне задачи идёт через ответственного к тегам и обратно`() {
        Editor(620, 1100, timed(), "3").use { e ->
            val s = e.scene
            fun tagsFocused() = s.tagsFocused(e.colors.primary, yFrom = 840, yTo = 930)
            val walk = TabWalk(s) { e.focus }
            // От названия до тегов семнадцать Tab; шестнадцатая остановка — выбор ответственного.
            var steps = 0
            while (!tagsFocused() && steps < 30) {
                walk.tab(FocusDirection.Next)
                steps++
            }
            assertEquals("от названия до поля тегов должно быть семнадцать Tab (шестнадцатая остановка — ответственный)", 17, steps)
            run {
                walk.tab(FocusDirection.Previous)
                assertFalse("Shift+Tab 1: теги не отпустили фокус", tagsFocused())
                assertTrue("Shift+Tab 1: выбор ответственного не получил фокус", changedIn(walk.before, walk.after, 760, 842) > 0)
                assertEquals("Shift+Tab 1: из тегов фокус ушёл напрямик в «Повтор»", 0, changedIn(walk.before, walk.after, 665, 760))
            }
            run {
                walk.tab(FocusDirection.Previous)
                assertTrue("Shift+Tab 2: из ответственного фокус не пришёл в «Повтор»", changedIn(walk.before, walk.after, 665, 760) > 0)
            }
        }
    }

    // ---------- Настройки по разделам ----------

    /** Раздел настроек: 10 dp над заголовком, 14 от заголовка до блока; с шагом панели (14) от блока одного раздела до заголовка следующего — 26 dp. */
    @Test
    fun `раздел настроек — 10 над заголовком, 14 внутри, 26 между разделами`() {
        val scene = Scene(400, 300, 1f) {
            PinTheme(dark = false) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingsSection("Первый") { Box(Modifier.size(100.dp, 20.dp).background(Color.Red)) }
                    SettingsSection("Второй") { Box(Modifier.size(100.dp, 20.dp).background(Color.Blue)) }
                }
            }
        }
        scene.use { s ->
            val first = requireNotNull(s.ink(Color.Red)) { "нет блока первого раздела" }
            val second = requireNotNull(s.ink(Color.Blue)) { "нет блока второго раздела" }
            // Заголовок (titleMedium, строка 24) стоит в 10 от верха раздела, блок — в 14 под ним.
            assertEquals("блок первого раздела", 24 + 10 + 24 + 14, first.top)
            assertEquals("блок второго раздела: 2 под первым, 14 шага панели, 10 над заголовком, заголовок, 14", first.bottom + 2 + 14 + 10 + 24 + 14, second.top)
        }
    }

    private fun copy(image: BufferedImage): BufferedImage {
        val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        val g = copy.createGraphics()
        g.drawImage(image, 0, 0, null)
        g.dispose()
        return copy
    }
}
