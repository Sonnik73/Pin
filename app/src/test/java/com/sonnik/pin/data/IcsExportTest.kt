package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Ics
import com.sonnik.pin.engine.ImportSkipped
import com.sonnik.pin.engine.PlannersImport
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.TaskStatus
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Календарь `.ics` из записей Pin ([IcsExport]): правила файла, даты, повторы, выполненные и обратное чтение своим разборщиком. */
class IcsExportTest {
    /** Вторник, 15 декабря 2026, 10:00 по Москве. */
    private val zone: ZoneId = ZoneId.of("Europe/Moscow")
    private val now = Instant.parse("2026-12-15T07:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 12, 15).toEpochDay()
    private val crlf = "\r\n"

    private fun day(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).toEpochDay()

    private fun at(text: String): Long = Instant.parse(text).toEpochMilli()

    private fun entry(
        id: String, title: String, type: EntryType = EntryType.ONE_TIME, day: Long? = today, minutes: Int? = null, body: String = "",
        priority: Int = Priority.NORMAL.level, tags: List<String> = emptyList(), repeat: RepeatRule? = null, status: TaskStatus = TaskStatus.OPEN,
        completedDay: Long? = null, completedAt: Long? = null, deleted: Boolean = false, createdAt: Long = now, updatedAt: Long = now,
    ): EntryEntity = EntryEntity(
        id = id, type = type.name, title = title, body = body, dueDay = day, originalDay = day, timeMinutes = minutes, priority = priority,
        tags = Tags.normalize(tags), status = status.name, completedAt = completedAt, completedDay = completedDay, createdAt = createdAt, updatedAt = updatedAt,
        deleted = deleted, repeatRule = repeat?.let { RepeatRule.format(it) }, repeatAnchor = day, reminders = "0",
    )

    /** Компоненты файла: `UID` → остальные строки (развёрнутые). */
    private fun events(text: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in Ics.unfold(text)) {
            if (line == "BEGIN:VEVENT") current = ArrayList()
            if (line == "END:VEVENT") current = null
            if (line.startsWith("UID:") && current != null) {
                out[line.removePrefix("UID:")] = current!!
            } else {
                current?.add(line)
            }
        }
        return out
    }

