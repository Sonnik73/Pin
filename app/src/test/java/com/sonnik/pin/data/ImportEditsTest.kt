package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.ImportReport
import com.sonnik.pin.engine.ImportSource
import com.sonnik.pin.engine.ImportedMoment
import com.sonnik.pin.engine.ImportedTask
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Правило импорта из других планировщиков (ImportEdits) — один тест на телефон и Windows (desktop берёт этот файл как есть).
class ImportEditsTest {
    /** Вторник, 15 декабря 2026, 10:00 по Москве. */
    private val zone: ZoneId = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 12, 15).toEpochDay()
    private val now = Instant.parse("2026-12-15T07:00:00Z").toEpochMilli()

    private fun day(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).toEpochDay()

    private fun at(text: String): Long = Instant.parse(text).toEpochMilli()

    /** Новые id по очереди: «a», «b»… — видно, кто кем стал. */
    private fun ids(vararg values: String): () -> String {
        val queue = ArrayDeque(values.toList())
        return { queue.removeFirst() }
    }

    private fun list(id: String, name: String, deleted: Boolean = false) =
        ListEntity(id, name, ListColor.BLUE.name, createdAt = now, updatedAt = now, deleted = deleted)

    private fun report(vararg tasks: ImportedTask, source: ImportSource = ImportSource.TICKTICK, moments: List<ImportedMoment> = emptyList()) =
        ImportReport(source, tasks.toList(), moments, emptyList())

    @Test
    fun `списки заводятся по имени без регистра и переиспользуются, удалённый список не оживает`() {
        val (c, totals) = ImportEdits.apply(
            report(
                ImportedTask("A", listName = "Дом"), ImportedTask("B", listName = "работа"), ImportedTask("C", listName = " дом "),
                ImportedTask("D", listName = "Удалённый"), ImportedTask("E"),
            ),
            lists = listOf(list("l1", "Работа"), list("l2", "Удалённый", deleted = true)),
            today = today, now = now, zone = zone, newId = ids("n1", "t1", "t2", "t3", "n2", "t4", "t5"),
        )
        assertEquals(ImportTotals(tasks = 5, lists = 2), totals)
        assertEquals(listOf("n1", "n2"), c.lists.keys.toList())
        val home = c.lists.getValue("n1")
        assertEquals("Дом", home.name)
        assertFalse(home.deleted)
        assertEquals("новые списки — в конце порядка существующих", 1, home.sortOrder)
        assertEquals(now, home.createdAt)
        assertEquals("Удалённый", c.lists.getValue("n2").name)
        assertEquals(2, c.lists.getValue("n2").sortOrder)
        assertEquals("n1", c.entries.getValue("t1").listId)
        assertEquals("l1", c.entries.getValue("t2").listId)
        assertEquals("тот же список по имени без регистра и лишних пробелов", "n1", c.entries.getValue("t3").listId)
        assertEquals("список, который удалили, заведётся заново, а не воскресит удалённый", "n2", c.entries.getValue("t4").listId)
        assertNull(c.entries.getValue("t5").listId)
        assertEquals("Задач: 5 · Списков: 2", totals.summary())
    }

    @Test
    fun `задача создаётся как из редактора — день, время, важность, теги, список и ключ источника в чужих полях`() {
        val created = at("2026-12-01T07:00:00Z")
        val (c, totals) = ImportEdits.apply(
            report(
                ImportedTask(
                    "  Сдать отчёт  ", body = "Описание", dueDay = day(2026, 12, 20), timeMinutes = 9 * 60, priority = Priority.HIGH.level,
                    tags = listOf("Работа", "#срочно", "работа"), listName = "Работа", createdAt = created, sourceId = "t1",
                ),
                ImportedTask("Без даты", body = "Заметка", sourceId = "t2"),
                ImportedTask("Создана в будущем", sourceId = "t3", createdAt = now + 60_000),
            ),
            lists = listOf(list("l1", "Работа")), today = today, now = now, zone = zone, newId = ids("e1", "e2", "e3"),
        )
        val e = c.entries.getValue("e1")
        assertEquals(EntryType.ONE_TIME.name, e.type)
        assertEquals(TaskStatus.OPEN.name, e.status)
        assertEquals("Сдать отчёт", e.title)
        assertEquals("Описание", e.body)
        assertEquals(day(2026, 12, 20), e.dueDay)
        assertEquals(e.dueDay, e.originalDay)
        assertEquals(9 * 60, e.timeMinutes)
        assertEquals(Priority.HIGH.level, e.priority)
        assertEquals("теги — как их хранит Pin: без решётки, в нижнем регистре, без повторов", "работа,срочно", e.tags)
        assertEquals("l1", e.listId)
        assertEquals("время создания — из файла", created, e.createdAt)
        assertEquals("время правки — момент импорта", now, e.updatedAt)
        assertNull(e.repeatRule)
        assertNull(e.completedAt)
        assertEquals("ticktick:t1", ImportEdits.sourceKeyOf(e.extra))
        assertEquals(mapOf("ticktick:t1" to "e1", "ticktick:t2" to "e2", "ticktick:t3" to "e3"), ImportEdits.sourceKeys(c.entries.values))

        val free = c.entries.getValue("e2")
        assertNull(free.dueDay)
        assertNull(free.originalDay)
        assertNull(free.timeMinutes)
        assertNull(free.listId)
        assertEquals("время создания из будущего не пишется", now, c.entries.getValue("e3").createdAt)
        assertEquals(ImportTotals(tasks = 3), totals)
        assertEquals("Задач: 3", totals.summary())
    }

    @Test
    fun `выполненная — DONE со временем, днём и событием журнала, как отметка`() {
        // 18:30 по Москве 14 декабря.
        val doneAt = at("2026-12-14T15:30:00Z")
        val (c, _) = ImportEdits.apply(
            report(
                ImportedTask("Вовремя", body = "- [x] первый\n- [ ] второй", dueDay = day(2026, 12, 14), done = true, completedAt = doneAt, sourceId = "a"),
                ImportedTask("Поздно", dueDay = day(2026, 12, 10), done = true, completedAt = doneAt, sourceId = "b"),
                ImportedTask("Без времени выполнения", dueDay = day(2026, 12, 9), done = true, sourceId = "c"),
                ImportedTask("Из будущего", dueDay = day(2026, 12, 14), done = true, completedAt = now + 86_400_000, sourceId = "d"),
            ),
            lists = emptyList(), today = today, now = now, zone = zone, newId = ids("a", "b", "c", "d"),
        )
        val onTime = c.entries.getValue("a")
        assertEquals(TaskStatus.DONE.name, onTime.status)
        assertEquals(doneAt, onTime.completedAt)
        assertEquals("день выполнения — по поясу устройства", day(2026, 12, 14), onTime.completedDay)
        val event = c.added.single { it.entryId == "a" }
        assertEquals(JournalEvent.DONE, event.event)
        assertEquals(day(2026, 12, 14), event.day)
        assertEquals(doneAt, event.at)
        assertEquals(EntryType.ONE_TIME.name, event.kind)
        assertEquals(Priority.NORMAL.level, event.priority)
        assertEquals(0, event.rollovers)
        assertTrue(event.onTime)
        assertEquals(onTime.originalDay, event.occurrenceDay)
        assertEquals("пункты списка на момент выполнения — как у отметки", 1, event.itemsDone)
        assertEquals(2, event.itemsTotal)
        assertFalse("выполнена позже своего дня", c.added.single { it.entryId == "b" }.onTime)
        assertEquals("времени выполнения нет — закрывается в свой день", day(2026, 12, 9), c.entries.getValue("c").completedDay)
        assertEquals(now, c.entries.getValue("c").completedAt)
        assertEquals("время из будущего не пишется", now, c.entries.getValue("d").completedAt)
        assertEquals("а день берётся как у задачи без времени выполнения — её собственный", day(2026, 12, 14), c.entries.getValue("d").completedDay)
        assertEquals(4, c.added.size)
    }

    @Test
    fun `повторяющаяся — с якорем не раньше сегодня и всегда открыта, даже если в файле выполнена`() {
        val (c, _) = ImportEdits.apply(
            report(
                ImportedTask("Прошлая пятница", dueDay = day(2026, 11, 20), repeat = RepeatRule.Weekly(setOf(DayOfWeek.FRIDAY)), done = true, completedAt = now),
                ImportedTask("Будущая", dueDay = day(2027, 1, 5), repeat = RepeatRule.Daily),
            ),
            lists = emptyList(), today = today, now = now, zone = zone, newId = ids("a", "b"),
        )
        val past = c.entries.getValue("a")
        assertEquals(EntryType.RECURRING.name, past.type)
        assertEquals(TaskStatus.OPEN.name, past.status)
        assertEquals("weekly fri", past.repeatRule)
        assertEquals("ряд начинается сегодня", today, past.repeatAnchor)
        assertEquals("первый повтор — ближайшая пятница", day(2026, 12, 18), past.dueDay)
        assertEquals(past.dueDay, past.originalDay)
        assertNull(past.completedAt)
        assertNull(past.completedDay)
        assertTrue("выполненный повтор не переносится и в журнал не пишется", c.added.isEmpty())
        val future = c.entries.getValue("b")
        assertEquals(day(2027, 1, 5), future.repeatAnchor)
        assertEquals(day(2027, 1, 5), future.dueDay)
    }

    @Test
    fun `ежегодное событие — важная дата с напоминанием раз в год и своим ключом источника`() {
        val (c, totals) = ImportEdits.apply(
            report(source = ImportSource.ICS, moments = listOf(ImportedMoment("День рождения", day(1990, 1, 4), body = "примечание", sourceId = "uid-1", tags = listOf("Семья")))),
            lists = emptyList(), today = today, now = now, zone = zone, newId = ids("m1"),
        )
        val m = c.entries.getValue("m1")
        assertEquals(EntryType.MOMENT.name, m.type)
        assertEquals("День рождения", m.title)
        assertEquals("примечание", m.body)
        assertEquals(day(1990, 1, 4), m.momentDay)
        assertNull(m.momentEnd)
        assertEquals("year", m.momentRemind)
        assertEquals("семья", m.tags)
        assertNull("важная дата — не задача: у неё нет дня задачи", m.dueDay)
        assertEquals(now, m.createdAt)
        assertEquals("ics:uid-1", ImportEdits.sourceKeyOf(m.extra))
        assertEquals(ImportTotals(moments = 1), totals)
        assertEquals("Задач: 0 · Важных дат: 1", totals.summary())
    }

    @Test
    fun `повторный импорт того же файла не заводит двойников и не трогает записи пользователя`() {
        val d = day(2026, 12, 20)
        val tasks = arrayOf(
            ImportedTask("A", sourceId = "a"), ImportedTask("B", sourceId = "b"),
            ImportedTask("Однофамилец", dueDay = d), ImportedTask("Однофамилец", dueDay = d), ImportedTask("Однофамилец", dueDay = d + 1),
            ImportedTask("Тот же id второй раз", sourceId = "a"),
        )
        val file = report(*tasks, source = ImportSource.TODOIST)
        // У Todoist id нет: ключ — «источник + название + день». Однофамильцы в один день — разные задачи, ключи различаются номером.
        assertEquals(listOf("todoist:a", "todoist:b", "todoist:однофамилец|$d", "todoist:однофамилец|$d#2", "todoist:однофамилец|${d + 1}", "todoist:a"), file.taskKeys)
        val (first, firstTotals) = ImportEdits.apply(file, emptyList(), today, now, zone, ids("1", "2", "3", "4", "5"))
        assertEquals(listOf("1", "2", "3", "4", "5"), first.entries.keys.toList())
        assertEquals(ImportTotals(tasks = 5, already = 1), firstTotals)
        assertEquals("todoist:однофамилец|$d#2", ImportEdits.sourceKeyOf(first.entries.getValue("4").extra))

        // Пользователь поправил одну запись и удалил другую — повторный импорт файла не создаёт и не перезаписывает ничего.
        val stored = first.entries.values.map { if (it.id == "1") it.copy(title = "Правка пользователя") else it } + listOf(first.entries.getValue("5").copy(deleted = true))
        val (second, secondTotals) = ImportEdits.apply(file, emptyList(), today, now, zone, newId = { error("ничего не должно создаваться") }, existing = ImportEdits.sourceKeys(stored))
        assertTrue(second.isEmpty)
        assertEquals(ImportTotals(already = 6), secondTotals)
        assertEquals("Задач: 0 · Уже было: 6", secondTotals.summary())
        assertNull("запись не из импорта ключа не имеет", ImportEdits.sourceKeyOf(first.entries.getValue("2").copy(extra = null).extra))
        assertNull(ImportEdits.sourceKeyOf("{\"other\":\"x\"}"))
    }

    @Test
    fun `закрытые не переносятся, когда выполненные не нужны`() {
        val file = report(
            ImportedTask("Открытая", sourceId = "a"),
            ImportedTask("Выполненная", dueDay = day(2026, 12, 14), done = true, completedAt = now, sourceId = "b"),
            ImportedTask("Отменённая", dueDay = day(2026, 12, 14), abandoned = true, completedAt = now, sourceId = "c"),
            ImportedTask("Повторяющаяся из файла выполнена", dueDay = day(2026, 12, 14), repeat = RepeatRule.Daily, done = true, sourceId = "d"),
        )
        val (c, totals) = ImportEdits.apply(file, emptyList(), today, now, zone, ids("a", "d"), includeDone = false)
        assertEquals(listOf("a", "d"), c.entries.keys.toList())
        assertEquals("повторяющаяся — не закрытая: у Pin она всегда открыта", EntryType.RECURRING.name, c.entries.getValue("d").type)
        assertEquals(ImportTotals(tasks = 2, closedSkipped = 2), totals)
        assertTrue(c.added.isEmpty())
        assertEquals("Задач: 2 · Закрытые не перенесены: 2", totals.summary())
    }

    @Test
    fun `отменённая — «Не получилось» на день закрытия со своим событием журнала`() {
        // 20:00 по Москве 20 января.
        val closedAt = at("2026-01-20T17:00:00Z")
        val (c, _) = ImportEdits.apply(
            report(
                ImportedTask("Отменена", dueDay = day(2026, 1, 20), abandoned = true, completedAt = closedAt, sourceId = "a"),
                ImportedTask("Отменена на будущем дне", dueDay = day(2027, 1, 20), abandoned = true, sourceId = "b"),
                ImportedTask("Отменена без даты и времени", abandoned = true, sourceId = "c"),
            ),
            lists = emptyList(), today = today, now = now, zone = zone, newId = ids("a", "b", "c"),
        )
        val a = c.entries.getValue("a")
        assertEquals(TaskStatus.FAILED.name, a.status)
        assertNull("у «Не получилось» времени выполнения нет", a.completedAt)
        assertNull(a.completedDay)
        val event = c.added.single { it.entryId == "a" }
        assertEquals(JournalEvent.FAILED, event.event)
        assertEquals(day(2026, 1, 20), event.day)
        assertEquals(closedAt, event.at)
        assertEquals(day(2026, 1, 20), event.occurrenceDay)
        assertFalse(event.onTime)
        assertEquals("задачу на будущем дне так не закрыть — не позже сегодня", today, c.added.single { it.entryId == "b" }.day)
        assertEquals(today, c.added.single { it.entryId == "c" }.day)
        assertEquals(3, c.added.size)
    }
}
