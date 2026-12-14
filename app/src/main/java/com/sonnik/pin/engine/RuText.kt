package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.LocalDate

/** Русские подписи дат и чисел — чистые функции, чтобы проверять их тестами. */
object RuText {
    private val MONTHS_GENITIVE = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )

    private val WEEKDAYS_SHORT = mapOf(
        DayOfWeek.MONDAY to "пн", DayOfWeek.TUESDAY to "вт", DayOfWeek.WEDNESDAY to "ср",
        DayOfWeek.THURSDAY to "чт", DayOfWeek.FRIDAY to "пт", DayOfWeek.SATURDAY to "сб", DayOfWeek.SUNDAY to "вс",
    )

    /** Форма слова для числа: plural(5, "раз", "раза", "раз"). */
    fun plural(n: Long, one: String, few: String, many: String): String {
        val abs = kotlin.math.abs(n)
        val mod100 = abs % 100
        val mod10 = abs % 10
        return when {
            mod100 in 11..14 -> many
            mod10 == 1L -> one
            mod10 in 2..4 -> few
            else -> many
        }
    }

    fun plural(n: Int, one: String, few: String, many: String): String = plural(n.toLong(), one, few, many)

    /** «перенесено 3 раза». */
    fun rollovers(n: Int): String = "перенесено $n ${plural(n, "раз", "раза", "раз")}"

    /** «7 ноября», с годом, если он не совпадает с годом [today]. */
    fun date(day: Long, today: Long): String {
        val d = LocalDate.ofEpochDay(day)
        return dayMonth(d.dayOfMonth, d.monthValue) + if (d.year == LocalDate.ofEpochDay(today).year) "" else " ${d.year}"
    }

    /** «7 ноября 2026» — с годом всегда: для листа бумаги, который живёт дольше экрана. */
    fun dateWithYear(day: Long): String {
        val d = LocalDate.ofEpochDay(day)
        return "${dayMonth(d.dayOfMonth, d.monthValue)} ${d.year}"
    }

    /** «сегодня», «завтра», «вчера», «пт, 7 ноября». */
    fun relativeDay(day: Long, today: Long): String = when (day - today) {
        0L -> "сегодня"
        1L -> "завтра"
        2L -> "послезавтра"
        -1L -> "вчера"
        else -> "${WEEKDAYS_SHORT.getValue(LocalDate.ofEpochDay(day).dayOfWeek)}, ${date(day, today)}"
    }

    /** Как [relativeDay], но у «завтра» и «послезавтра» — ещё и дата: «завтра, 2 ноября». */
    fun relativeDayWithDate(day: Long, today: Long): String = when (day - today) {
        1L, 2L -> "${relativeDay(day, today)}, ${date(day, today)}"
        else -> relativeDay(day, today)
    }

    /** «09:05». Цифры — всегда обычные: строка уходит в .md-файл, а `format` без локали в арабской даёт другие цифры. */
    fun time(minutes: Int): String = String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    /** Год, который принимается в дате: поле на телефоне, поле Windows и быстрое добавление — одно правило. */
    const val MIN_YEAR = 1900
    const val MAX_YEAR = 2100

    fun yearAllowed(year: Int): Boolean = year in MIN_YEAR..MAX_YEAR

    /**
     * Имена — в нормальной форме Unicode (NFC): одна и та же буква может быть записана одним знаком или знаком и
     * ударением, и такие два имени не совпадают ни при поиске, ни при переименовании. Импорт с iPhone приносит второе.
     */
    fun nfc(s: String): String = if (NeedsNfc.containsMatchIn(s)) java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC) else s

    /**
     * Первые [max] знаков, но суррогатную пару (эмодзи, редкие иероглифы — два знака UTF-16) не режет: одинокий старший
     * суррогат на конце имени файла или присланного текста превращается в «?».
     */
    fun cut(s: String, max: Int): String {
        if (max <= 0) return ""
        if (s.length <= max) return s
        val end = if (s[max - 1].isHighSurrogate()) max - 1 else max
        return s.substring(0, end)
    }

    /**
     * Первые [n] символов — по кодовым точкам, а не по UTF-16-единицам: символ вне BMP (эмодзи, «𝐀») состоит из двух
     * `Char`, и `take(n)` резал его пополам. Непарный суррогат в конце не трогается.
     */
    fun takeCodePoints(s: String, n: Int): String {
        var end = 0
        var left = n
        while (end < s.length && left > 0) {
            end += if (Character.isHighSurrogate(s[end]) && end + 1 < s.length && Character.isLowSurrogate(s[end + 1])) 2 else 1
            left--
        }
        return s.substring(0, end)
    }

    /** Быстрая проверка: символы, которые могут отличаться в NFC/NFD (латиница с диакритикой, комбинирующие знаки). */
    private val NeedsNfc = Regex("""[\u00C0-\u024F\u0300-\u036F]""")

    /** Число и месяц с необязательным годом: «05.03», «5.3.1996», «05/03/96» не принимается (год — 4 цифры). */
    data class DayMonth(val day: Int, val month: Int, val year: Int?)

    fun parseDayMonth(text: String): DayMonth? {
        val m = Regex("""\s*(\d{1,2})[./-](\d{1,2})(?:[./-](\d{4}))?\s*""").matchEntire(text) ?: return null
        val day = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val year = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
        if (month !in 1..12 || day < 1 || day > java.time.Month.of(month).maxLength()) return null
        if (year != null && !yearAllowed(year)) return null
        if (year != null && runCatching { LocalDate.of(year, month, day) }.isFailure) return null
        return DayMonth(day, month, year)
    }

    /** Цифры даты «05031996» → «05.03.1996» (точки ставятся сами по мере ввода). */
    fun dateFromDigits(digits: String): String {
        val d = digits.filter(Char::isDigit).take(8)
        return buildString {
            d.forEachIndexed { i, c ->
                if (i == 2 || i == 4) append('.')
                append(c)
            }
        }
    }

    fun formatDayMonth(day: Int, month: Int, year: Int?): String =
        "%02d.%02d".format(day, month) + (year?.let { ".$it" } ?: "")

    /** «5 марта». */
    fun dayMonth(day: Int, month: Int): String = "$day ${MONTHS_GENITIVE[month - 1]}"

    /** «Воскресенье, 1 ноября» — заголовок экрана «Сегодня»; с [year] — ещё и год, для печати. */
    fun headline(day: Long, year: Boolean = false): String {
        val d = LocalDate.ofEpochDay(day)
        val weekday = when (d.dayOfWeek) {
            DayOfWeek.MONDAY -> "Понедельник"
            DayOfWeek.TUESDAY -> "Вторник"
            DayOfWeek.WEDNESDAY -> "Среда"
            DayOfWeek.THURSDAY -> "Четверг"
            DayOfWeek.FRIDAY -> "Пятница"
            DayOfWeek.SATURDAY -> "Суббота"
            else -> "Воскресенье"
        }
        return "$weekday, ${dayMonth(d.dayOfMonth, d.monthValue)}" + if (year) " ${d.year}" else ""
    }
}
