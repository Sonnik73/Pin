package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusTest {
    @Test fun clockMovedBackwards() {
        assertEquals(0, Focus.finish(Focus.start(120_000L, null), 0L).workedMinutes)
    }

    @Test fun minutesIncludeBothEndsAndOnlyFocusEvents() {
        fun event(day: Long, name: String) = StatEvent("x", name, day, EntryType.ONE_TIME, 1, 10, true)
        val journal = (0L..8L).map { event(it, "FOCUS") } + event(5, "ROLLED")
        assertEquals(70, focusMinutes(journal, 1, 7))
        assertEquals(10, focusMinutes(journal, 7))
    }

    @Test
    fun `законченные перерывы сохраняют серию до смены дня`() {
        val noon = java.time.LocalDate.of(2026, 12, 24).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        var round = 0
        val breaks = List(4) {
            val work = Focus.start(noon, null, round)
            val pause = Focus.finish(work, work.endsAt).next!!
            round = Focus.nextRound(null, pause.round, pause.startedAt, pause.endsAt)
            pause.minutes
        }
        assertEquals(listOf(5, 5, 5, 15), breaks)
        assertEquals(0, Focus.nextRound(null, round, noon, noon + 86_400_000))
    }

    private val min = 60_000L

    @Test
    fun `работа — перерыв — стоп`() {
        val work = Focus.start(0, "t")
        assertEquals(25, work.minutes)
        val afterWork = Focus.finish(work, 25 * min)
        assertEquals(25, afterWork.workedMinutes)
        val brk = afterWork.next!!
        assertEquals(FocusPhase.BREAK, brk.phase)
        assertEquals(30 * min, brk.endsAt)
        assertEquals(1, brk.round)
        assertEquals("t", brk.taskId)
        val afterBreak = Focus.finish(brk, 30 * min)
        assertNull(afterBreak.next)
        assertEquals(0, afterBreak.workedMinutes)
    }

    @Test
    fun `каждый четвёртый — длинный перерыв`() {
        val step = Focus.finish(Focus.start(0, null, round = 3), 25 * min)
        assertEquals(FocusPhase.LONG_BREAK, step.next!!.phase)
        assertEquals(15, step.next!!.minutes)
    }

    @Test
    fun `досрочная остановка и формат`() {
        val step = Focus.finish(Focus.start(0, null), 12 * min + 30_000)
        assertNull(step.next)
        assertEquals(12, step.workedMinutes)
        // Будильник опоздал — минуты не больше длины отрезка.
        assertEquals(25, Focus.finish(Focus.start(0, null), 40 * min).workedMinutes)
        assertEquals("25:00", Focus.format(25 * min))
        assertEquals("00:01", Focus.format(1))
        assertEquals("04:59", Focus.format(4 * min + 59_000))
    }
}
