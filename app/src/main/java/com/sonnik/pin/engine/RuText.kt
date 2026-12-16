package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * Подписи дат и чисел — чистые функции, чтобы проверять их тестами. Русский — основной: по-русски вывод тот же, что написан
 * в коде. При английском интерфейсе ([Strings.lang] или явный [lang]) те же функции дают английский текст, и порядок слов
 * английский: «8 марта» → «March 8», «пн» → «Mon».
 */
object RuText {
    /**
     * Английские формы для троек [plural]: «единственное|множественное». Ключ — русская тройка через «|».
     * `RuTextPluralTableTest` читает исходники и требует, чтобы каждая тройка, написанная в вызове `RuText.plural(…)`,
     * была здесь — иначе по-английски в тексте оставалось бы русское слово.
     */
    private val ENGLISH_FORMS: Map<String, String> = mapOf(
        "день|дня|дней" to "day|days",
        "задача|задачи|задач" to "task|tasks",
        "запись|записи|записей" to "entry|entries",
        "год|года|лет" to "year|years",
        "месяц|месяца|месяцев" to "month|months",
        "период|периода|периодов" to "period|periods",
        "событие|события|событий" to "single date|single dates",
        "пункт|пункта|пунктов" to "item|items",
        "пункта|пунктов|пунктов" to "item|items",
        "раз|раза|раз" to "time|times",
        "минуту|минуты|минут" to "minute|minutes",
        "час|часа|часов" to "hour|hours",
        "важная|важные|важных" to "important|important",
        "перенесена|перенесены|перенесено" to "overdue|overdue",
        "список|списка|списков" to "list|lists",
        "которую|которые|которые" to "which|which",
    )

    /** Английские формы тройки «одна | несколько | много»: единственное и множественное; null — тройки нет в таблице. */
    internal fun englishForms(one: String, few: String, many: String): Pair<String, String>? =
        ENGLISH_FORMS["$one|$few|$many"]?.split('|')?.let { it[0] to it[1] }

