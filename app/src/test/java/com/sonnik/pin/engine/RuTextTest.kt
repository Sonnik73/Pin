package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class RuTextTest {
    private val today = LocalDate.of(2026, 11, 1).toEpochDay()

    @Test
    fun `склонение переносов`() {
        assertEquals("перенесено 1 раз", RuText.rollovers(1))
        assertEquals("перенесено 3 раза", RuText.rollovers(3))
        assertEquals("перенесено 5 раз", RuText.rollovers(5))
        assertEquals("перенесено 11 раз", RuText.rollovers(11))
        assertEquals("перенесено 22 раза", RuText.rollovers(22))
        assertEquals("перенесено 21 раз", RuText.rollovers(21))
    }

    @Test
    fun `относительные дни`() {
        assertEquals("сегодня", RuText.relativeDay(today, today))
        assertEquals("завтра", RuText.relativeDay(today + 1, today))
        assertEquals("вчера", RuText.relativeDay(today - 1, today))
        assertEquals("пт, 6 ноября", RuText.relativeDay(today + 5, today))
        assertEquals("пт, 1 января 2027", RuText.relativeDay(LocalDate.of(2027, 1, 1).toEpochDay(), today))
        assertEquals("завтра, 2 ноября", RuText.relativeDayWithDate(today + 1, today))
        assertEquals("послезавтра, 3 ноября", RuText.relativeDayWithDate(today + 2, today))
        assertEquals("сегодня", RuText.relativeDayWithDate(today, today))
        assertEquals("пт, 6 ноября", RuText.relativeDayWithDate(today + 5, today))
    }

    @Test
    fun `заголовок и время`() {
        assertEquals("Воскресенье, 1 ноября", RuText.headline(today))
        assertEquals("Воскресенье, 1 ноября 2026", RuText.headline(today, year = true))
        assertEquals("1 ноября 2026", RuText.dateWithYear(today))
        assertEquals("09:05", RuText.time(9 * 60 + 5))
    }

    @Test
    fun `когда выполнено — день и время`() {
        val zone = java.time.ZoneOffset.ofHours(3)
        fun moment(text: String) = java.time.LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        assertEquals("выполнено сегодня в 14:32", RuText.done(moment("2026-11-01T14:32:00"), today, zone))
        assertEquals("выполнено вчера в 09:05", RuText.done(moment("2026-10-31T09:05:00"), today, zone))
        assertEquals("выполнено 30 октября в 18:00", RuText.done(moment("2026-10-30T18:00:00"), today, zone))
        assertEquals("выполнено 31 декабря 2025 в 23:59", RuText.done(moment("2025-12-31T23:59:00"), today, zone))
        // Время отметки подпункта: сегодня — только время.
        assertEquals("14:32", RuText.doneTime(moment("2026-11-01T14:32:00"), today, zone))
        assertEquals("вчера в 09:05", RuText.doneTime(moment("2026-10-31T09:05:00"), today, zone))
        assertEquals("30 октября в 18:00", RuText.doneTime(moment("2026-10-30T18:00:00"), today, zone))
        // День момента — в поясе устройства: час ночи 1 ноября по Москве — ещё 31 октября в UTC.
        assertEquals("вчера в 22:30", RuText.doneTime(moment("2026-11-01T01:30:00"), today, java.time.ZoneOffset.UTC))
    }

    @Test
    fun `разбор дня рождения`() {
        assertEquals(RuText.DayMonth(5, 3, null), RuText.parseDayMonth("05.03"))
        assertEquals(RuText.DayMonth(5, 3, 1996), RuText.parseDayMonth(" 5.3.1996 "))
        assertEquals(RuText.DayMonth(29, 2, null), RuText.parseDayMonth("29.02"))
        assertEquals(null, RuText.parseDayMonth("29.02.2023"))
        assertEquals(null, RuText.parseDayMonth("31.04"))
        assertEquals(null, RuText.parseDayMonth("завтра"))
        assertEquals("05.03.1996", RuText.formatDayMonth(5, 3, 1996))
        assertEquals("5 марта", RuText.dayMonth(5, 3))
    }

    @Test
    fun `обрезка не режет суррогатную пару`() {
        // Эмодзи — два знака UTF-16: обрезка ровно между ними оставляла одинокий старший суррогат, в файле — «?».
        val emoji = "😀"
        assertEquals(2, emoji.length)
        assertEquals("ab", RuText.cut("ab$emoji", 3))
        assertEquals("ab$emoji", RuText.cut("ab${emoji}c", 4))
        assertEquals("ab$emoji", RuText.cut("ab$emoji", 10))
        assertEquals("", RuText.cut("abc", 0))
        assertEquals("", RuText.cut(emoji, 1))
    }
}
