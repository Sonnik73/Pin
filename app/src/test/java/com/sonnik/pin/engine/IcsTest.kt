package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Чтение и запись iCalendar (RFC 5545): свёртка строк, параметры, экранирование, даты и `RRULE`. */
class IcsTest {
    private val crlf = "\r\n"

    @Test
    fun `свёрнутые строки клеятся, номер — по первой физической строке, пустые пропускаются`() {
        val text = "BEGIN:VCALENDAR\r\nSUMMARY:Первая\r\n  часть\r\n\tвторая часть\r\n\r\nUID:x\r\nEND:VCALENDAR\n"
        val lines = Ics.numbered(text)
        assertEquals(listOf(1, 2, 6, 7), lines.map { it.line })
        // По правилу снимаются CRLF и ровно один знак продолжения: второй пробел — часть текста.
        assertEquals(listOf("BEGIN:VCALENDAR", "SUMMARY:Первая частьвторая часть", "UID:x", "END:VCALENDAR"), Ics.unfold(text))
        assertEquals(emptyList<String>(), Ics.unfold(""))
        assertEquals(listOf("A:1"), Ics.unfold("A:1"))
    }

    @Test
    fun `строк больше предела не читается, слишком длинная обрезается`() {
        val many = (1..(Ics.MAX_LINES + 5)).joinToString("") { "L$it\r\n" }
        val lines = Ics.numbered(many)
        assertEquals(Ics.MAX_LINES, lines.size)
        assertEquals("L${Ics.MAX_LINES}", lines.last().text)
        val long = "SUMMARY:" + "x".repeat(Ics.MAX_LINE_CHARS * 2)
        assertEquals(Ics.MAX_LINE_CHARS, Ics.numbered(long).single().text.length)
    }

    @Test
    fun `имя, параметры и значение — в кавычках могут быть точка с запятой и двоеточие`() {
        val l = Ics.parseLine("dtstart;tzid=\"Europe/Moscow:x\";VALUE=DATE-TIME:20261216T090000")!!
        assertEquals("DTSTART", l.name)
        assertEquals("20261216T090000", l.value)
        assertEquals("Europe/Moscow:x", l.param("TZID"))
        assertEquals("DATE-TIME", l.params["VALUE"])
        assertNull(l.param("MISSING"))
        assertNull(Ics.parseLine("Нет двоеточия"))
        assertNull(Ics.parseLine(":значение без имени"))
        assertEquals(listOf("a", "b", "c"), Ics.split("a;b;c", ';'))
        assertEquals(listOf("\"a;b\"", "c"), Ics.split("\"a;b\";c", ';'))
    }

    @Test
    fun `экранирование текста туда и обратно, чужая обратная черта остаётся как есть`() {
        val text = "a,b;c\\d\nf"
        assertEquals("a\\,b\\;c\\\\d\\nf", Ics.escape(text))
        assertEquals(text, Ics.unescape(Ics.escape(text)))
        assertEquals("x\ny", Ics.unescape("x\\ny"))
        assertEquals("x\ny", Ics.unescape("x\\Ny"))
        assertEquals("a\\z", Ics.unescape("a\\z"))
        assertEquals("a\\", Ics.unescape("a\\"))
        // Возврат каретки в текст свойства не пишется: перевод строки — один.
        assertEquals("a\\nb", Ics.escape("a\r\nb"))
        assertEquals(listOf("a,b", "c"), Ics.list("a\\,b, c"))
        assertEquals(emptyList<String>(), Ics.list(" , "))
    }

