package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Английский интерфейс: «История повторов» — итог над списком и строка повтора. Русские строки проверяет `HistoryTest`. */
class HistoryEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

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
    fun `итог над списком`() {
        val h = History.build(
            listOf(
                ev("ROLLED", 1002, 1002, rollovers = 1),
                ev("MISSED", 1004),
                ev("DONE", 1005, 1003, onTime = false, rollovers = 1, items = 3 to 5),
                ev("DONE", 1006, 1006, items = 5 to 5),
                ev("DONE", 1001),
            ),
        )
        assertEquals("done 3 times · missed 1 · items 8 of 10", History.summary(h))

        val failed = History.build(listOf(ev("DONE", 1006, 1006), ev("FAILED", 1005, 1005, rollovers = 2), ev("MISSED", 1004)))
        assertEquals("done 1 time · missed 1 · failed 1", History.summary(failed))
        assertEquals("done 0 times", History.summary(History.build(listOf(ev("ROLLED", 1000, 1000, rollovers = 1)))))
        assertEnglish(listOf(History.summary(h), History.summary(failed)))
    }

    @Test
    fun `строки повтора`() {
        val d = LocalDate.of(2026, 11, 28).toEpochDay()
        fun single(e: StatEvent) = History.build(listOf(e)).occurrences.single()
        val all = listOf(
            History.describe(single(ev("DONE", d + 1, d, onTime = false, rollovers = 2, items = 3 to 5)), today),
            History.describe(single(ev("MISSED", d + 1)), today),
            History.describe(single(ev("DONE", d, d)), today),
            History.describe(single(ev("DONE", d, d, items = 1 to 1)), today),
            History.describe(single(ev("DONE", d, d, items = 0 to 4)), today),
            History.describe(single(ev("FAILED", d)), today),
        )
        assertEnglish(all)
        assertEquals(
            listOf(
                "November 28 · done · 3 of 5 items · carried over 2 times · late",
                "November 29 · missed",
                "November 28 · done",
                "November 28 · done · 1 of 1 item",
                "November 28 · done · 0 of 4 items",
                "November 28 · failed",
            ),
            all,
        )
    }
}
