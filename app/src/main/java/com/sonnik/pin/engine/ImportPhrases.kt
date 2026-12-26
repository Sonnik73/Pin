package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

/**
 * Даты и повторы словами — как их пишет Todoist в столбец `DATE` (и TickTick текстом в повторе): «Nov 19», «19 нояб.»,
 * «tomorrow at 9am», «in 6 days», «every! 3 days», «every mon, fri at 20:00». Английский и русский. Месяцы и дни недели —
 * у java.time (второго словаря не нужно), «сегодня» и «завтра» — те же слова, что показывает [RuText.relativeDay].
 */
internal object ImportPhrases {
    // Слова русского синтаксиса дат — началами слов: «каждый», «каждую», «каждые» — одно «кажд».
    private const val RU_EVERY = "кажд"
    private const val RU_DAILY = "ежедневно"

    /** Начала слова «день»: в косвенных падежах «дн-» («каждые 3 дня»), в именительном «ден-» («каждый день»). */
    private const val RU_DAYS = "дн,ден"
    private val RU_DAY: List<String> = RU_DAYS.split(',')
    private const val RU_WEEK = "недел"
    private const val RU_MONTH = "месяц"
    private const val RU_YEAR = "год"
    private const val RU_YEARS = "лет"
    private const val RU_IN = "через"
    private const val RU_AGO = "назад"
    private const val RU_LAST = "последн"
    private const val RU_WEEKDAY = "будн"
    private const val RU_WEEKEND = "выходн"
    private const val RU_WORKING = "рабоч"

    private val RUSSIAN: Locale = Locale.forLanguageTag("ru")

