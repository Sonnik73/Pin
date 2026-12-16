package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Ics
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Календарь iCalendar (RFC 5545) из записей Pin — чтобы видеть задачи, дни рождения, праздники и важные даты
 * в любой календарной программе. Собирает только текст: что вычитать из хранилища, решает платформа.
 *
 * - Задача с днём — `VEVENT`: без времени — вся дата (`VALUE=DATE`), со временем — момент в UTC, пересчитанный
 *   из пояса, переданного в [calendar]. Длительности у задачи нет, в календаре она занимает [EVENT_MINUTES] — иначе
 *   её не видно.
 * - Выполненная задача попадает в календарь, пока со дня выполнения не прошло [DONE_KEEP_DAYS]; удалённые записи —
 *   никогда. «Не старше 30 дней» считается от календарного дня момента выгрузки в этом же поясе: граница логического
 *   дня — настройка платформы, сюда она не передаётся.
 * - День рождения и праздник повторяются ежегодно (`RRULE:FREQ=YEARLY`); важная дата — по своему напоминанию
 *   («каждый год», «каждый месяц», «каждую неделю»), без напоминания остаётся одним событием. Повторяющаяся задача —
 *   по своему правилу ([rrule]). Период важной даты длится до дня после последнего (`DTEND` не включается).
 * - Задача без дня, план, подарок и привычка событием не становятся: им нет места в календаре.
 *
 * Файл читается обратно своим же разборщиком ([PlannersImport.ics]); свёртка строк и экранирование — в [Ics].
 */
object IcsExport {
    const val PRODUCT_ID = "-//Sonnik//Pin//EN"
    const val CALENDAR_NAME = "Pin"

    /** Сколько дней после выполнения задача ещё попадает в календарь. */
    const val DONE_KEEP_DAYS = 30L

    /** Сколько минут занимает в календаре задача со временем. */
    const val EVENT_MINUTES = 60L

    private const val CRLF = "\r\n"

    private val DAY_CODES = listOf(
        DayOfWeek.MONDAY to "MO", DayOfWeek.TUESDAY to "TU", DayOfWeek.WEDNESDAY to "WE",
        DayOfWeek.THURSDAY to "TH", DayOfWeek.FRIDAY to "FR", DayOfWeek.SATURDAY to "SA", DayOfWeek.SUNDAY to "SU",
    )

    /** Один компонент `VEVENT` уже строками файла; [start] — момент начала, только для порядка. */
    private class Event(val start: Long, val lines: List<String>)

    /**
     * Календарь из [entries]: удалённые пропускаются, события идут по порядку начала. [zone] — пояс, в котором
     * «день и время» задачи превращаются в момент; [now] — момент выгрузки (от него зависят, какие выполненные
     * задачи ещё попадают в календарь и где кончается длящийся период).
     */
    fun calendar(entries: List<EntryEntity>, zone: ZoneId, now: Long): String {
        val today = dayOf(now, zone)
        // При одном начале — по UID (вторая строка компонента): порядок в файле не зависит от порядка записей в хранилище.
        val events = entries.asSequence().filter { !it.deleted }.mapNotNull { it.event(today, zone) }
            .sortedWith(compareBy<Event> { it.start }.thenBy { it.lines[1] }).toList()
        return buildString(256 + events.size * 512) {
            append(Ics.line("BEGIN", "VCALENDAR")).append(CRLF)
            append(Ics.line("VERSION", "2.0")).append(CRLF)
            append(Ics.line("PRODID", PRODUCT_ID)).append(CRLF)
            append(Ics.line("CALSCALE", "GREGORIAN")).append(CRLF)
            append(Ics.line("X-WR-CALNAME", CALENDAR_NAME)).append(CRLF)
            for (e in events) for (l in e.lines) append(l).append(CRLF)
            append(Ics.line("END", "VCALENDAR")).append(CRLF)
        }
    }

    /** Правило повтора Pin → `RRULE`. «В последний день месяца» записывается общепринятым правилом с `BYSETPOS=-1`. */
    fun rrule(rule: RepeatRule): String = when (rule) {
        RepeatRule.Daily -> "FREQ=DAILY"
        is RepeatRule.EveryNDays -> if (rule.n == 1) "FREQ=DAILY" else "FREQ=DAILY;INTERVAL=${rule.n}"
        is RepeatRule.Weekly -> if (rule.days.size == DayOfWeek.entries.size) "FREQ=DAILY" else "FREQ=WEEKLY;BYDAY=" + byDay(rule.days)
        is RepeatRule.Monthly -> rule.dayOfMonth?.let { "FREQ=MONTHLY;BYMONTHDAY=$it" }
            ?: "FREQ=MONTHLY;BYDAY=" + byDay(DayOfWeek.entries.toSet()) + ";BYSETPOS=-1"
        is RepeatRule.Yearly -> "FREQ=YEARLY;BYMONTH=${rule.month};BYMONTHDAY=${rule.day}"
    }

    /** Срок напоминания важной даты → `RRULE`: каждую неделю в свой день недели, каждый месяц в число даты [start], каждый год. */
    fun momentRrule(remind: Moments.Remind?, start: LocalDate): String? = when (remind?.every) {
        Moments.Every.WEEK -> "FREQ=WEEKLY;BYDAY=" + byDay(setOf(DayOfWeek.of(remind.weekday)))
        Moments.Every.MONTH -> "FREQ=MONTHLY;BYMONTHDAY=${start.dayOfMonth}"
        Moments.Every.YEAR -> "FREQ=YEARLY"
        null -> null
    }

    /** Дни недели через запятую с понедельника: `MO,WE,FR`. */
    private fun byDay(days: Set<DayOfWeek>): String = DAY_CODES.filter { it.first in days }.joinToString(",") { it.second }

