package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.Stats
import com.sonnik.pin.engine.TaskStatus
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

// Запись на сегодня одним расчётом — один тест на телефон и Windows (desktop берёт этот файл как есть).
class SettleTest {
    /** Среда, 9 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 9).toEpochDay()
    private val t0 = 1_780_000_000_000L

    @Test fun personLinksKeepActiveRepeats() {
        val repeat = task("repeat", "Обход", day = today - 1, rule = RepeatRule.Daily).copy(status = "DONE")
        val entries = listOf(repeat, task("done", "Обед").copy(status = "DONE"),
            task("missed", "Звонок").copy(status = "MISSED"), task("failed", "Ремонт").copy(status = "FAILED"),
            task("open", "Заказ"), task("plan", "План", type = EntryType.PLAN).copy(status = "DONE"))
        val docs = Documents(entries, emptyList(), emptyList(), today = today)
        assertEquals(listOf("done", "missed", "failed"), docs.all.filter { it.closedTask }.map { it.id })
    }

    private fun task(
        id: String, title: String, body: String = "", day: Long = today, rule: RepeatRule? = null, type: EntryType? = null,
    ): EntryEntity {
        val created = TaskEdits.create(TaskDraft(title, body, day, null, Priority.NORMAL, repeat = rule), t0, id).entries.getValue(id)
        // С повтором задача создаётся периодической; другой тип (день рождения) ставят явно.
        return if (type == null) created else created.copy(type = type.name)
    }

    @Test fun stuckTasksOnlyIncludeVisibleDebts() {
        val active = task("live", "Дело").copy(rollovers = 2)
        val entries = listOf(
            active, active.copy(id = "paused", disabled = true, rollovers = 8),
            active.copy(id = "deleted", deleted = true), active.copy(id = "future", dueDay = today + 1),
        )
        val board = todayBoard(entries, entries.associateBy { it.id }, today)
        assertEquals(listOf("live"), Stats.stuck(board).map { it.id })
        assertEquals(1, board.openCount)
    }

    @Test fun completedOccurrenceIsShownOnce() {
        val done = task("r", "Чтение", rule = RepeatRule.Daily).copy(status = "DONE", completedDay = today)
        val next = done.copy(status = "OPEN", dueDay = today + 1)
        for (entry in listOf(done, next)) {
            val board = todayBoard(listOf(entry), mapOf(entry.id to entry), today)
            assertEquals(listOf("r"), board.done.map { it.id })
            assertEquals(if (entry == next) 1 else 0, board.upcoming.size)
        }
    }

    @Test
    fun `запись на сегодня — тот же расчёт, что ночной перенос, только без журнала и правки времени`() {
        val overdue = task("1", "Зависло", day = today - 3)
        val monday = task("2", "Понедельничная", day = today - 8, rule = RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)))
        val daily = task("3", "Ежедневная", "- [x] первый\n- [ ] второй", day = today - 2, rule = RepeatRule.Daily)
        val stuck = task("4", "Застрявшая", day = today - 40, rule = RepeatRule.Daily).copy(status = TaskStatus.DONE.name)
        val future = task("5", "Завтра", day = today + 1)
        val birthday = task("6", "День рождения", day = today - 10, rule = RepeatRule.Yearly(3, 4), type = EntryType.BIRTHDAY)
        val plan = task("7", "План", day = today - 1, type = EntryType.PLAN)

        for (e in listOf(overdue, monday, daily, stuck, future, birthday, plan)) {
            val settled = e.settledToday(today)
            // Снимок — ровно тот, что даёт правило переноса из ожившей записи: «Сегодня», карточка и правка считают одинаково.
            val revived = e.revived(today)
            val snapshot = revived.toSnapshot()
            if (snapshot == null) assertEquals(revived, settled) else assertEquals(Rollover.apply(snapshot, today, revived.schedule)?.task ?: snapshot, settled.toSnapshot())
            // Расчёт, а не правка: время изменения на месте.
            assertEquals(e.updatedAt, settled.updatedAt)
        }

        // Разовая с прошлых дней — на сегодня со счётчиком ночей.
        assertEquals(today, overdue.settledToday(today).dueDay)
        assertEquals(3, overdue.settledToday(today).rollovers)
        // Периодическая — на последний повтор, который не закрылся следующим (понедельник 7-го), с числом ночей после него.
        assertEquals(today, monday.settledToday(today).dueDay)
        assertEquals(today - 2, monday.settledToday(today).originalDay)
        assertEquals(2, monday.settledToday(today).rollovers)
        // Повторы прошли — задача на сегодняшнем повторе с чистым списком.
        assertEquals(today, daily.settledToday(today).dueDay)
        assertEquals(today, daily.settledToday(today).originalDay)
        assertEquals(0, daily.settledToday(today).rollovers)
        assertEquals(Markdown.resetChecklist(daily.body), daily.settledToday(today).body)
        // Застрявшая «выполненной» — открыта на сегодняшний повтор.
        assertEquals(TaskStatus.OPEN, stuck.settledToday(today).entryStatus)
        assertEquals(today, stuck.settledToday(today).dueDay)
        // Будущая и план — как были; праздник без переноса встаёт на свой следующий день (4 марта 2027).
        assertEquals(future, future.settledToday(today))
        assertEquals(plan, plan.settledToday(today))
        assertEquals(LocalDate.of(2027, 3, 4).toEpochDay(), birthday.settledToday(today).dueDay)
    }

    @Test
    fun `галочки, унесённые на новый повтор прежними версиями, сняты — и вспомнены в выполненном описании`() {
        val legacy = task("1", "Ежедневная", "- [x] первый\n- [ ] второй", day = today, rule = RepeatRule.Daily)
            .copy(completedAt = t0, updatedAt = t0)

        val settled = legacy.settledToday(today)

        assertEquals(Markdown.resetChecklist(legacy.body), settled.body)
        assertEquals(legacy.body, settled.completedBody)
        // А запись, которую правили после отметки, не трогают: отмеченное в этот раз и есть её текущий список.
        assertEquals(legacy.copy(updatedAt = t0 + 1), legacy.copy(updatedAt = t0 + 1).settledToday(today))
    }
}
