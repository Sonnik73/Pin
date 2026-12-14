package com.sonnik.pin.engine

import java.time.DayOfWeek
import java.time.LocalDate

/** Задача, разобранная из одной строки. */
data class QuickDraft(
    val title: String,
    val day: Long,
    val timeMinutes: Int? = null,
    val priority: Priority = Priority.NORMAL,
    val tags: List<String> = emptyList(),
    /** Список из «@дом» (как написали; сопоставляется по имени без регистра). */
    val list: String? = null,
    /** Распознанные слова о дате и времени — чтобы показать, как поняли строку. */
    val recognized: List<String> = emptyList(),
)

/**
 * Быстрое добавление одной строкой: «завтра купить хлеб», «в пятницу в 18:30 позвонить маме !», «12 ноября отчёт #работа».
 * Понимает: сегодня/завтра/послезавтра, дни недели, «через N дней/неделю/месяц», «12 ноября [2027]», «12.11[.2027]»,
 * время «в 18», «в 18:30», «18:30», «!» — важная, «#тег». Остальное — название.
 */
object QuickAdd {
    private const val L = """(?<![\p{L}\d])"""
    private const val R = """(?![\p{L}\d])"""

    private val MONTHS = listOf(
        "январ|янв", "феврал|фев", "март|мар", "апрел|апр", "ма[йя]", "июн", "июл", "август|авг",
        "сентябр|сен|сент", "октябр|окт", "ноябр|ноя|нояб", "декабр|дек",
    )

    private val WEEKDAYS = listOf(
        DayOfWeek.MONDAY to "понедельник|пн",
        DayOfWeek.TUESDAY to "вторник|вт",
        DayOfWeek.WEDNESDAY to "сред[ау]|ср",
        DayOfWeek.THURSDAY to "четверг|чт",
        DayOfWeek.FRIDAY to "пятниц[ау]|пт",
        DayOfWeek.SATURDAY to "суббот[ау]|сб",
        DayOfWeek.SUNDAY to "воскресенье|вс",
    )

    /** Необязательный предлог перед датой: «на завтра», «к 12 ноября», «в пятницу». */
    private const val PREP = """(?:(?:на|к|ко|в|во|до)\s+)?"""

    private fun rx(p: String) = Regex(p, setOf(RegexOption.IGNORE_CASE))

    private val TAG = Regex("""(?<=\s)#([\p{L}\d_-]+)""")
    private val LIST = Regex("""(?<=\s)@([\p{L}\d_-]+)""")
    private val IMPORTANT = Regex("""(?<=\s)!{1,3}(?=\s)""")
    private val SPACES = Regex("""\s+""")
    private val MONTH_STARTS = MONTHS.map { Regex("^(?:$it)") }

    /** Дата с месяцем словом: «12 ноября», «1 янв 2027». */
    private val MONTH_ALTERNATIVES = MONTHS.joinToString("|") { "(?:$it)[\\p{L}]*" }

    /**
     * Слова после «в N», из-за которых N — не время: «в 2 экземплярах», «в два раза», «в 3 слоя», «в 5 месяцев».
     * «час» сюда не входит: «в 2 часа» — время.
     */
    private val NOT_TIME = MONTHS.joinToString("|") { "(?:$it)" } +
        "|дн|день|недел|раз|сло|экземпляр|месяц|мес|год|человек|людей|штук|шт|литр|кг|км|см|мм|мин|страниц|стр|руб|процент|%"