    @Test
    fun `свёртка — не длиннее 75 октетов, знак UTF-8 не разрезается, читается обратно без потерь`() {
        val value = Ics.escape("Ж".repeat(60) + "😀".repeat(30) + "a,b;c\\d\nтекст")
        val line = Ics.line("DESCRIPTION", value)
        val parts = line.split(crlf)
        assertTrue("должно быть несколько строк", parts.size >= 4)
        assertTrue("последняя строка — не пустая", parts.last().isNotBlank())
        for (p in parts) {
            assertTrue("длиннее 75 октетов: $p", p.toByteArray(Charsets.UTF_8).size <= Ics.MAX_LINE_OCTETS)
            // Разрезанная суррогатная пара при записи в UTF-8 превратилась бы в «?».
            assertEquals(p, String(p.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        }
        assertTrue(parts.drop(1).all { it.startsWith(" ") })
        assertEquals("DESCRIPTION:$value", Ics.unfold(line + crlf).single())
        assertEquals("SUMMARY:Коротко", Ics.text("SUMMARY", "Коротко"))
        assertEquals("DTSTART;VALUE=DATE:20260714", Ics.line("DTSTART", "20260714", "VALUE" to "DATE"))
        // Строка ровно в предел не сворачивается, на знак длиннее — сворачивается.
        val exact = "x".repeat(Ics.MAX_LINE_OCTETS - "SUMMARY:".length)
        assertEquals("SUMMARY:$exact", Ics.line("SUMMARY", exact))
        assertEquals("SUMMARY:$exact" + crlf + " y", Ics.line("SUMMARY", exact + "y"))
    }

    @Test
    fun `даты — вся дата, местное время, UTC и смещение, VALUE=DATE берёт дату из любого значения`() {
        val day = LocalDate.of(2026, 7, 14)
        val all = Ics.parseDate("20260714")!!
        assertTrue(all.allDay)
        assertEquals(day.atStartOfDay(), all.local)
        assertNull(all.instant())

        val local = Ics.parseDate("20260714T090000", mapOf("TZID" to "Europe/Moscow"))!!
        assertFalse(local.allDay)
        assertFalse(local.utc)
        assertNull("с TZID — часы на месте события, момент неизвестен", local.instant())

        val utc = Ics.parseDate("20260714T060000Z")!!
        assertTrue(utc.utc)
        assertEquals(Instant.parse("2026-07-14T06:00:00Z"), utc.instant())

        val offset = Ics.parseDate("20260714T090000+0300")!!
        assertEquals(ZoneOffset.ofHoursMinutes(3, 0), offset.offset)
        assertEquals(Instant.parse("2026-07-14T06:00:00Z"), offset.instant())
        assertEquals(ZoneOffset.ofHoursMinutes(-5, -30), Ics.parseDate("20260714T090000-05:30")!!.offset)

        val forced = Ics.parseDate("20260714T090000", mapOf("value" to "date"))!!
        assertTrue(forced.allDay)
        assertEquals("20260714T090500Z", Ics.formatInstant(Instant.parse("2026-07-14T09:05:00Z").toEpochMilli()))
        assertEquals("20260714", Ics.formatDay(day.toEpochDay()))

        assertNull("30 февраля", Ics.parseDate("20260230"))
        assertNull(Ics.parseDate("не дата"))
        assertNull("час 25", Ics.parseDate("20260714T250000"))
    }

    @Test
    fun `RRULE — частота, интервал, дни, числа месяца, счётчик и конец ряда, лишнее помечается`() {
        val r = Ics.parseRrule("RRULE:FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=-1,15;UNTIL=20261231T000000Z")!!
        assertEquals("MONTHLY", r.freq)
        assertEquals(2, r.interval)
        assertEquals(listOf(-1, 15), r.byMonthDay)
        assertEquals("20261231T000000Z", r.until)
        assertEquals("RRULE:FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=-1,15;UNTIL=20261231T000000Z", r.text)
        assertFalse(r.other)

        val lower = Ics.parseRrule("freq=yearly;interval=3;bymonth=5;count=4;wkst=mo")!!
        assertEquals("YEARLY", lower.freq)
        assertEquals(3, lower.interval)
        assertEquals(listOf(5), lower.byMonth)
        assertEquals(4, lower.count)
        assertFalse("WKST на правила Pin не влияет", lower.other)

        val last = Ics.parseRrule("FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;BYSETPOS=-1")!!
        assertEquals(listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU"), last.byDay)
        assertEquals(listOf(-1), last.bySetpos)
        assertFalse(last.other)

        assertTrue("BYWEEKNO Pin не умеет", Ics.parseRrule("FREQ=YEARLY;BYWEEKNO=20")!!.other)
        assertTrue("BYEASTER Pin не умеет", Ics.parseRrule("FREQ=DAILY;BYEASTER=1")!!.other)
        assertTrue("пустая часть правила", Ics.parseRrule("FREQ=DAILY;INTERVAL=")!!.other)
        assertNull("без FREQ правила нет", Ics.parseRrule("INTERVAL=2"))
        assertNull(Ics.parseRrule("   "))
    }

    @Test
    fun `день недели из BYDAY — простой день, с порядковым номером — нет`() {
        assertEquals(DayOfWeek.MONDAY, Ics.dayOfWeek("mo"))
        assertEquals(DayOfWeek.SUNDAY, Ics.dayOfWeek("SU"))
        assertNull(Ics.dayOfWeek("2TU"))
        assertNull(Ics.dayOfWeek("-1SU"))
        assertNull(Ics.dayOfWeek("XX"))
    }
}
