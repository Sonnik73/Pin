package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: те же функции [RuText] дают английские слова и английский порядок слов («8 марта» → «March 8»).
 * После каждого теста язык возвращается русский — на нём написаны остальные тесты.
 */
class RuTextEnglishTest {
    // Воскресенье, 1 ноября 2026.
    private val today = LocalDate.of(2026, 11, 1).toEpochDay()

    @Before
    fun english() = Strings.setLang(Lang.EN)

    @After
    fun russian() = Strings.setLang(Lang.RU)

    @Test
    fun `даты — месяц перед числом, перед годом запятая`() {
        assertEquals("March", RuText.monthName(3))
        assertEquals("March 8", RuText.dayMonth(8, 3))
        assertEquals("March 8, 1996", RuText.dayMonthYear(8, 3, 1996))
        assertEquals("November 10–26", RuText.daysOfMonth(10, 26, 11))
        assertEquals("November 1", RuText.date(today, today))
        assertEquals("January 1, 2027", RuText.date(LocalDate.of(2027, 1, 1).toEpochDay(), today))
        assertEquals("November 1, 2026", RuText.dateWithYear(today))
    }

    @Test
    fun `относительные дни и заголовок`() {
        assertEquals("today", RuText.relativeDay(today, today))
        assertEquals("tomorrow", RuText.relativeDay(today + 1, today))
        assertEquals("day after tomorrow", RuText.relativeDay(today + 2, today))
        assertEquals("yesterday", RuText.relativeDay(today - 1, today))
        assertEquals("Fri, November 6", RuText.relativeDay(today + 5, today))
        assertEquals("Fri, January 1, 2027", RuText.relativeDay(LocalDate.of(2027, 1, 1).toEpochDay(), today))
        assertEquals("tomorrow, November 2", RuText.relativeDayWithDate(today + 1, today))
        assertEquals("day after tomorrow, November 3", RuText.relativeDayWithDate(today + 2, today))
        assertEquals("today", RuText.relativeDayWithDate(today, today))
        assertEquals("Sunday, November 1", RuText.headline(today))
        assertEquals("Sunday, November 1, 2026", RuText.headline(today, year = true))
        assertEquals("Mon", RuText.weekdayShort(DayOfWeek.MONDAY))
        assertEquals("Sun", RuText.weekdayShort(DayOfWeek.SUNDAY))
        assertEquals("Monday", RuText.weekdayName(DayOfWeek.MONDAY))
        // Время — цифры без локали, как и прежде.
        assertEquals("09:05", RuText.time(9 * 60 + 5))
    }

    @Test
    fun `переносы — с английской формой числа`() {
        assertEquals("carried over 1 time", RuText.rollovers(1))
        assertEquals("carried over 3 times", RuText.rollovers(3))
        assertEquals("carried over 11 times", RuText.rollovers(11))
    }

    @Test
    fun `когда выполнено — по-английски`() {
        val zone = java.time.ZoneOffset.ofHours(3)
        fun moment(text: String) = java.time.LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        assertEquals("done today at 14:32", RuText.done(moment("2026-11-01T14:32:00"), today, zone))
        assertEquals("done yesterday at 09:05", RuText.done(moment("2026-10-31T09:05:00"), today, zone))
        assertEquals("done October 30 at 18:00", RuText.done(moment("2026-10-30T18:00:00"), today, zone))
        assertEquals("done December 31, 2025 at 23:59", RuText.done(moment("2025-12-31T23:59:00"), today, zone))
        assertEquals("14:32", RuText.doneTime(moment("2026-11-01T14:32:00"), today, zone))
        assertEquals("yesterday at 09:05", RuText.doneTime(moment("2026-10-31T09:05:00"), today, zone))
        assertEquals("October 30 at 18:00", RuText.doneTime(moment("2026-10-30T18:00:00"), today, zone))
    }

    @Test
    fun `язык можно задать явно — русские слова остаются русскими при английском интерфейсе`() {
        // Словарям распознавания русского текста (импорт) всегда нужны русские слова, каким бы ни был интерфейс.
        assertEquals("завтра", RuText.relativeDay(today + 1, today, Lang.RU))
        assertEquals("вчера", RuText.relativeDay(today - 1, today, Lang.RU))
        assertEquals("марта", RuText.monthName(3, Lang.RU))
        assertEquals("8 марта", RuText.dayMonth(8, 3, Lang.RU))
        assertEquals("пт, 6 ноября", RuText.relativeDay(today + 5, today, Lang.RU))
        assertEquals("пт, 1 января 2027", RuText.relativeDay(LocalDate.of(2027, 1, 1).toEpochDay(), today, Lang.RU))
        assertEquals("Воскресенье, 1 ноября 2026", RuText.headline(today, year = true, lang = Lang.RU))
        assertEquals("пт, 6 ноября", RuText.relativeDay(today + 5, today, lang = Lang.RU))
        assertEquals("Fri, November 6", RuText.relativeDay(today + 5, today, lang = Lang.EN))
    }
}