    fun parse(input: String, today: Long): QuickDraft {
        var text = " " + input.trim() + " "
        val recognized = ArrayList<String>()
        var day: Long? = null
        var time: Int? = null
        var priority = Priority.NORMAL
        val tags = ArrayList<String>()

        fun take(regex: Regex, handle: (MatchResult) -> Boolean) {
            val m = regex.find(text) ?: return
            if (handle(m)) {
                recognized += m.value.trim()
                text = text.removeRange(m.range).let { " $it " }
            }
        }

        // Теги и важность. Теги собираются за один проход, и строка перечитывается один раз: вырезание по одному писало
        // её заново на каждый тег — тысяча тегов шла квадратично.
        val cuts = ArrayList<IntRange>()
        var from = 0
        while (true) {
            val m = TAG.find(text, from) ?: break
            var end = m.range.last + 1
            tags += m.groupValues[1].lowercase()
            // «#а#б»: когда «#а» вырезан, перед «#б» уже пробел — вырезается и он, как было и раньше.
            while (end + 1 < text.length && text[end] == '#') {
                val word = tagEnd(text, end + 1)
                if (word == end + 1) break
                tags += text.substring(end + 1, word).lowercase()
                end = word
            }
            cuts += m.range.first until end
            from = end
        }
        if (cuts.isNotEmpty()) {
            val kept = StringBuilder(text.length)
            var at = 0
            for (r in cuts) {
                kept.append(text, at, r.first)
                at = r.last + 1
            }
            kept.append(text, at, text.length)
            text = kept.toString()
        }
        var list: String? = null
        LIST.find(text)?.let {
            list = it.groupValues[1]
            text = text.removeRange(it.range)
        }
        IMPORTANT.find(text)?.let {
            priority = Priority.HIGH
            text = text.removeRange(it.range)
        }

        val todayDate = LocalDate.ofEpochDay(today)

        take(DAY_MONTH) { m ->
            val d = m.groupValues[1].toInt()
            val word = m.groupValues[2].lowercase()
            val month = MONTH_STARTS.indexOfFirst { it.containsMatchIn(word) } + 1
            val year = m.groupValues[3].toIntOrNull()
            resolveDate(d, month, year, todayDate)?.also { day = it } != null
        }
        // Дата цифрами: «12.11», «12.11.2027». «1.5 кг», «2.5 литра» — не дата: «цифра.цифра» без года — дробь.
        if (day == null) {
            take(DOTS_DATE) { m ->
                val d = m.groupValues[1]
                val mo = m.groupValues[2]
                val fraction = m.groupValues[3].isEmpty() && d.length == 1 && mo.length == 1
                !fraction && resolveDate(d.toInt(), mo.toInt(), m.groupValues[3].toIntOrNull(), todayDate)?.also { day = it } != null
            }
        }
        if (day == null) take(AFTER_TOMORROW) { day = today + 2; true }
        if (day == null) take(TOMORROW) { day = today + 1; true }
        if (day == null) take(TODAY_WORD) { day = today; true }
        if (day == null) {
            take(IN_N_UNITS) { m ->
                val n = m.groupValues[1].toLong()
                val unit = m.groupValues[2].lowercase()
                day = when {
                    unit.startsWith("нед") -> today + 7 * n
                    unit.startsWith("мес") -> todayDate.plusMonths(n).toEpochDay()
                    else -> today + n
                }
                true
            }
        }
        if (day == null) {
            take(IN_A_UNIT) { m ->
                day = if (m.groupValues[1].lowercase() == "неделю") today + 7 else todayDate.plusMonths(1).toEpochDay()
                true
            }
        }
        if (day == null) {
            // Несколько дней недели в строке — берётся первый по положению, а не первый по списку: «в пятницу или в понедельник» — пятница.
            val first = WEEKDAYS.map { (dow, _) -> dow to WEEKDAY_RX.getValue(dow).find(text) }
                .filter { it.second != null }.minByOrNull { it.second!!.range.first }?.first
            if (first != null) {
                take(WEEKDAY_RX.getValue(first)) { _ ->
                    day = today + (first.value - todayDate.dayOfWeek.value + 7) % 7
                    true
                }
            }
        }

        // Время: «в 18:30», «в 9», «18:30», а также словами — «в шесть вечера», «в полдень», «6 утра».
        take(NOON) { time = 12 * 60; true }
        if (time == null) take(MIDNIGHT) { time = 0; true }
        if (time == null) {
            take(HOUR_OF_DAY) { m ->
                dayPartTime(m.groupValues[1].toInt(), m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // Час словами — только с «в», иначе «купить три банана» станет временем. «в два раза», «в три слоя» — не время.
            take(WORD_HOUR) { m ->
                dayPartTime(WORD_HOURS.getValue(m.groupValues[1].lowercase()), m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «в 2 экземплярах», «в 5 месяцев» — не время; «в 18 позвонить» — время.
            take(AT_HOUR) { m ->
                parseTime(m.groupValues[1], m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            take(CLOCK) { m -> parseTime(m.groupValues[1], m.groupValues[2])?.also { time = it } != null }
        }

        val title = text.replace(SPACES, " ").trim().trim(',', '-', '—', ' ').replaceFirstChar { it.uppercase() }
        return QuickDraft(title, day ?: today, time, priority, tags, list, recognized)
    }

    /** Час словами: «шесть» → 6. Длинные — раньше коротких, чтобы «одиннадцать» не съелось «один»-ом. */
    private val WORD_HOURS = linkedMapOf(
        "двадцать четыре" to 24, "двадцать три" to 23, "двадцать два" to 22, "двадцать один" to 21,
        "четырнадцать" to 14, "одиннадцать" to 11, "шестнадцать" to 16, "семнадцать" to 17,
        "восемнадцать" to 18, "девятнадцать" to 19, "пятнадцать" to 15, "двенадцать" to 12,
        "двадцать" to 20, "четыре" to 4, "восемь" to 8, "девять" to 9, "десять" to 10,
        "пять" to 5, "шесть" to 6, "семь" to 7, "три" to 3, "два" to 2, "один" to 1,
    )
    private val NUMWORDS = WORD_HOURS.keys.joinToString("|") { Regex.escape(it) }

    /** Выражения разбора собраны заранее: разбор идёт на каждое нажатие клавиши в строке быстрого добавления. */
    private val DAY_MONTH = rx("""$L$PREP(\d{1,2})\s+($MONTH_ALTERNATIVES)(?:\s+(\d{4}))?$R""")
    private val DOTS_DATE = rx("""$L$PREP(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?$R""")
    private val AFTER_TOMORROW = rx("""$L${PREP}послезавтра$R""")
    private val TOMORROW = rx("""$L${PREP}завтра$R""")
    private val TODAY_WORD = rx("""$L${PREP}сегодня$R""")
    private val IN_N_UNITS = rx("""${L}через\s+(\d{1,3})\s+(дн[яей]|день|недел[юиь]|месяц[аев]*)$R""")
    private val IN_A_UNIT = rx("""${L}через\s+(неделю|месяц)$R""")
    private val WEEKDAY_RX = WEEKDAYS.associate { (day, words) -> day to rx("""${L}(?:(?:в|во)\s+)?(?:$words)$R""") }
    private val NOON = rx("""${L}в\s+полдень$R""")
    private val MIDNIGHT = rx("""${L}в\s+полночь$R""")
    private val HOUR_OF_DAY = rx("""$L(?:в\s+)?(\d{1,2})\s*(утра|дня|вечера|ночи)$R""")
    private val WORD_HOUR = rx("""${L}в\s+($NUMWORDS)(?:\s+(утра|дня|вечера|ночи))?$R(?!\s*(?:$NOT_TIME))""")
    private val AT_HOUR = rx("""${L}в\s+(\d{1,2})(?::(\d{2}))?$R(?!\s*(?:$NOT_TIME))""")
    private val CLOCK = rx("""$L(\d{1,2}):(\d{2})$R""")
    private val EXCLAIMS = Regex("!{1,3}")

    /** Конец слова тега после «#» ([from] — первый знак слова): первый знак, который в тег не входит, — как у [TAG]. */
    private fun tagEnd(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].let { it.isLetter() || it in '0'..'9' || it == '_' || it == '-' }) i++
        return i
    }

    /** Час с частью суток: «6 вечера» → 18:00, «2 ночи» → 02:00, «12 ночи» → 00:00 (иначе «в 12» читалось как полдень). */
    private fun dayPartTime(hour: Int, part: String): Int? {
        val h = when (part.lowercase()) {
            "утра" -> hour
            "дня", "вечера" -> if (hour == 12) 12 else hour + 12
            "ночи" -> when {
                hour == 12 -> 0
                hour >= 7 -> hour + 12
                else -> hour
            }
            else -> hour
        }
        return if (h in 0..23) h * 60 else null
    }

    private fun parseTime(h: String, m: String): Int? {
        val hours = h.toIntOrNull() ?: return null
        val minutes = if (m.isEmpty()) 0 else m.toIntOrNull() ?: return null
        return if (hours in 0..23 && minutes in 0..59) hours * 60 + minutes else null
    }

    /**
     * Дата без года — ближайшая с сегодняшнего (прошедшая в этом году — значит в следующем). Год — в пределах [RuText.MIN_YEAR]..
     * [RuText.MAX_YEAR], как в поле даты: опечатка в годе («1.1.1900») иначе задаёт задачу на век назад. Ищем до четырёх лет вперёд,
     * чтобы «29 февраля», набранное за два-три года до високосного, тоже находилось.
     */
    private fun resolveDate(d: Int, month: Int, year: Int?, today: LocalDate): Long? {
        if (month !in 1..12) return null
        fun at(y: Int) = runCatching { LocalDate.of(y, month, d) }.getOrNull()
        if (year != null) return at(year)?.takeIf { RuText.yearAllowed(year) }?.toEpochDay()
        for (y in today.year..today.year + 4) {
            val date = at(y) ?: continue
            if (!date.isBefore(today)) return date.toEpochDay()
        }
        return null
    }

    /** «завтра, 18:30, важная, #дом» — что поняли из строки. */
    fun describe(draft: QuickDraft, today: Long): String = buildList {
        add(RuText.relativeDay(draft.day, today))
        draft.timeMinutes?.let { add(RuText.time(it)) }
        if (draft.priority == Priority.HIGH) add("важная")
        draft.tags.forEach { add("#$it") }
        draft.list?.let { add("список «$it»") }
    }.joinToString(", ")

    /** Какой кусок строки во что превратился — для подсветки в поле ввода. */
    enum class QuickMarkKind { DATE, TIME, PRIORITY, TAG, LIST }

    /** Диапазон [start]..[end) (конец не включён) в исходной строке. */
    data class QuickMark(val start: Int, val end: Int, val kind: QuickMarkKind)

    private val TIME_PHRASE = Regex(
        """^(?:в\s+)?(\d{1,2}(?::\d{2})?|полдень|полночь|$NUMWORDS)(?:\s*(?:утра|дня|вечера|ночи))?$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Какие куски строки ушли в дату, время, важность, теги и список — подсветка «текст → атрибут» в поле ввода.
     * Распознанные фразы ищутся в исходной строке как есть: каждая взята из неё парсером, повтор — берём следующее вхождение.
     */
    fun marks(input: String, draft: QuickDraft): List<QuickMark> {
        val result = ArrayList<QuickMark>()
        val taken = ArrayList<Pair<Int, Int>>() // полузакрытые диапазоны
        fun place(phrase: String, kind: QuickMarkKind) {
            var from = 0
            while (true) {
                // Без учёта регистра: теги приведены к нижнему регистру, а в строке могли написать с заглавной.
                val i = input.indexOf(phrase, from, ignoreCase = true)
                if (i < 0) return
                val range = i to i + phrase.length
                if (taken.none { it.first < range.second && range.first < it.second }) {
                    taken += range
                    result += QuickMark(range.first, range.second, kind)
                    return
                }
                from = i + 1
            }
        }
        // Теги стоят в строке слева направо, как их собрал разбор: следующий ищется с конца предыдущего, а не с начала строки —
        // иначе строка с тысячами тегов на каждое нажатие клавиши перебирается квадратично. С уже взятыми они пересечься не могут.
        var after = 0
        for (tag in draft.tags) {
            val i = input.indexOf("#$tag", after, ignoreCase = true)
            if (i < 0) continue
            taken += i to i + tag.length + 1
            result += QuickMark(i, i + tag.length + 1, QuickMarkKind.TAG)
            after = i + tag.length + 1
        }
        draft.list?.let { place("@$it", QuickMarkKind.LIST) }
        if (draft.priority == Priority.HIGH) EXCLAIMS.findAll(input).firstOrNull()?.let { place(it.value, QuickMarkKind.PRIORITY) }
        // Фразы даты и времени из recognized: «в 18», «18:30» — время, остальное — дата.
        draft.recognized.forEach { phrase -> place(phrase, if (TIME_PHRASE.matches(phrase.trim())) QuickMarkKind.TIME else QuickMarkKind.DATE) }
        return result.sortedBy { it.start }
    }
}
