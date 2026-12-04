package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private val today = LocalDate.of(2026, 11, 30).toEpochDay()

    private fun ev(
        event: String,
        day: Long,
        occurrenceDay: Long? = null,
        onTime: Boolean = true,
        rollovers: Int = 0,
        items: Pair<Int, Int>? = null,
    ) = StatEvent("r", event, day, EntryType.RECURRING, 1, rollovers, onTime, occurrenceDay, items?.first, items?.second)

    @Test
    fun `выполненные и пропущенные повторы — новые сверху, переносы не считаются`() {
        val h = History.build(
            listOf(
                ev("ROLLED", 1002, 1002, rollovers = 1),
                ev("MISSED", 1004),
                // Повтор 1003 выполнен 1005: с переносом и с опозданием.
                ev("DONE", 1005, 1003, onTime = false, rollovers = 1, items = 3 to 5),
                ev("DONE", 1006, 1006, items = 5 to 5),
                // Событие старой версии — без дня повтора: считаем днём повтора день выполнения.
                ev("DONE", 1001),
            ),
        )
        assertEquals(listOf(1006L, 1004L, 1003L, 1001L), h.occurrences.map { it.day })
        assertEquals(listOf(true, false, true, true), h.occurrences.map { it.done })
        assertEquals(listOf(1006L, null, 1005L, 1001L), h.occurrences.map { it.completedDay })
        assertEquals(3, h.done)
        assertEquals(1, h.missed)
        assertEquals(8, h.itemsDone)
        assertEquals(10, h.itemsTotal)
        assertEquals("выполнено 3 раза · пропущено 1 · пунктов 8 из 10", History.summary(h))
    }

    @Test
    fun `строки повтора`() {
        val d = LocalDate.of(2026, 11, 28).toEpochDay()
        fun single(e: StatEvent) = History.build(listOf(e)).occurrences.single()
        assertEquals(
            "28 ноября · выполнено · 3 из 5 пунктов · перенесено 2 раза · с опозданием",
            History.describe(single(ev("DONE", d + 1, d, onTime = false, rollovers = 2, items = 3 to 5)), today),
        )
        assertEquals("29 ноября · пропущено", History.describe(single(ev("MISSED", d + 1)), today))
        assertEquals("28 ноября · выполнено", History.describe(single(ev("DONE", d, d)), today))
        assertEquals("28 ноября · выполнено · 1 из 1 пункта", History.describe(single(ev("DONE", d, d, items = 1 to 1)), today))
        assertEquals("28 ноября · выполнено · 0 из 4 пунктов", History.describe(single(ev("DONE", d, d, items = 0 to 4)), today))
    }

    @Test
    fun `выполнение и пропуск одного дня — считается выполненным`() {
        val h = History.build(listOf(ev("MISSED", 1000), ev("DONE", 1001, 1000, items = 2 to 2)))
        assertEquals(1, h.occurrences.size)
        assertEquals(1, h.done)
        assertEquals(0, h.missed)
    }

    @Test
    fun `не получилось — третий исход повтора, не пропуск`() {
        val h = History.build(
            listOf(
                ev("DONE", 1006, 1006),
                // Повтор 1005 висел две ночи, потом закрыт кнопкой «Не получилось».
                ev("FAILED", 1005, 1005, rollovers = 2),
                ev("MISSED", 1004),
            ),
        )
        assertEquals(listOf(1006L, 1005L, 1004L), h.occurrences.map { it.day })
        assertEquals(listOf(false, true, false), h.occurrences.map { it.failed })
        assertEquals(1, h.done)
        assertEquals(1, h.failed)
        assertEquals(1, h.missed)
        assertEquals("выполнено 1 раз · пропущено 1 · не получилось 1", History.summary(h))
        val d = LocalDate.of(2026, 11, 29).toEpochDay()
        assertEquals("29 ноября · не получилось", History.describe(History.build(listOf(ev("FAILED", d))).occurrences.single(), today))
    }

    @Test
    fun `пустая история`() {
        val h = History.build(listOf(ev("ROLLED", 1000, 1000, rollovers = 1)))
        assertEquals(0, h.occurrences.size)
        assertEquals("выполнено 0 раз", History.summary(h))
    }
}
