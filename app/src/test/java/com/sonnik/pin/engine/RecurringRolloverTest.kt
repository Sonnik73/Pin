package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringRolloverTest {
    // Понедельник 2 ноября 2026.
    private val monday = LocalDate.of(2026, 11, 2).toEpochDay()

    private fun task(occurrence: Long, current: Long = occurrence, rollovers: Int = 0) =
        TaskSnapshot("r", EntryType.RECURRING, TaskStatus.OPEN, occurrence, current, rollovers = rollovers)

    @Test
    fun `ежедневная — вчерашний повтор пропущен, сегодня новый`() {
        val schedule = Schedule(RepeatRule.Daily, monday)
        val result = Rollover.apply(task(monday), monday + 1, schedule)!!
        assertEquals(monday + 1, result.task.originalDay)
        assertEquals(monday + 1, result.task.currentDay)
        assertEquals(0, result.task.rollovers)
        assertTrue(result.events.isEmpty())
        assertEquals(listOf(MissedEvent("r", monday, monday + 1, 0)), result.missed)
    }

    @Test
    fun `еженедельная переносится до следующего повтора`() {
        val schedule = Schedule(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)), monday)
        val wednesday = Rollover.apply(task(monday), monday + 2, schedule)!!
        assertEquals(monday, wednesday.task.originalDay)
        assertEquals(monday + 2, wednesday.task.currentDay)
        assertEquals(2, wednesday.task.rollovers)
        assertTrue(wednesday.missed.isEmpty())

        // Наступил следующий понедельник: старый повтор пропущен, без дубля.
        val nextMonday = Rollover.apply(wednesday.task, monday + 7, schedule)!!
        assertEquals(monday + 7, nextMonday.task.originalDay)
        assertEquals(monday + 7, nextMonday.task.currentDay)
        assertEquals(0, nextMonday.task.rollovers)
        assertEquals(listOf(MissedEvent("r", monday, monday + 7, 6)), nextMonday.missed)
        assertEquals((monday + 2 until monday + 6).toList(), nextMonday.events.map { it.fromDay })
    }

    @Test
    fun `долгое отсутствие досчитывается так же, как по дням`() {
        val schedule = Schedule(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)), monday)
        val atOnce = Rollover.apply(task(monday), monday + 20, schedule)!!
        var t = task(monday)
        val missed = ArrayList<MissedEvent>()
        var events = 0
        for (day in monday + 1..monday + 20) {
            Rollover.apply(t, day, schedule)?.let {
                t = it.task
                missed += it.missed
                events += it.events.size
            }
        }
        assertEquals(atOnce.task, t)
        assertEquals(atOnce.missed, missed)
        assertEquals(atOnce.events.size, events)
        // Сегодня вс 22 ноября: пропущены пн 2, чт 5, пн 9, чт 12, пн 16; четверговый от 19-го ещё висит.
        assertEquals(5, atOnce.missed.size)
        assertEquals(monday + 17, atOnce.task.originalDay)
        assertEquals(3, atOnce.task.rollovers)
    }

    @Test
    fun `без правила периодическая переносится как разовая`() {
        // Правило не разбирается (опечатка, файл другой версии). Без переноса такая задача навсегда оставалась
        // на прошедшем дне: её не переносило и не закрывало. Считать повторы не по чему — переносится как разовая.
        val r = Rollover.apply(task(monday), monday + 3, null)!!
        assertEquals(monday + 3, r.task.currentDay)
        assertEquals(monday, r.task.originalDay)
        assertEquals(3, r.task.rollovers)
        assertTrue(r.missed.isEmpty())
        assertEquals(listOf(monday, monday + 1, monday + 2), r.events.map { it.fromDay })
        // В свой день не трогается.
        assertNull(Rollover.apply(task(monday), monday, null))
    }

    @Test
    fun `после долгого отсутствия задача — как по дням, события и пропуски — только за последний месяц`() {
        val today = monday + 400
        val daily = Schedule(RepeatRule.Daily, monday)
        val atOnce = Rollover.apply(task(monday), today, daily)!!
        var t = task(monday)
        var missed = 0
        for (day in monday + 1..today) Rollover.apply(t, day, daily)?.let { t = it.task; missed += it.missed.size }
        // Задача та же, что и по дням; из 400 пропусков в журнале — последние 31 (закрытые не раньше чем 31 день назад).
        assertEquals(t, atOnce.task)
        assertEquals(today, atOnce.task.originalDay)
        assertEquals(400, missed)
        assertEquals(31, atOnce.missed.size)
        assertEquals(today - 31, atOnce.missed.first().occurrenceDay)
        assertEquals(today - 1, atOnce.missed.last().occurrenceDay)
        assertTrue(atOnce.events.isEmpty())

        val weekly = Schedule(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)), monday)
        val w = Rollover.apply(task(monday), today, weekly)!!
        var wt = task(monday)
        var events = 0
        for (day in monday + 1..today) Rollover.apply(wt, day, weekly)?.let { wt = it.task; events += it.events.size }
        assertEquals(wt, w.task)
        // По дням накопилось 57 полных недель по 6 ночей и ещё одна (сегодня вторник); за раз — только ночи последнего месяца.
        assertEquals(343, events)
        assertEquals(26, w.events.size)
        assertEquals(
            (listOf(monday + 369, monday + 399) + (monday + 371..monday + 397).filter { (it - monday - 371) % 7L != 6L }).sorted(),
            w.events.map { it.fromDay },
        )
        assertEquals(5, w.missed.size)
        assertTrue(w.missed.all { it.closedOn > today - Rollover.MAX_BACKFILL_NIGHTS })
        assertEquals(monday + 364, w.missed.first().occurrenceDay)
        assertEquals(1, w.task.rollovers)
    }

    @Test
    fun `праздник за два года отсутствия — горсть пропусков, а не все`() {
        val day = LocalDate.of(2025, 11, 29).toEpochDay()
        val schedule = Schedule(RepeatRule.Yearly(11, 29), day, rollsOver = false)
        val today = LocalDate.of(2027, 12, 10).toEpochDay()
        val r = Rollover.apply(task(day), today, schedule)!!
        assertEquals(LocalDate.of(2028, 11, 29).toEpochDay(), r.task.originalDay)
        // Закрытый в ноябре 2027 пропуск — в журнале, годом раньше — нет.
        assertEquals(listOf(MissedEvent("r", LocalDate.of(2027, 11, 29).toEpochDay(), LocalDate.of(2027, 11, 30).toEpochDay(), 0)), r.missed)
        assertTrue(r.events.isEmpty())
    }

    @Test
    fun `следующий повтор после выполнения`() {
        val schedule = Schedule(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)), monday)
        // Понедельничный выполнен во вторник.
        val late = Rollover.nextOccurrence(task(monday, monday + 1, 1), monday + 1, schedule)
        assertEquals(monday + 7, late.originalDay)
        assertEquals(0, late.rollovers)
        // Выполнен заранее, в субботу до него.
        val early = Rollover.nextOccurrence(task(monday + 7), monday + 5, schedule)
        assertEquals(monday + 14, early.currentDay)
        // Ежедневная, выполнена в свой день.
        val daily = Rollover.nextOccurrence(task(monday), monday, Schedule(RepeatRule.Daily, monday))
        assertEquals(monday + 1, daily.currentDay)
    }

    @Test
    fun `пропуск повтора из разбора дня`() {
        val schedule = Schedule(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)), monday)
        // Понедельничный висит со среды; пропускаем — следующий четверг.
        val (next, missed) = Rollover.skipOccurrence(task(monday, monday + 2, 2), monday + 2, schedule)
        assertEquals(monday + 3, next.currentDay)
        assertEquals(0, next.rollovers)
        assertEquals(MissedEvent("r", monday, monday + 2, 2), missed)
        // Ежедневная, висящая с позавчера: следующий — не раньше сегодня.
        val daily = Schedule(RepeatRule.Daily, monday)
        assertEquals(monday + 5, Rollover.skipOccurrence(task(monday, monday + 5, 5), monday + 5, daily).first.currentDay)
    }
}
