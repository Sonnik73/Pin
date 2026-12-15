package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: важные даты — счётчик, пояснение без приставки, периоды, итог, напоминание, карточка.
 * После каждого теста язык возвращается русский. Русские строки проверяет `MomentsTest`.
 */
class MomentsEnglishTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day).toEpochDay()

    @Before
    fun english() = Strings.setLang(Lang.EN)

    @After
    fun russian() = Strings.setLang(Lang.RU)

    @Test
    fun `счётчик и пояснение без приставки и хвоста`() {
        val award = d(2026, 11, 10)
        assertEquals(Moments.Counter("Today", null), Moments.counter(award, null, award))
        assertNull(Moments.counter(award, null, award).detailShort)
        assertEquals("Elapsed: 2 days", Moments.counter(award, null, award + 2).main)
        assertEquals("Elapsed: 1 year 1 month 3 days (398 days)", Moments.counter(award, null, d(2027, 12, 13)).main)
        assertEquals("In 5 days", Moments.counter(award, null, award - 5).main)
        assertNull(Moments.counter(award, null, award + 2).detail)

        val start = d(2026, 11, 10)
        val end = Moments.endOf(start, 17)
        assertEquals("will last 17 days", Moments.counter(start, end, start - 5).detail)
        assertEquals("will last 17 days", Moments.counter(start, end, start - 5).detailShort)
        assertEquals("Running: day 1 of 17 · 16 days left", Moments.counter(start, end, start).detail)
        // Приставка «Running: » снята — это то, что показывают «Итоги» в строке идущего периода.
        assertEquals("day 1 of 17 · 16 days left", Moments.counter(start, end, start).detailShort)
        assertEquals("day 17 of 17 · last day", Moments.counter(start, end, end).detailShort)
        assertEquals("ended yesterday", Moments.counter(start, end, end + 1).detailShort)
        assertEquals("ended 1 month ago", Moments.counter(start, end, d(2026, 12, 26)).detailShort)
    }

    @Test
    fun `период «по настоящее время» — хвост «to the present» снимается`() {
        val start = d(2024, 9, 1)
        val today = d(2026, 11, 12)
        val c = Moments.counter(start, null, today, ongoing = true)
        assertEquals("Elapsed: 2 years 2 months 11 days (802 days)", c.main)
        assertEquals("Running: day 803 · to the present", c.detail)
        assertEquals("day 803", c.detailShort)
        val future = Moments.counter(today + 3, null, today, ongoing = true)
        assertEquals("In 3 days", future.main)
        assertEquals("no end date", future.detail)
        assertEquals("no end date", future.detailShort)
    }

    @Test
    fun `даты и периоды — месяц перед числом`() {
        val start = d(2026, 11, 10)
        assertEquals("November 10, 2026", Moments.describe(start, null))
        assertEquals("November 10, 2026", Moments.describe(start, start))
        assertEquals("November 10–26, 2026 · 17 days", Moments.describe(start, Moments.endOf(start, 17)))
        assertEquals("December 28, 2026 – January 8, 2027 · 12 days", Moments.describe(d(2026, 12, 28), Moments.endOf(d(2026, 12, 28), 12)))
        assertEquals("March 1 – April 2, 2026 · 33 days", Moments.describe(d(2026, 3, 1), d(2026, 4, 2)))
        assertEquals("from September 1, 2024 to the present · 803 days", Moments.describe(d(2024, 9, 1), null, ongoing = true, today = d(2026, 11, 12)))
        assertEquals("from September 1, 2024 to the present", Moments.describe(d(2024, 9, 1), null, ongoing = true))
        assertEquals("📍 November 10, 2026", Moments.metaLine(start, null, false, d(2026, 11, 11), null, false))
    }

    @Test
    fun `итог по группе и плитки — формы числа из таблицы, год в конце`() {
        val today = d(2026, 11, 12)
        val s = Moments.summary(
            listOf(
                Moments.Item(d(2026, 11, 10), Moments.endOf(d(2026, 11, 10), 17)), // 17 дней, все в 2026
                Moments.Item(d(2025, 12, 25), d(2026, 1, 3)), // 10 дней, из них 3 — в 2026
                Moments.Item(d(2026, 5, 1)), // просто дата
            ),
            today,
        )
        // По-русски: «3 записи · 2 периода — всего 27 дней · 1 событие · в 2026 году — 20 дней».
        assertEquals("3 entries · 2 periods — 27 days in total · 1 single date · 20 days in 2026", s.text)
        assertEquals("4 entries", Moments.summary(List(4) { Moments.Item(d(2026, 1, it + 1)) }, today).text)
        assertEquals("1 entry · 1 period — 5 days in total", Moments.summary(listOf(Moments.Item(d(2026, 2, 1), d(2026, 2, 5))), today).text)
        assertEquals(listOf("3" to "entries", "27" to "days in periods", "20" to "in 2026"), Moments.tiles(s))
        // Как в русском тесте: две записи, 10 дней в периодах — все в 2026.
        val ten = Moments.summary(listOf(Moments.Item(d(2026, 1, 1), d(2026, 1, 10)), Moments.Item(d(2026, 5, 1))), today)
        assertEquals(listOf("2" to "entries", "10" to "days in periods", "10" to "in 2026"), Moments.tiles(ten))
    }

    @Test
    fun `напоминание каждую неделю, месяц, год и подписи в календаре`() {
        val moved = d(2025, 11, 10)
        assertEquals("Every year — November 10", Moments.describeRemind(Moments.Remind(Moments.Every.YEAR), moved))
        assertEquals("Every month — on day 10", Moments.describeRemind(Moments.Remind(Moments.Every.MONTH), moved))
        assertEquals("Every month — on day 31 (the last day in short months)", Moments.describeRemind(Moments.Remind(Moments.Every.MONTH), d(2026, 1, 31)))
        assertEquals("Every week — on Tuesdays", Moments.describeRemind(Moments.Remind(Moments.Every.WEEK, 2), moved))
        assertEquals(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), Moments.WEEKDAYS_SHORT)
        val entry = Moments.Entry("a", "Moved", moved, remind = Moments.Remind(Moments.Every.YEAR))
        assertEquals("important date", Moments.calendarNote(entry, moved))
        assertEquals("1 year since this day", Moments.calendarNote(entry, d(2026, 11, 10)))
        // Токены повтора — данные файла, не переводятся.
        assertEquals("week:2", Moments.format(Moments.Remind(Moments.Every.WEEK, 2)))
    }

    @Test
    fun `лента «Сегодня», уведомление и события календаря`() {
        // «Сегодня» — среда 11 ноября 2026: годовщина — за неделю до дня, еженедельное — только в свой день.
        val today = d(2026, 11, 11)
        val wedding = Moments.Entry("e", "Wedding", d(2020, 11, 16), remind = Moments.Remind(Moments.Every.YEAR))
        val anniversary = Moments.Entry("t", "Gym", d(2020, 11, 12), remind = Moments.Remind(Moments.Every.YEAR))
        val wednesday = Moments.Entry("w", "Work", d(2024, 9, 1), remind = Moments.Remind(Moments.Every.WEEK, 3))
        val up = Moments.upcoming(listOf(wednesday, anniversary, wedding), today)
        assertEquals(setOf("w", "t", "e"), up.map { it.second.id }.toSet())
        assertEquals("📍 Today — Work: 2 years 2 months 10 days", Moments.upcomingText(today, wednesday, today))
        assertEquals("📍 Tomorrow — Gym: 6 years", Moments.upcomingText(today + 1, anniversary, today))
        assertEquals("📍 In 5 days — Wedding: 6 years", Moments.upcomingText(d(2026, 11, 16), wedding, today))
        assertEquals(DayEvent("In 5 days", "Wedding: 6 years", DayEvent.Kind.MOMENT), Moments.upcomingEvent(d(2026, 11, 16), wedding, today))

        val moved = Moments.Entry("a", "Moved", d(2025, 11, 10), remind = Moments.Remind(Moments.Every.YEAR))
        val notice = Moments.notices(listOf(moved), d(2026, 11, 10)).single()
        assertEquals(Moments.Notice("a", "📍 Moved", "Elapsed: 1 year (365 days) · November 10, 2025"), notice)
        assertEquals("📍 10 — Moved · 1 year since this day", Moments.calendarEvents(listOf(moved), d(2026, 11, 1), d(2026, 11, 30)).single().label())
    }

    @Test
    fun `крупная цифра на карточке`() {
        val today = d(2026, 11, 11)
        assertEquals(
            Moments.Big("83", "days", "Running · 2 months 21 days", Moments.Phase.NOW, 1f, open = true),
            Moments.big(d(2026, 8, 21), null, true, today),
        )
        val past = Moments.big(d(2026, 3, 25), d(2026, 8, 2), false, today)
        // По-русски «131 день» (оканчивается на 1), по-английски — множественное: в таблице всё, кроме 1, — «days».
        assertEquals("131" to "days", past.number to past.unit)
        assertEquals("ended 3 months 9 days ago", past.caption)
        val now = Moments.big(d(2026, 11, 9), Moments.endOf(d(2026, 11, 9), 17), false, today)
        assertEquals(Moments.Big("3", "day of 17", "14 days left", Moments.Phase.NOW, 3f / 17), now)
        assertEquals(Moments.Big("366", "days ago", "1 year 1 day", Moments.Phase.PAST), Moments.big(d(2025, 11, 10), null, false, today))
        assertEquals(Moments.Phase.TODAY, Moments.big(today, null, false, today).phase)
        assertEquals("Today", Moments.big(today, null, false, today).number)
        assertEquals(Moments.Big("5", "days until the event", "in 5 days", Moments.Phase.FUTURE), Moments.big(today + 5, null, false, today))
        assertEquals(Moments.Big("5", "days until the start", "will last 17 days", Moments.Phase.FUTURE, 0f), Moments.big(today + 5, Moments.endOf(today + 5, 17), false, today))
        assertEquals("Running · since today", Moments.big(today, null, true, today).caption)
    }
}