    /**
     * Форма слова для числа: plural(5, "раз", "раза", "раз"). По-русски — по правилам склонения (11–14 и всё, что кончается
     * на 0, 5–9, — третья форма). По-английски вызовы те же, а форму даёт таблица [ENGLISH_FORMS]: 1 — единственное число,
     * всё остальное (и 0, и 11) — множественное. Тройки, которой в таблице нет, склоняется по-русски, как и прежде.
     */
    fun plural(n: Long, one: String, few: String, many: String): String {
        val abs = kotlin.math.abs(n)
        if (Strings.lang == Lang.EN) {
            val forms = englishForms(one, few, many)
            if (forms != null) return if (abs == 1L) forms.first else forms.second
        }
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

    /** «перенесено 3 раза»; по-английски — «carried over 3 times». */
    fun rollovers(n: Int): String = tr("перенесено {0} {1}", n, plural(n, "раз", "раза", "раз"))

    /** «7 ноября», с годом, если он не совпадает с годом [today]. */
    fun date(day: Long, today: Long, lang: Lang = Strings.lang): String {
        val d = LocalDate.ofEpochDay(day)
        return if (d.year == LocalDate.ofEpochDay(today).year) dayMonth(d.dayOfMonth, d.monthValue, lang)
        else withYear(dayMonth(d.dayOfMonth, d.monthValue, lang), d.year, lang)
    }

    /** «7 ноября 2026» — с годом всегда: для листа бумаги, который живёт дольше экрана. */
    fun dateWithYear(day: Long, lang: Lang = Strings.lang): String {
        val d = LocalDate.ofEpochDay(day)
        return dayMonthYear(d.dayOfMonth, d.monthValue, d.year, lang)
    }

    /** «сегодня», «завтра», «вчера», «пт, 7 ноября»; по-английски — today, tomorrow, yesterday, «Fri, November 7». */
    fun relativeDay(day: Long, today: Long, lang: Lang = Strings.lang): String = when (day - today) {
        0L -> Strings.tr("сегодня", lang)
        1L -> Strings.tr("завтра", lang)
        2L -> Strings.tr("послезавтра", lang)
        -1L -> Strings.tr("вчера", lang)
        else -> "${weekdayShort(LocalDate.ofEpochDay(day).dayOfWeek, lang)}, ${date(day, today, lang)}"
    }

    /** Как [relativeDay], но у «завтра» и «послезавтра» — ещё и дата: «завтра, 2 ноября». */
    fun relativeDayWithDate(day: Long, today: Long, lang: Lang = Strings.lang): String = when (day - today) {
        1L, 2L -> "${relativeDay(day, today, lang)}, ${date(day, today, lang)}"
        else -> relativeDay(day, today, lang)
    }

    /** «09:05». Цифры — всегда обычные: строка уходит в .md-файл, а `format` без локали в арабской даёт другие цифры. */
    fun time(minutes: Int): String = String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    /**
     * Когда задача выполнена: «выполнено сегодня в 14:32», «выполнено вчера в 09:05», «выполнено 15 декабря в 14:32» (с годом,
     * если он не нынешний). Момент [at] приводится к поясу [zone], его день сравнивается с сегодняшним [today].
     */
    fun done(at: Long, today: Long, zone: ZoneId): String = tr("выполнено {0} в {1}", doneDay(at, today, zone), clock(at, zone))

    /**
     * Момент отметки подпункта рядом с галочкой — короче: сегодня «14:32» (день и так известен), иначе «вчера в 09:05»,
     * «15 декабря в 14:32».
     */
    fun doneTime(at: Long, today: Long, zone: ZoneId): String {
        val day = dayOf(at, zone)
        val time = clock(at, zone)
        return if (day == today) time else doneDay(at, today, zone) + " " + tr("в {0}", time)
    }

    /**
     * Когда добавлен комментарий: той же подписью, что момент отметки подпункта («14:32», «вчера в 09:05»); у записанного
     * без момента ([TaskComment.undated]) — прочерк.
     */
    fun commentedAt(at: Long, today: Long, zone: ZoneId): String = if (at == 0L) "—" else doneTime(at, today, zone)

    /** День момента: сегодня и вчера — словами, дальше — дата. */
    private fun doneDay(at: Long, today: Long, zone: ZoneId): String {
        val day = dayOf(at, zone)
        return if (day == today || day == today - 1) relativeDay(day, today) else date(day, today)
    }

    private fun dayOf(at: Long, zone: ZoneId): Long = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()

    /** «14:32» — по часам пояса [zone] на момент [at]. */
    private fun clock(at: Long, zone: ZoneId): String =
        java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalTime().let { time(it.hour * 60 + it.minute) }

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

    /** Название месяца на языке [lang]: по-русски — родительный падеж («марта»), по-английски — «March». */
    fun monthName(month: Int, lang: Lang = Strings.lang): String = when (month) {
        1 -> Strings.tr("января", lang)
        2 -> Strings.tr("февраля", lang)
        3 -> Strings.tr("марта", lang)
        4 -> Strings.tr("апреля", lang)
        5 -> Strings.tr("мая", lang)
        6 -> Strings.tr("июня", lang)
        7 -> Strings.tr("июля", lang)
        8 -> Strings.tr("августа", lang)
        9 -> Strings.tr("сентября", lang)
        10 -> Strings.tr("октября", lang)
        11 -> Strings.tr("ноября", lang)
        12 -> Strings.tr("декабря", lang)
        // Как и прежде — список из двенадцати названий: месяц вне 1..12 — ошибка вызывающего.
        else -> throw IndexOutOfBoundsException("month: $month")
    }

    /** День недели кратко: «пн», по-английски — «Mon». */
    fun weekdayShort(day: DayOfWeek, lang: Lang = Strings.lang): String = when (day) {
        DayOfWeek.MONDAY -> Strings.tr("пн", lang)
        DayOfWeek.TUESDAY -> Strings.tr("вт", lang)
        DayOfWeek.WEDNESDAY -> Strings.tr("ср", lang)
        DayOfWeek.THURSDAY -> Strings.tr("чт", lang)
        DayOfWeek.FRIDAY -> Strings.tr("пт", lang)
        DayOfWeek.SATURDAY -> Strings.tr("сб", lang)
        DayOfWeek.SUNDAY -> Strings.tr("вс", lang)
    }

    /** День недели полностью, с большой буквы: «Понедельник», по-английски — «Monday». */
    fun weekdayName(day: DayOfWeek, lang: Lang = Strings.lang): String = when (day) {
        DayOfWeek.MONDAY -> Strings.tr("Понедельник", lang)
        DayOfWeek.TUESDAY -> Strings.tr("Вторник", lang)
        DayOfWeek.WEDNESDAY -> Strings.tr("Среда", lang)
        DayOfWeek.THURSDAY -> Strings.tr("Четверг", lang)
        DayOfWeek.FRIDAY -> Strings.tr("Пятница", lang)
        DayOfWeek.SATURDAY -> Strings.tr("Суббота", lang)
        DayOfWeek.SUNDAY -> Strings.tr("Воскресенье", lang)
    }

    /** «5 марта»; по-английски месяц стоит первым: «March 5». */
    fun dayMonth(day: Int, month: Int, lang: Lang = Strings.lang): String =
        if (lang == Lang.EN) "${monthName(month, lang)} $day" else "$day ${monthName(month, lang)}"

    /** «5 марта 1996»; по-английски перед годом запятая: «March 5, 1996». */
    fun dayMonthYear(day: Int, month: Int, year: Int, lang: Lang = Strings.lang): String =
        withYear(dayMonth(day, month, lang), year, lang)

    /** Дни одного месяца подряд: «10–26 ноября»; по-английски месяц впереди: «November 10–26». */
    fun daysOfMonth(first: Int, last: Int, month: Int, lang: Lang = Strings.lang): String =
        if (lang == Lang.EN) "${monthName(month, lang)} $first–$last" else "$first–$last ${monthName(month, lang)}"

    /** Дата с годом: по-русски через пробел («5 марта 1996», «10–26 ноября 2026»), по-английски через запятую («March 5, 1996»). */
    fun withYear(date: String, year: Int, lang: Lang = Strings.lang): String = if (lang == Lang.EN) "$date, $year" else "$date $year"

    /** «Воскресенье, 1 ноября» — заголовок экрана «Сегодня»; с [year] — ещё и год, для печати. */
    fun headline(day: Long, year: Boolean = false, lang: Lang = Strings.lang): String {
        val d = LocalDate.ofEpochDay(day)
        val text = "${weekdayName(d.dayOfWeek, lang)}, ${dayMonth(d.dayOfMonth, d.monthValue, lang)}"
        return if (year) withYear(text, d.year, lang) else text
    }
}
