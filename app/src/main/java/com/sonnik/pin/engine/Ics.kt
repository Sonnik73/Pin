package com.sonnik.pin.engine

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Одна строка iCalendar (RFC 5545, 3.1): имя, параметры и значение. Строка уже развёрнута ([Ics.unfold]); значение —
 * как в файле, текст в нём ещё с экранированием ([Ics.unescape]).
 */
class IcsLine(val name: String, val params: Map<String, String>, val value: String) {
    /** Первый найденный из параметров [names] (имя без регистра); null — параметра нет. */
    fun param(vararg names: String): String? = names.firstNotNullOfOrNull { params[it.uppercase(Locale.ROOT)] }
}

/**
 * Дата-время из файла, [local] — как написано. [allDay] — вся дата (`VALUE=DATE`). [utc] — значение с суффиксом `Z`,
 * [offset] — нестандартное смещение у значения (по стандарту его быть не должно, но пишут): только для таких значений
 * нужен момент времени ([instant]) — чтобы узнать, который час был в другом поясе. Дата с `TZID` и дата без пояса
 * («плавающая») — это часы на месте события, их переводить не нужно.
 */
data class IcsDate(val local: LocalDateTime, val allDay: Boolean, val utc: Boolean = false, val offset: ZoneOffset? = null) {
    fun instant(): Instant? = when {
        utc -> local.toInstant(ZoneOffset.UTC)
        offset != null -> local.toInstant(offset)
        else -> null
    }
}

/**
 * Правило повтора `RRULE` (RFC 5545, 3.3.10) — только те части, которые читаем. [other] — в правиле есть ещё что-то
 * (BYWEEKNO…): для задачи такое правило целиком не переносится. [bySetpos] понимается в одном виде — «-1» при всех
 * семи днях недели, то есть последний день месяца.
 */
data class IcsRule(
    val freq: String,
    val interval: Int = 1,
    val count: Int? = null,
    val until: String? = null,
    val byDay: List<String> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val bySetpos: List<Int> = emptyList(),
    val other: Boolean = false,
    /** Правило как в файле — для строки «Повтор: …», когда оно не переводится. */
    val text: String = "",
)

/**
 * Чтение и запись iCalendar (RFC 5545): свёрнутые строки, параметры, экранирование текста, даты и `RRULE`.
 * Чужой файл — это данные: строка длиннее [MAX_LINE_CHARS] обрезается, строк больше [MAX_LINES] не читается.
 * `VTIMEZONE` не разбирается: дата с `TZID` — это часы на месте события, они и берутся как написаны.
 */
object Ics {
    /** Строку длиннее (в октетах, без CRLF) календарные программы сворачивают: перенос — CRLF и один пробел. */
    const val MAX_LINE_OCTETS = 75
    const val MAX_LINE_CHARS = 100_000
    const val MAX_LINES = 400_000

    private const val CRLF = "\r\n"

    private val UTC_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    /** Строка файла с номером физической строки, на которой она началась (свёрнутая занимает несколько). */
    class Numbered(val line: Int, val text: String)

    /** Развёрнутые строки с номерами: продолжение (CRLF и пробел или таб) клеится к предыдущей строке. Пустые пропускаются. */
    fun numbered(text: String): List<Numbered> {
        val out = ArrayList<Numbered>()
        val sb = StringBuilder()
        var number = 1
        var start = 1
        var overflow = false
        var i = 0
        val n = text.length
        while (i < n && out.size < MAX_LINES) {
            val c = text[i]
            if (c == '\r' || c == '\n') {
                val next = if (c == '\r' && i + 1 < n && text[i + 1] == '\n') i + 2 else i + 1
                number++
                if (next < n && (text[next] == ' ' || text[next] == '\t')) {
                    i = next + 1
                    continue
                }
                if (sb.isNotEmpty()) out += Numbered(start, sb.toString())
                sb.setLength(0)
                overflow = false
                start = number
                i = next
                continue
            }
            if (!overflow) {
                sb.append(c)
                if (sb.length >= MAX_LINE_CHARS) overflow = true
            }
            i++
        }
        if (sb.isNotEmpty() && out.size < MAX_LINES) out += Numbered(start, sb.toString())
        return out
    }

    fun unfold(text: String): List<String> = numbered(text).map { it.text }

