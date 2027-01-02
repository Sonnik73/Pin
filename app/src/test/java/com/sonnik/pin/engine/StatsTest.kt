package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class StatsTest {
    private val today = 1000L

    private fun ev(id: String, event: String, day: Long, onTime: Boolean = true, priority: Int = 1, rollovers: Int = 0, kind: EntryType = EntryType.ONE_TIME) =
        StatEvent(id, event, day, kind, priority, rollovers, onTime)

    private val events = listOf(
        // День 995: одна сделана вовремя, одна перенесена.
        ev("a", "DONE", 995),
        ev("b", "ROLLED", 995, rollovers = 1),
        // День 996: перенесённая сделана с опозданием, важная — вовремя.
        ev("b", "DONE", 996, onTime = false, rollovers = 1),
        ev("c", "DONE", 996, priority = 2),
        // День 997: ежедневная пропущена (без ночей переноса).
        ev("d", "MISSED", 997, kind = EntryType.RECURRING),
        // День 998, 999: всё сделано.
        ev("d", "DONE", 998, kind = EntryType.RECURRING),
        ev("d", "DONE", 999, kind = EntryType.RECURRING),
        // Праздники в статистику не попадают.
        ev("h", "MISSED", 999, kind = EntryType.HOLIDAY),
    )

    @Test
    fun `цифры по дням`() {
        val days = Stats.days(events, 995, 1000, openByDay = mapOf(1000L to 2))
        assertEquals(listOf(2, 2, 1, 1, 1, 2), days.map { it.planned })
        assertEquals(listOf(1, 2, 0, 1, 1, 0), days.map { it.done })
        assertEquals(listOf(1, 1, 0, 1, 1, 0), days.map { it.doneOnTime })
        assertEquals(listOf(1, 0, 0, 0, 0, 0), days.map { it.rolledOver })
        assertEquals(listOf(0, 0, 1, 0, 0, 0), days.map { it.missed })
        assertEquals(listOf(1, 0, 1, 0, 0, 0), days.map { it.debts })
        assertEquals(1, days[1].importantDone)
    }

    @Test
    fun `серии без долгов`() {
        // Долги в 995 и 997; без долгов 996, 998, 999 → текущая 2, лучшая 2.
        assertEquals(2 to 2, Stats.streaks(events, today))
        assertEquals(0 to 0, Stats.streaks(emptyList(), today))
        assertEquals(0 to 1, Stats.streaks(events, 998))
    }

    @Test
    fun `сводка, типы и теги`() {
        val tags = mapOf("a" to listOf("дом"), "c" to listOf("работа", "дом"))
        val s = Stats.summary(events, 995, 999, today, { tags[it].orEmpty() })
        assertEquals(5, s.done)
        assertEquals(7, s.planned)
        assertEquals(4, s.onTime)
        assertEquals(1, s.rolledOver)
        assertEquals(1, s.missed)
        assertEquals(listOf(EntryType.ONE_TIME to 3, EntryType.RECURRING to 2), s.byKind)
        assertEquals(listOf("" to 3, "дом" to 2, "работа" to 1), s.byTag)
        assertEquals(0.8, s.onTimeShare!!, 1e-9)
    }

    @Test
    fun `подпункты — сумма по выполненным задачам со списком`() {
        val withItems = events + listOf(
            ev("x", "DONE", 996).copy(itemsDone = 3, itemsTotal = 5),
            ev("y", "DONE", 997).copy(itemsDone = 1, itemsTotal = 2),
            ev("z", "ROLLED", 997).copy(itemsDone = 9, itemsTotal = 9),
        )
        assertEquals(4, Stats.summary(withItems, 995, 999, today, { emptyList() }).itemsDone)
        assertEquals(0, Stats.summary(events, 995, 999, today, { emptyList() }).itemsDone)
    }

    @Test
    fun `не получилось — считается пропуском, у закрытой разовой и у закрытого повтора`() {
        val withFailed = listOf(
            // День 998: разовая закрыта «не получилось» в свой день — пропуск и долг.
            ev("x", "FAILED", 998),
            // День 999: разовая висела две ночи (они уже посчитаны переносами) и закрыта — пропуск, но не долг этого дня.
            ev("y", "FAILED", 999, rollovers = 2),
            // День 1000: повтор периодической не получился в свой день — пропуск и долг.
            ev("e", "FAILED", 1000, kind = EntryType.RECURRING),
        )
        val days = Stats.days(withFailed, 998, 1000)
        assertEquals(listOf(0, 0, 0), days.map { it.done })
        assertEquals(listOf(0, 0, 0), days.map { it.rolledOver })
        assertEquals(listOf(1, 1, 1), days.map { it.missed })
        assertEquals(listOf(1, 0, 1), days.map { it.missedSameDay })
        assertEquals(listOf(1, 0, 1), days.map { it.debts })
        assertEquals(listOf(1, 0, 1), days.map { it.planned })
        assertEquals(3, Stats.summary(withFailed, 998, 1000, today, { emptyList() }).failed)
        assertEquals(0, Stats.summary(events, 995, 999, today, { emptyList() }).failed)
        // Дни 998 и 1000 — с долгом: серия между ними всего один день.
        assertEquals(0 to 1, Stats.streaks(withFailed, today + 1))
    }

    @Test
    fun `группы для графика`() {
        val jan31 = java.time.LocalDate.of(2026, 1, 31).toEpochDay()
        val days = Stats.days(listOf(ev("x", "DONE", jan31), ev("y", "ROLLED", jan31 + 1)), jan31, jan31 + 1)
        val months = Stats.buckets(days, byMonth = true)
        assertEquals(listOf("янв", "фев"), months.map { it.label })
        assertEquals(listOf(1, 0), months.map { it.done })
        assertEquals(listOf(0, 1), months.map { it.debts })
        assertEquals(listOf("31", "1"), Stats.buckets(days, byMonth = false).map { it.label })
    }

    @Test fun chartAndSummaryCountTheSameTasks() {
        val journal = events + listOf(ev("a", "FAILED", 999), ev("b", "FAILED", 999, rollovers = 1),
            ev("c", "FOCUS", 999), ev("x", "-DONE", 999))
        val summary = Stats.summary(journal, 995, today, today, { listOf("дом", "дом") })
        assertEquals(journal.count(Stats::inPlan), summary.planned)
        assertEquals(listOf("дом" to summary.done), summary.byTag)
    }

    @Test fun focusAndRemovedEventsDoNotStartTaskStreaks() {
        val other = listOf(ev("timer", "FOCUS", 901), ev("deleted", "-DONE", 902))
        assertEquals(0 to 0, Stats.streaks(other, today))
        assertEquals(2 to 2, Stats.streaks(other + events, today))
    }

    @Test fun dayCacheFollowsEditsUndoAndTags() {
        val history = Stats.History()
        fun verify(rows: List<StatEvent>, day: Long, open: Int, tag: String) {
            val tags = { id: String -> listOf(tag, id, tag) }
            for (extent in listOf(6L, 30L, 3651L, 1L)) {
                val expected = Stats.summary(rows, day - extent, day, day, tags, mapOf(day to open))
                assertEquals(expected, history.summary(rows, day - extent, day, day, tags, mapOf(day to open)))
            }
        }
        verify(events, today, 1, "дом")
        verify(events, today, 0, "новое")
        val past = events + ev("old", "FAILED", today - 800) + ev("a", "DONE", today - 2)
        verify(past, today, 4, "а")
        verify(past.dropLast(1) + past.last().copy(onTime = false, itemsDone = 2), today, 1, "а")
        verify(past, today + 1, 0, "б")
        verify(events, today, 0, "дом")
        verify(emptyList(), today, 0, "")
        val debts = listOf(ev("tomorrow", "ROLLED", today + 1), ev("old", "DONE", today - 10),
            ev("late", "FAILED", today - 5).copy(rollovers = 1), ev("due", "MISSED", today))
        verify(debts, today, 0, "")
        verify(debts, today + 1, 0, "")
        verify(debts, today + 2, 0, "")
    }
}