    /** Для каждого месяца — три написания: русское в дате («января»), русское само по себе («январь»), английское. */
    private val MONTHS: List<List<String>> = Month.entries.map { m ->
        listOf(m.getDisplayName(TextStyle.FULL, RUSSIAN), m.getDisplayName(TextStyle.FULL_STANDALONE, RUSSIAN), m.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
            .map { it.lowercase(Locale.ROOT) }
    }

    /** Для каждого дня недели: русское полное и краткое, английское полное и краткое. */
    private val WEEKDAYS: List<Pair<DayOfWeek, List<String>>> = DayOfWeek.entries.map { d ->
        d to listOf(
            d.getDisplayName(TextStyle.FULL, RUSSIAN), d.getDisplayName(TextStyle.SHORT, RUSSIAN),
            d.getDisplayName(TextStyle.FULL, Locale.ENGLISH), d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
        ).map { it.lowercase(Locale.ROOT) }
    }

    /**
     * «сегодня», «завтра»… → на сколько дней вперёд. Русские — те же слова, что показывает само приложение, — но всегда
     * русские: словарь узнаёт слова чужого файла и при английском интерфейсе (тогда [RuText.relativeDay] без явного языка
     * даёт английские слова).
     */
    internal fun dayWords(): Map<String, Long> = buildMap {
        put("today", 0L)
        put("tomorrow", 1L)
        put("yesterday", -1L)
        put("day after tomorrow", 2L)
        for (offset in listOf(-1L, 0L, 1L, 2L)) put(RuText.relativeDay(offset, 0L, Lang.RU).lowercase(Locale.ROOT), offset)
    }

    private val DAY_WORDS: Map<String, Long> by lazy { dayWords() }

    private val ONE_WORDS = listOf("a", "an", "one")
    private val SPLIT = Regex("""[\s,;()—–]+""")
    private val NUMBER = Regex("""(\d{1,4})(?:-?\p{L}{1,3})?""")
    private val CLOCK = Regex("""(\d{1,2})(?::(\d{2}))?(?::(\d{2}))?(am|pm)?""")
    private val ISO = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?:[T ](\d{1,2}):(\d{2})(?::(\d{2}))?(?:[.,]\d+)?\s*(Z|[+-]\d{2}:?\d{2})?)?""")

    private enum class Unit { DAY, WEEK, MONTH, YEAR }

    class Dated(val day: Long, val time: Int?)

    /** Правило повтора; [rule] = null — повтор написан, но в правило Pin не переводится («every month» без даты, «every quarter»). */
    class Repeat(val rule: RepeatRule?, val time: Int?)

    private fun tokens(text: String): List<String> =
        text.lowercase(Locale.ROOT).split(SPLIT).map { it.trimEnd('.', '!') }.filter { it.isNotEmpty() }

    private fun local(year: Int, month: Int, day: Int): LocalDate? = runCatching { LocalDate.of(year, month, day) }.getOrNull()

    /** Месяц словом-началом («nov», «нояб», «sept»); null — не месяц. */
    private fun month(token: String): Int? {
        if (token.length < 3) return null
        val index = MONTHS.indexOfFirst { forms -> forms.any { it.startsWith(token) } }
        return if (index >= 0) index + 1 else null
    }

    /** День недели словом: «mon», «monday», «пн», «понедельник», «среду» (винительный падеж — те же три буквы). */
    private fun weekday(token: String): DayOfWeek? {
        for ((day, forms) in WEEKDAYS) {
            if (forms.contains(token)) return day
            if (token.length >= 3 && (forms[0].startsWith(token) || forms[2].startsWith(token) || token.take(3) == forms[0].take(3))) return day
        }
        return null
    }

    private fun unit(token: String): Unit? = when {
        isDayWord(token) -> Unit.DAY
        token.startsWith("week") || token.startsWith(RU_WEEK) -> Unit.WEEK
        token.startsWith("month") || token.startsWith(RU_MONTH) -> Unit.MONTH
        token.startsWith("year") || token.startsWith(RU_YEAR) || token.startsWith(RU_YEARS) -> Unit.YEAR
        else -> null
    }

    private fun isDayWord(token: String?): Boolean =
        token != null && (token.startsWith("day") || RU_DAY.any { token.startsWith(it) })

    /** «15», «15th», «2nd», «15-е», «15й»; не время («9am»). */
    private fun number(token: String): Int? {
        if (token.endsWith("am") || token.endsWith("pm")) return null
        return NUMBER.matchEntire(token)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Год для даты без года: ближайшая к [today] — выгрузку делают обычно незадолго до импорта. */
    private fun nearest(month: Int, day: Int, today: LocalDate): LocalDate? {
        var best: LocalDate? = null
        for (year in today.year - 1..today.year + 2) {
            if (!RuText.yearAllowed(year)) continue
            val date = local(year, month, day) ?: continue
            if (best == null || kotlin.math.abs(date.toEpochDay() - today.toEpochDay()) < kotlin.math.abs(best.toEpochDay() - today.toEpochDay())) best = date
        }
        return best
    }

    private fun offset(text: String): ZoneOffset? = runCatching {
        val sign = if (text[0] == '-') -1 else 1
        val digits = text.drop(1).replace(":", "")
        ZoneOffset.ofHoursMinutes(sign * digits.take(2).toInt(), sign * digits.drop(2).toInt())
    }.getOrNull()

    /** «9:30», «9am», «12pm», «noon», «midnight»; [dayPart] — «am»/«pm» отдельным словом. null — не время. */
    private fun ofClock(text: String, dayPart: String?): Int? {
        val m = CLOCK.matchEntire(text) ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        when (m.groupValues[4].ifEmpty { dayPart ?: "" }) {
            "am" -> if (hour == 12) hour = 0
            "pm" -> if (hour != 12) hour += 12
        }
        return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
    }

    private class Time(val minutes: Int?, val ok: Boolean)

    /** Время в хвосте фразы: «at 9am», «@ 13:00», «в 18» (предлог в один знак), «17:00». Пусто — времени нет. */
    private fun clock(tokens: List<String>): Time {
        if (tokens.isEmpty()) return Time(null, true)
        val prep = tokens[0] == "at" || tokens[0] == "@" || (tokens[0].length == 1 && tokens[0][0].isLetter() && tokens.size > 1)
        val rest = tokens.drop(if (prep) 1 else 0)
        val one = rest.getOrNull(0)
        val two = rest.getOrNull(1)
        val minutes: Int? = when {
            one == null -> if (prep) -1 else null
            one == "noon" -> 12 * 60
            one == "midnight" -> 0
            rest.size == 1 -> ofClock(one, null)?.takeIf { ':' in one || one.endsWith("am") || one.endsWith("pm") || prep }
            rest.size == 2 && (two == "am" || two == "pm") -> ofClock(one, two)
            else -> -1
        }
        if (minutes == null) return Time(null, true)
        return if (minutes >= 0) Time(minutes, true) else Time(null, false)
    }

    /**
     * Дата словами или цифрами: «2026-05-01», «Nov 19», «19 нояб. 2026», «today at 11:00», «tomorrow at 9am», «in 6 days»,
     * «3 days ago», «next monday», «понедельник». Относительные слова — от [today]; время со смещением или `Z` пересчитывается
     * в [zone]. null — не похоже на дату («when it stops raining»).
     */
    fun date(text: String, today: LocalDate, zone: ZoneId): Dated? {
        val s = text.trim()
        if (s.isEmpty()) return null
        ISO.matchEntire(s)?.let { m ->
            val day = local(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) ?: return null
            val at = LocalDateTime.of(day, LocalTime.MIDNIGHT)
            if (m.groupValues[4].isEmpty()) return Dated(day.toEpochDay(), null)
            val time = runCatching { LocalTime.of(m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].ifEmpty { "0" }.toInt()) }.getOrNull() ?: return null
            val moment = at.with(time)
            val zoneText = m.groupValues[7]
            val shown = when {
                zoneText.isEmpty() -> moment
                zoneText.equals("Z", ignoreCase = true) -> LocalDateTime.ofInstant(moment.toInstant(ZoneOffset.UTC), zone)
                else -> offset(zoneText)?.let { LocalDateTime.ofInstant(moment.toInstant(it), zone) } ?: return null
            }
            return Dated(shown.toLocalDate().toEpochDay(), shown.hour * 60 + shown.minute)
        }
        var words = tokens(s)
        if (words.isEmpty()) return null
        var date: LocalDate? = null
        var i = 0
        // «today», «day after tomorrow», «сегодня», «послезавтра» — длиннее раньше.
        for (len in minOf(3, words.size) downTo 1) {
            val shift = DAY_WORDS[words.take(len).joinToString(" ")] ?: continue
            date = today.plusDays(shift)
            i = len
            break
        }
        if (date == null) {
            // «in 6 days», «3 days ago», «через 2 недели».
            var sign = 1
            if (words.last() == "ago" || words.last() == RU_AGO) {
                sign = -1
                words = words.dropLast(1)
            }
            val from = if (words.firstOrNull() == "in" || words.firstOrNull() == RU_IN) 1 else 0
            // Индекс в списке слов: у indexOfLast по диапазону вернулась бы позиция внутри диапазона, а не сам индекс.
            val unitAt = (from until words.size).lastOrNull { unit(words[it]) != null } ?: -1
            if (unitAt >= from) {
                val count = if (unitAt > from) number(words[unitAt - 1]) ?: ONE_WORDS.indexOf(words[unitAt - 1]).takeIf { it >= 0 }?.let { 1 } else 1
                if (count != null && count in 1..366) {
                    val n = sign * count.toLong()
                    date = when (unit(words[unitAt])) {
                        Unit.DAY -> today.plusDays(n)
                        Unit.WEEK -> today.plusWeeks(n)
                        Unit.MONTH -> today.plusMonths(n)
                        Unit.YEAR -> today.plusYears(n)
                        // Устройство найдено условием выше — ветка только для полноты.
                        null -> null
                    }
                    i = unitAt + 1
                }
            }
        }
        if (date == null && words.isNotEmpty()) {
            // «monday» — ближайший такой день (сегодня тоже считается), «next monday» — в следующей неделе.
            val next = words[0] == "next"
            val preposition = words[0].length == 1 && words[0][0].isLetter() && words.size > 1
            val at = if (next || preposition) 1 else 0
            words.getOrNull(at)?.let(::weekday)?.let { day ->
                var shift = (day.value - today.dayOfWeek.value + 7) % 7
                if (next && shift == 0) shift = 7
                date = today.plusDays(shift.toLong())
                i = at + 1
            }
        }
        if (date == null && words.size >= 2) {
            // «19 Nov», «Nov 19», «19 нояб.» — с годом («Nov 19 2026») или без.
            val firstDay = number(words[0])?.takeIf { it in 1..31 }
            val secondDay = number(words[1])?.takeIf { it in 1..31 }
            val monthAfter = month(words[1])
            val monthBefore = month(words[0])
            val monthDay = when {
                firstDay != null && monthAfter != null -> monthAfter to firstDay
                monthBefore != null && secondDay != null -> monthBefore to secondDay
                else -> null
            }
            if (monthDay != null) {
                i = 2
                // Год написан явно, но вне предела приложения, — это не дата (опечатка), а не «ближайший такой год».
                val written = words.getOrNull(i)?.takeIf { it.length == 4 }?.toIntOrNull()
                if (written != null && !RuText.yearAllowed(written)) return null
                val year = written
                if (year != null) i++
                date = year?.let { local(it, monthDay.first, monthDay.second) } ?: nearest(monthDay.first, monthDay.second, today)
            }
        }
        val found = date ?: return null
        val time = clock(words.drop(i))
        return if (time.ok) Dated(found.toEpochDay(), time.minutes) else null
    }

    /**
     * Повтор словами: null — это не повтор вовсе («Nov 19», «tomorrow»). [anchor] — день задачи, когда он известен (TickTick):
     * без него «every month» не знает, какого числа, и не переводится. «every» и «every!» («after») для Pin одно и то же:
     * следующий повтор у Pin всегда после выполнения.
     */
    fun repeat(text: String, anchor: LocalDate?): Repeat? {
        val t = tokens(text)
        val first = t.firstOrNull() ?: return null
        val every = first == "every" || first == "ev" || first == "each" || first == "after" || first.startsWith(RU_EVERY)
        if (!every && first != "daily" && first != "everyday" && first != RU_DAILY) return null
        if (!every) return Repeat(RepeatRule.Daily, null)
        val rest = t.drop(1)
        val (rule, used) = frequency(rest, anchor)
        if (used == 0) return Repeat(null, null)
        val time = clock(rest.drop(used))
        return if (time.ok) Repeat(rule, time.minutes) else Repeat(null, null)
    }

    private fun yearly(month: Int, day: Int): RepeatRule.Yearly? = runCatching { RepeatRule.Yearly(month, day) }.getOrNull()

    /** Частота повторяющейся фразы: правило (null — не переводится) и сколько слов оно заняло (0 — частота не понята). */
    private fun frequency(rest: List<String>, anchor: LocalDate?): Pair<RepeatRule?, Int> {
        val first = rest.firstOrNull() ?: return null to 0
        val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        // «mon», «mon, fri», «понедельник» — дни недели, пока читаются.
        val days = LinkedHashSet<DayOfWeek>()
        var j = 0
        while (j < rest.size) {
            val day = weekday(rest[j]) ?: break
            days += day
            j++
            if (rest.getOrNull(j) == "and") j++
        }
        if (days.isNotEmpty()) return RepeatRule.Weekly(days) to j
        fun afterDay(k: Int): Int = if (isDayWord(rest.getOrNull(k))) k + 1 else k
        when {
            first.startsWith("weekday") || first.startsWith("workday") || first.startsWith(RU_WEEKDAY) -> return RepeatRule.Weekly(weekdays) to afterDay(1)
            first == "working" && rest.getOrNull(1)?.startsWith("day") == true -> return RepeatRule.Weekly(weekdays) to 2
            first.startsWith(RU_WORKING) -> return RepeatRule.Weekly(weekdays) to afterDay(1)
            first.startsWith("weekend") || first.startsWith(RU_WEEKEND) -> return RepeatRule.Weekly(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) to 1
        }
        if (first == "last" || first.startsWith(RU_LAST)) {
            // «последний день месяца»; «last friday», «последняя пятница» Pin не умеет
            var k = 1
            if (!isDayWord(rest.getOrNull(k))) return null to 1
            k++
            while (rest.getOrNull(k) == "of" || rest.getOrNull(k) == "the") k++
            if (rest.getOrNull(k)?.let(::unit) == Unit.MONTH) k++
            return RepeatRule.Monthly(null) to k
        }
        if (rest.size >= 2) {
            // раз в год: «14 jan», «jan 14», «8 марта»
            val yearDay = number(rest[1])?.takeIf { it in 1..31 }?.let { d -> month(first)?.let { m -> yearly(m, d) } }
            val dayYear = number(first)?.takeIf { it in 1..31 }?.let { d -> month(rest[1])?.let { m -> yearly(m, d) } }
            if (yearDay != null) return yearDay to 2
            if (dayYear != null) return dayYear to 2
        }
        if (first == "other") {
            // «every other day» — через день
            return when (rest.getOrNull(1)?.let(::unit)) {
                Unit.DAY -> RepeatRule.EveryNDays(2) to 2
                Unit.WEEK -> RepeatRule.EveryNDays(14) to 2
                else -> null to 1
            }
        }
        var k = 0
        var count: Int? = null
        number(first)?.let { count = it; k = 1 }
        val n = count
        val u = rest.getOrNull(k)?.let(::unit)
        if (u == null) {
            // одно число — «every 15»: 15-е число каждого месяца; с хвостом («2nd friday») — не переводится
            val only = rest.size == 1
            return (if (only) n?.takeIf { it in 1..31 }?.let { RepeatRule.Monthly(it) } else null) to (if (only) 1 else 0)
        }
        k++
        val rule: RepeatRule? = when (u) {
            // «every week» без даты — те же семь дней: день недели выгрузка не сохранила.
            Unit.DAY -> if (n == null || n == 1) RepeatRule.Daily else n.takeIf { it in 2..10_000 }?.let { RepeatRule.EveryNDays(it) }
            Unit.WEEK -> when {
                n == null || n == 1 -> anchor?.let { RepeatRule.Weekly(setOf(it.dayOfWeek)) } ?: RepeatRule.EveryNDays(7)
                n in 2..520 -> RepeatRule.EveryNDays(7 * n)
                else -> null
            }
            Unit.MONTH -> when {
                n == null || n == 1 -> anchor?.let { RepeatRule.Monthly(it.dayOfMonth) }
                n in 2..31 -> RepeatRule.Monthly(n)
                else -> null
            }
            Unit.YEAR -> if (n == null || n == 1) anchor?.let { RepeatRule.Yearly(it.monthValue, it.dayOfMonth) } else null
        }
        return rule to k
    }
}