    /** Разобрать строку `ИМЯ;ПАРАМЕТР=значение:значение`. Параметр в кавычках может содержать `;` и `:`. null — строки нет (нет двоеточия). */
    fun parseLine(line: String): IcsLine? {
        var quoted = false
        var colon = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') quoted = !quoted else if (c == ':' && !quoted) {
                colon = i
                break
            }
        }
        if (colon <= 0) return null
        val parts = split(line.substring(0, colon), ';')
        val name = parts[0].trim().uppercase(Locale.ROOT)
        if (name.isEmpty()) return null
        val params = HashMap<String, String>()
        for ((index, part) in parts.withIndex()) {
            if (index == 0) continue
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val value = part.substring(eq + 1).trim().removeSurrounding("\"")
            params.putIfAbsent(part.substring(0, eq).trim().uppercase(Locale.ROOT), value)
        }
        return IcsLine(name, params, line.substring(colon + 1))
    }

    /** Разделить [text] по [separator], не трогая разделители внутри кавычек. */
    fun split(text: String, separator: Char): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        for (c in text) {
            when {
                c == '"' -> {
                    quoted = !quoted
                    sb.append(c)
                }
                c == separator && !quoted -> {
                    out += sb.toString()
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
        }
        out += sb.toString()
        return out
    }

    /** Текст по значению свойства (RFC 5545, 3.3.11): `\\`, `\;`, `\,`, `\n` (`\N`) — перевод строки. Чужой обратный косой черты — как есть. */
    fun unescape(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) {
                out.append(c)
                i++
                continue
            }
            when (val next = text[i + 1]) {
                'n', 'N' -> out.append('\n')
                '\\', ';', ',' -> out.append(next)
                else -> out.append(c).append(next)
            }
            i += 2
        }
        return out.toString()
    }

    fun escape(text: String): String = buildString(text.length + 16) {
        for (c in text) {
            when (c) {
                '\\' -> append("\\\\")
                ';' -> append("\\;")
                ',' -> append("\\,")
                '\n' -> append("\\n")
                '\r' -> Unit
                else -> append(c)
            }
        }
    }

    /** Значения через запятую (`CATEGORIES`): запятая внутри значения экранирована («\,») и разделитель не разрывает. */
    fun list(value: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                // Экранированная пара остаётся как есть — её разбирает [unescape].
                sb.append(c).append(value[i + 1])
                i += 2
                continue
            }
            if (c == ',') {
                out += sb.toString()
                sb.setLength(0)
            } else {
                sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out.map { unescape(it).trim() }.filter { it.isNotEmpty() }
    }

    /** Строка файла целиком — со свёрткой, без CRLF в конце. Значение уже готово (текст — через [escape]). */
    fun line(name: String, value: String, vararg params: Pair<String, String>): String =
        fold(name + params.joinToString("") { ";${it.first}=${it.second}" } + ":" + value)

    /** Строка текстового свойства: значение экранировано. */
    fun text(name: String, value: String, vararg params: Pair<String, String>): String = line(name, escape(value), *params)

    /** Свёртка по [MAX_LINE_OCTETS] октетам (RFC 5545, 3.1): продолжение — CRLF и пробел, знак UTF-8 не разрезается. */
    fun fold(line: String): String {
        val out = StringBuilder(line.length + line.length / 8 + 8)
        var used = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val width = when (cp) {
                in 0x0000..0x007F -> 1
                in 0x0080..0x07FF -> 2
                in 0x0800..0xFFFF -> 3
                else -> 4
            }
            // Пробел продолжения тоже считается в лимите строки.
            if (used + width > MAX_LINE_OCTETS) {
                out.append(CRLF).append(' ')
                used = 1
            }
            out.appendCodePoint(cp)
            used += width
            i += Character.charCount(cp)
        }
        return out.toString()
    }

    fun formatDay(day: Long): String = LocalDate.ofEpochDay(day).format(DAY_FORMAT)

    /** Момент времени в UTC: `20261104T090500Z`. */
    fun formatInstant(millis: Long): String = UTC_FORMAT.format(Instant.ofEpochMilli(millis))

    private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)
    private val DATE_TIME = Regex("""(\d{4})(\d{2})(\d{2})(?:T(\d{2})(\d{2})(\d{2})(Z|[+-]\d{2}:?\d{2})?)?""")

    /** Дата-время (RFC 5545, 3.3.4–3.3.5): `20260714`, `20260714T090000`, `…Z`, с нестандартным смещением `+0300`; `VALUE=DATE` — вся дата. null — не дата. */
    fun parseDate(value: String, params: Map<String, String> = emptyMap()): IcsDate? {
        val v = value.trim()
        val m = DATE_TIME.matchEntire(v) ?: return null
        val date = runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull() ?: return null
        val hour = m.groups[4]
        // Имена параметров сравниваются без регистра: из файла они приходят уже заглавными, вручную собранные — как угодно.
        if (hour == null || params.entries.any { it.key.equals("VALUE", ignoreCase = true) && it.value.equals("DATE", ignoreCase = true) }) {
            return IcsDate(date.atStartOfDay(), allDay = true)
        }
        val time = runCatching { LocalTime.of(hour.value!!.toInt(), m.groupValues[5].toInt(), m.groupValues[6].toInt()) }.getOrNull() ?: return null
        val local = LocalDateTime.of(date, time)
        val zone = m.groupValues[7]
        if (zone.isEmpty()) return IcsDate(local, allDay = false)
        if (zone == "Z") return IcsDate(local, allDay = false, utc = true)
        val offset = runCatching {
            val sign = if (zone[0] == '-') -1 else 1
            val digits = zone.drop(1).replace(":", "")
            ZoneOffset.ofHoursMinutes(sign * digits.take(2).toInt(), sign * digits.drop(2).toInt())
        }.getOrNull()
        return if (offset == null) IcsDate(local, allDay = false) else IcsDate(local, allDay = false, offset = offset)
    }

    private val WEEKDAYS = listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA")

    /** День недели из `BYDAY` (`MO`, `SU` — воскресенье первым, как в iCalendar); с порядковым номером (`2TU`, `-1SU`) — не простой день, null. */
    fun dayOfWeek(token: String): java.time.DayOfWeek? {
        val t = token.trim().uppercase(Locale.ROOT)
        val index = WEEKDAYS.indexOf(t)
        // DayOfWeek нумерует дни с понедельника: SU — седьмой, MO — первый.
        return if (t.length == 2 && index >= 0) java.time.DayOfWeek.of(if (index == 0) 7 else index) else null
    }

    private val RRULE_PARTS = Regex("""([A-Z]+)=([^;]*)""")

    /** `FREQ=WEEKLY;BYDAY=MO,WE` (с `RRULE:` или без). null — `FREQ` нет или правило не разобранось. */
    fun parseRrule(text: String): IcsRule? {
        val t = text.trim().removePrefix("RRULE:").removePrefix("rrule:")
        val parts = RRULE_PARTS.findAll(t.uppercase(Locale.ROOT)).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val freq = parts.firstOrNull { it.first == "FREQ" }?.second?.takeIf { it.isNotEmpty() } ?: return null
        var other = false
        var interval = 1
        var count: Int? = null
        var until: String? = null
        val byDay = ArrayList<String>()
        val byMonthDay = ArrayList<Int>()
        val byMonth = ArrayList<Int>()
        val bySetpos = ArrayList<Int>()
        for ((key, value) in parts) {
            when (key) {
                "FREQ" -> Unit
                "INTERVAL" -> value.toIntOrNull()?.takeIf { it >= 1 }?.let { interval = it } ?: run { other = true }
                "COUNT" -> value.toIntOrNull()?.let { count = it } ?: run { other = true }
                "UNTIL" -> until = value
                "BYDAY" -> value.split(',').filter { it.isNotEmpty() }.forEach { byDay += it }
                "BYMONTHDAY" -> value.split(',').mapNotNullToInt().forEach { byMonthDay += it }
                "BYMONTH" -> value.split(',').mapNotNullToInt().forEach { byMonth += it }
                "BYSETPOS" -> value.split(',').mapNotNullToInt().forEach { bySetpos += it }
                // WKST — с какого дня начинается неделя; для правил без интервалов и порядковых дней оно ничего не меняет.
                "WKST" -> Unit
                else -> other = true
            }
        }
        if (parts.any { it.second.isEmpty() && it.first != "UNTIL" }) other = true
        return IcsRule(freq, interval, count, until, byDay, byMonthDay, byMonth, bySetpos, other, text.trim())
    }

    private fun List<String>.mapNotNullToInt(): List<Int> = mapNotNull { it.trim().toIntOrNull() }
}