    /** День календаря (epoch day) момента [millis] в поясе [zone]. */
    private fun dayOf(millis: Long, zone: ZoneId): Long = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    /** Момент начала минуты [minutes] дня [day] в поясе [zone] (epoch millis). */
    private fun at(day: Long, minutes: Int, zone: ZoneId): Long =
        LocalDate.ofEpochDay(day).atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()

    /** Момент начала календарного дня [day] в поясе [zone] — для порядка событий и времени без часа. */
    private fun startOf(day: Long, zone: ZoneId): Long = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun EntryEntity.event(today: Long, zone: ZoneId): Event? = when (entryType) {
        EntryType.ONE_TIME, EntryType.RECURRING -> task(today, zone)
        EntryType.BIRTHDAY, EntryType.HOLIDAY -> anniversary(zone)
        EntryType.MOMENT -> moment(today, zone)
        else -> null
    }

    /** Задача на своём дне; повторяющаяся — на текущем повторе со своим правилом. */
    private fun EntryEntity.task(today: Long, zone: ZoneId): Event? {
        val day = dueDay ?: return null
        val done = entryStatus == TaskStatus.DONE
        if (done && today - (completedDay ?: day) > DONE_KEEP_DAYS) return null
        val start = timeMinutes?.let { at(day, it, zone) }
        val lines = ArrayList<String>(16)
        lines += Ics.line("BEGIN", "VEVENT")
        lines += head()
        if (start == null) {
            lines += Ics.line("DTSTART", Ics.formatDay(day), "VALUE" to "DATE")
            lines += Ics.line("DTEND", Ics.formatDay(day + 1), "VALUE" to "DATE")
        } else {
            lines += Ics.line("DTSTART", Ics.formatInstant(start))
            lines += Ics.line("DTEND", Ics.formatInstant(start + EVENT_MINUTES * 60_000))
        }
        rule?.let { lines += Ics.line("RRULE", rrule(it)) }
        lines += texts()
        when (priority) {
            Priority.HIGH.level -> lines += Ics.line("PRIORITY", "1")
            Priority.LOW.level -> lines += Ics.line("PRIORITY", "9")
        }
        if (done) {
            // RFC 5545: COMPLETED — момент в UTC; времени выполнения нет — берётся начало дня выполнения.
            val at = completedAt ?: startOf(completedDay ?: day, zone)
            lines += Ics.line("STATUS", "COMPLETED")
            lines += Ics.line("COMPLETED", Ics.formatInstant(at))
            lines += Ics.line("PERCENT-COMPLETE", "100")
        } else {
            lines += Ics.line("STATUS", "CONFIRMED")
        }
        lines += Ics.line("END", "VEVENT")
        return Event(start ?: startOf(day, zone), lines)
    }

    /** День рождения или праздник: вся дата на ближайшем повторе, ежегодно. Выключенный праздник в календарь не попадает. */
    private fun EntryEntity.anniversary(zone: ZoneId): Event? {
        val day = dueDay ?: return null
        if (disabled) return null
        val lines = ArrayList<String>(12)
        lines += Ics.line("BEGIN", "VEVENT")
        lines += head()
        lines += Ics.line("DTSTART", Ics.formatDay(day), "VALUE" to "DATE")
        lines += Ics.line("DTEND", Ics.formatDay(day + 1), "VALUE" to "DATE")
        lines += Ics.line("RRULE", "FREQ=YEARLY")
        lines += texts()
        lines += Ics.line("STATUS", "CONFIRMED")
        lines += Ics.line("END", "VEVENT")
        return Event(startOf(day, zone), lines)
    }

    /** Важная дата или период — вся дата; период — до дня после последнего, длящийся («по настоящее время») — до дня выгрузки. */
    private fun EntryEntity.moment(today: Long, zone: ZoneId): Event? {
        val day = momentDay ?: return null
        val last = when {
            momentOngoing -> today
            momentEnd != null && momentEnd > day -> momentEnd
            else -> day
        }
        val lines = ArrayList<String>(12)
        lines += Ics.line("BEGIN", "VEVENT")
        lines += head()
        lines += Ics.line("DTSTART", Ics.formatDay(day), "VALUE" to "DATE")
        lines += Ics.line("DTEND", Ics.formatDay(last + 1), "VALUE" to "DATE")
        momentRrule(Moments.parseRemind(momentRemind), LocalDate.ofEpochDay(day))?.let { lines += Ics.line("RRULE", it) }
        lines += texts()
        lines += Ics.line("STATUS", "CONFIRMED")
        lines += Ics.line("END", "VEVENT")
        return Event(startOf(day, zone), lines)
    }

    /** Начало события: `UID` (`<id записи>@pin`), `DTSTAMP` — время правки записи, `CREATED` — время создания. */
    private fun EntryEntity.head(): List<String> = listOf(
        Ics.line("UID", "$id@pin"),
        Ics.line("DTSTAMP", Ics.formatInstant(updatedAt)),
        Ics.line("CREATED", Ics.formatInstant(createdAt)),
    )

    /** Название, описание и теги; пустые не пишутся. */
    private fun EntryEntity.texts(): List<String> {
        val e = this
        return buildList {
            add(Ics.text("SUMMARY", e.title.trim()))
            // Моменты отметки подпунктов («✅ 2026-12-16T06:30:00Z») — служебные, в календаре они мусор.
            Markdown.withoutDoneMarks(e.body).trimEnd().takeIf { it.isNotEmpty() }?.let { add(Ics.text("DESCRIPTION", it)) }
            val tags = e.tagList.filter { it.isNotBlank() }
            if (tags.isNotEmpty()) add(Ics.line("CATEGORIES", tags.joinToString(",") { Ics.escape(it.trim()) }))
        }
    }
}