    @Test
    fun `файл по правилам — заголовок календаря, строки CRLF не длиннее 75 октетов, события по порядку начала`() {
        val text = IcsExport.calendar(
            listOf(
                entry("late", "Позднее", day = day(2026, 12, 20)),
                entry("early", "Раннее", day = day(2026, 12, 16)),
                entry("timed", "Со временем", day = day(2026, 12, 16), minutes = 12 * 60),
            ),
            zone,
            now,
        )
        assertTrue(text.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Sonnik//Pin//EN\r\nCALSCALE:GREGORIAN\r\nX-WR-CALNAME:Pin\r\n"))
        assertTrue(text.endsWith("END:VCALENDAR\r\n"))
        // Внутри файла — только CRLF: одинокий LF или CR в другой программе разделил бы строку.
        assertFalse(text.replace(crlf, "").any { it == '\r' || it == '\n' })
        for (line in text.split(crlf)) assertTrue("длиннее 75 октетов: $line", line.toByteArray(Charsets.UTF_8).size <= Ics.MAX_LINE_OCTETS)
        val order = Ics.unfold(text).filter { it.startsWith("UID:") }
        // Одинаковое начало — по UID: порядок устойчив от одного запуска к другому.
        assertEquals(listOf("UID:early@pin", "UID:timed@pin", "UID:late@pin"), order)
        assertEquals("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Sonnik//Pin//EN\r\nCALSCALE:GREGORIAN\r\nX-WR-CALNAME:Pin\r\nEND:VCALENDAR\r\n", IcsExport.calendar(emptyList(), zone, now))
    }

    @Test
    fun `задача без времени — вся дата, со временем — момент в UTC из пояса, экранирование по RFC`() {
        val text = IcsExport.calendar(
            listOf(
                entry("allday", "Выставка", day = day(2026, 12, 20), tags = listOf("Культура")),
                entry(
                    "timed", "Отчёт, часть 1; итоги \\ за год", day = day(2026, 12, 16), minutes = 9 * 60, body = "строка 1\nстрока 2\r\n",
                    priority = Priority.HIGH.level, tags = listOf("работа", "срочно"), createdAt = at("2026-12-01T08:00:00Z"), updatedAt = at("2026-12-10T09:05:00Z"),
                ),
                entry("low", "Неважное", day = day(2026, 12, 17), priority = Priority.LOW.level),
            ),
            zone,
            now,
        )
        val all = events(text).getValue("allday@pin")
        assertEquals(listOf("DTSTART;VALUE=DATE:20261220", "DTEND;VALUE=DATE:20261221"), all.filter { it.startsWith("DTSTART") || it.startsWith("DTEND") })
        assertTrue(all.contains("SUMMARY:Выставка"))
        assertTrue(all.contains("CATEGORIES:культура"))
        assertFalse("у обычной задачи важность не пишется", all.any { it.startsWith("PRIORITY") })
        assertTrue(all.contains("STATUS:CONFIRMED"))
        assertTrue(all.contains("DTSTAMP:20261215T070000Z"))

        val timed = events(text).getValue("timed@pin")
        assertEquals("DTSTART:20261216T060000Z", timed.single { it.startsWith("DTSTART") })
        assertEquals("DTEND:20261216T070000Z", timed.single { it.startsWith("DTEND") })
        assertEquals("SUMMARY:Отчёт\\, часть 1\\; итоги \\\\ за год", timed.single { it.startsWith("SUMMARY") })
        assertEquals("DESCRIPTION:строка 1\\nстрока 2", timed.single { it.startsWith("DESCRIPTION") })
        assertEquals("CATEGORIES:работа,срочно", timed.single { it.startsWith("CATEGORIES") })
        assertEquals("PRIORITY:1", timed.single { it.startsWith("PRIORITY") })
        assertEquals("CREATED:20261201T080000Z", timed.single { it.startsWith("CREATED") })
        assertEquals("DTSTAMP:20261210T090500Z", timed.single { it.startsWith("DTSTAMP") })
        assertEquals("PRIORITY:9", events(text).getValue("low@pin").single { it.startsWith("PRIORITY") })

        // Тот же момент в другом поясе устройства: на часовом поясе UTC задача стоит в 09:00 по UTC.
        val utc = IcsExport.calendar(listOf(entry("timed", "Звонок", day = day(2026, 12, 16), minutes = 9 * 60)), ZoneId.of("UTC"), now)
        assertEquals("DTSTART:20261216T090000Z", events(utc).getValue("timed@pin").single { it.startsWith("DTSTART") })
    }

    @Test
    fun `что не становится событием — задача без дня, план, подарок, привычка и удалённые записи`() {
        val text = IcsExport.calendar(
            listOf(
                entry("nodate", "Без дня", day = null),
                entry("plan", "План", type = EntryType.PLAN, day = null),
                entry("gift", "Подарок", type = EntryType.GIFT, day = null),
                entry("habit", "Привычка", type = EntryType.HABIT, day = null, repeat = RepeatRule.Daily),
                entry("gone", "Удалённая", deleted = true),
                entry("kept", "Осталась"),
            ),
            zone,
            now,
        )
        assertEquals(listOf("kept@pin"), events(text).keys.toList())
    }

    @Test
    fun `моменты отметки подпунктов в календарь не едут`() {
        val text = IcsExport.calendar(
            listOf(entry("list", "Список", day = today, body = "- [x] Молоко ✅ 2026-12-15T06:30:00Z\n- [ ] Хлеб ✅ 2026-12-15T06:31:00Z")),
            zone,
            now,
        )
        assertEquals("DESCRIPTION:- [x] Молоко\\n- [ ] Хлеб", events(text).getValue("list@pin").single { it.startsWith("DESCRIPTION") })
    }

    @Test
    fun `выполненная задача — COMPLETED, пока со дня выполнения не прошло 30 дней`() {
        val doneAt = at("2026-12-14T15:30:00Z")
        val text = IcsExport.calendar(
            listOf(
                entry("edge", "Ровно 30 дней назад", day = day(2026, 11, 14), status = TaskStatus.DONE, completedDay = today - 30, completedAt = doneAt),
                entry("old", "31 день назад", day = day(2026, 11, 13), status = TaskStatus.DONE, completedDay = today - 31, completedAt = doneAt),
                entry("notime", "Без времени выполнения", day = day(2026, 12, 14), status = TaskStatus.DONE),
                entry("open", "Открытая", day = day(2026, 11, 1)),
            ),
            zone,
            now,
        )
        val names = events(text).keys.toList()
        assertTrue(names.containsAll(listOf("edge@pin", "notime@pin", "open@pin")))
        assertFalse("давно выполненная в календарь не попадает", names.contains("old@pin"))
        assertEquals(listOf("STATUS:COMPLETED", "COMPLETED:20261214T153000Z", "PERCENT-COMPLETE:100"), events(text).getValue("edge@pin").filter { it.startsWith("STATUS") || it.startsWith("COMPLETED") || it.startsWith("PERCENT") })
        // Времени выполнения нет — берётся начало дня выполнения в поясе выгрузки (полночь 14 декабря по Москве = 21:00 UTC 13-го).
        assertEquals("COMPLETED:20261213T210000Z", events(text).getValue("notime@pin").single { it.startsWith("COMPLETED:") })
        assertEquals("STATUS:CONFIRMED", events(text).getValue("open@pin").single { it.startsWith("STATUS") })
    }

    @Test
    fun `день рождения и праздник — вся дата ежегодно, выключенный праздник не попадает`() {
        val text = IcsExport.calendar(
            listOf(
                entry("b", "Поздравить: Кристина", type = EntryType.BIRTHDAY, day = day(2027, 1, 4), repeat = RepeatRule.Yearly(1, 4), priority = Priority.HIGH.level),
                entry("h", "Новый год", type = EntryType.HOLIDAY, day = day(2026, 12, 31), repeat = RepeatRule.Yearly(12, 31)),
                EntryEntity(
                    id = "off", type = EntryType.HOLIDAY.name, title = "Выключенный праздник", dueDay = day(2026, 12, 31), originalDay = day(2026, 12, 31),
                    repeatRule = RepeatRule.format(RepeatRule.Yearly(12, 31)), repeatAnchor = day(2026, 12, 31), createdAt = now, updatedAt = now, disabled = true,
                ),
            ),
            zone,
            now,
        )
        assertEquals(setOf("b@pin", "h@pin"), events(text).keys)
        val birthday = events(text).getValue("b@pin")
        assertEquals(listOf("DTSTART;VALUE=DATE:20270104", "DTEND;VALUE=DATE:20270105", "RRULE:FREQ=YEARLY"), birthday.filter { it.startsWith("DTSTART") || it.startsWith("DTEND") || it.startsWith("RRULE") })
        assertEquals("SUMMARY:Поздравить: Кристина", birthday.single { it.startsWith("SUMMARY") })
    }

    /** Важная дата или период. */
    private fun moment(id: String, start: Long, end: Long?, remind: String?, ongoing: Boolean = false): EntryEntity = EntryEntity(
        id = id, type = EntryType.MOMENT.name, title = id, momentDay = start, momentEnd = end, momentOngoing = ongoing, momentRemind = remind,
        createdAt = now, updatedAt = now,
    )

    @Test
    fun `важная дата — повтор по напоминанию, период до дня после последнего, длящаяся — до дня выгрузки`() {
        val text = IcsExport.calendar(
            listOf(
                moment("year", day(2026, 5, 9), null, "year"),
                moment("period", day(2026, 11, 1), day(2026, 11, 17), null),
                moment("ongoing", day(2026, 10, 1), null, null, ongoing = true),
                moment("month", day(2026, 3, 1), null, "month"),
                moment("week", day(2026, 12, 15), null, "week:2"),
            ),
            zone,
            now,
        )
        val e = events(text)
        assertEquals(listOf("DTSTART;VALUE=DATE:20260509", "DTEND;VALUE=DATE:20260510", "RRULE:FREQ=YEARLY"), e.getValue("year@pin").filter { it.startsWith("DTSTART") || it.startsWith("DTEND") || it.startsWith("RRULE") })
        assertEquals(listOf("DTSTART;VALUE=DATE:20261101", "DTEND;VALUE=DATE:20261118"), e.getValue("period@pin").filter { it.startsWith("DTSTART") || it.startsWith("DTEND") || it.startsWith("RRULE") })
        assertEquals(listOf("DTSTART;VALUE=DATE:20261001", "DTEND;VALUE=DATE:20261216"), e.getValue("ongoing@pin").filter { it.startsWith("DTSTART") || it.startsWith("DTEND") || it.startsWith("RRULE") })
        assertEquals("RRULE:FREQ=MONTHLY;BYMONTHDAY=1", e.getValue("month@pin").single { it.startsWith("RRULE") })
        assertEquals("RRULE:FREQ=WEEKLY;BYDAY=TU", e.getValue("week@pin").single { it.startsWith("RRULE") })
    }

    @Test
    fun `правила повтора Pin → RRULE, «последний день месяца» — общепринятым правилом`() {
        assertEquals("FREQ=DAILY", IcsExport.rrule(RepeatRule.Daily))
        assertEquals("FREQ=DAILY", IcsExport.rrule(RepeatRule.EveryNDays(1)))
        assertEquals("FREQ=DAILY;INTERVAL=3", IcsExport.rrule(RepeatRule.EveryNDays(3)))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,WE,FR", IcsExport.rrule(RepeatRule.Weekly(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY))))
        assertEquals("FREQ=DAILY", IcsExport.rrule(RepeatRule.Weekly(DayOfWeek.entries.toSet())))
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=15", IcsExport.rrule(RepeatRule.Monthly(15)))
        assertEquals("FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;BYSETPOS=-1", IcsExport.rrule(RepeatRule.Monthly(null)))
        assertEquals("FREQ=YEARLY;BYMONTH=3;BYMONTHDAY=8", IcsExport.rrule(RepeatRule.Yearly(3, 8)))
    }

    @Test
    fun `экспорт читается обратно своим разборщиком — названия, даты, время и повторы совпадают`() {
        val doneAt = at("2026-12-14T15:30:00Z")
        val entries = listOf(
            entry("one", "Сдать отчёт, часть 1", day = day(2026, 12, 20), body = "строка 1\nстрока 2", priority = Priority.HIGH.level, tags = listOf("работа", "срочно")),
            entry("timed", "Звонок", day = day(2026, 12, 16), minutes = 9 * 60),
            entry("rec-weekly", "Статус", type = EntryType.RECURRING, day = day(2026, 12, 16), repeat = RepeatRule.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY))),
            entry("rec-every3", "Каждые три дня", type = EntryType.RECURRING, day = day(2026, 12, 18), repeat = RepeatRule.EveryNDays(3)),
            entry("rec-monthly", "Каждое 15-е", type = EntryType.RECURRING, day = day(2027, 1, 15), repeat = RepeatRule.Monthly(15)),
            entry("rec-last", "В последний день", type = EntryType.RECURRING, day = day(2026, 12, 31), repeat = RepeatRule.Monthly(null)),
            entry("done", "Готово", day = day(2026, 12, 14), status = TaskStatus.DONE, completedDay = day(2026, 12, 14), completedAt = doneAt),
            entry("b1", "Поздравить: Кристина", type = EntryType.BIRTHDAY, day = day(2027, 1, 4), repeat = RepeatRule.Yearly(1, 4)),
        )
        val report = PlannersImport.ics(IcsExport.calendar(entries, zone, now), zone, Clock.fixed(Instant.ofEpochMilli(now), zone))
        assertNull(report.problem)
        assertEquals("непонятого нет", emptyList<ImportSkipped>(), report.skipped)
        assertEquals(emptyList<ImportSkipped>(), report.warnings)
        val t = report.tasks.associateBy { it.sourceId!! }
        val one = t.getValue("one@pin")
        assertEquals("Сдать отчёт, часть 1", one.title)
        assertEquals("строка 1\nстрока 2", one.body)
        assertEquals(day(2026, 12, 20), one.dueDay)
        assertNull(one.timeMinutes)
        assertEquals(Priority.HIGH.level, one.priority)
        assertEquals(listOf("работа", "срочно"), one.tags)
        assertEquals(9 * 60, t.getValue("timed@pin").timeMinutes)
        assertEquals(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)), t.getValue("rec-weekly@pin").repeat)
        assertEquals(RepeatRule.EveryNDays(3), t.getValue("rec-every3@pin").repeat)
        assertEquals(RepeatRule.Monthly(15), t.getValue("rec-monthly@pin").repeat)
        assertEquals(day(2027, 1, 15), t.getValue("rec-monthly@pin").dueDay)
        assertEquals(RepeatRule.Monthly(null), t.getValue("rec-last@pin").repeat)
        assertTrue(t.getValue("done@pin").done)
        assertEquals(doneAt, t.getValue("done@pin").completedAt)
        // День рождения — ежегодное событие → важная дата на ближайшем повторе.
        assertEquals(listOf("b1@pin"), report.moments.map { it.sourceId })
        assertEquals("Поздравить: Кристина", report.moments.single().title)
        assertEquals(day(2027, 1, 4), report.moments.single().day)
    }

    @Test
    fun `свёртка не режет многобайтовые знаки — эмодзи и кириллица читаются обратно без потерь`() {
        val title = "Ж".repeat(60) + "😀".repeat(40) + " и хвост"
        val body = ("Строка с эмодзи 🎄 и ёлкой; с запятой,\n" + "и ещё 😀".repeat(30))
        val text = IcsExport.calendar(listOf(entry("long", title, day = day(2026, 12, 20), body = body, tags = listOf("ёлка😀".repeat(20)))), zone, now)
        for (line in text.split(crlf)) {
            assertTrue("длиннее 75 октетов: $line", line.toByteArray(Charsets.UTF_8).size <= Ics.MAX_LINE_OCTETS)
            assertEquals("знак разрезан: $line", line, String(line.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        }
        val back = PlannersImport.ics(text, zone, Clock.fixed(Instant.ofEpochMilli(now), zone)).tasks.single()
        assertEquals(title, back.title)
        assertEquals(body, back.body)
        assertEquals(listOf("ёлка😀".repeat(20)), back.tags)
    }
}
