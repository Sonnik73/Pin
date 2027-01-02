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
 *
 * Английские слова понимаются всегда, каким бы ни был язык интерфейса: today / tomorrow / yesterday / day after tomorrow,
 * monday / on fri / next monday, in 3 days / in 2 weeks / in a month / next week, Dec 12 / December 12th / 12 Dec,
 * at 5pm / 5 pm / 17:00 / at 5 / noon / at six in the evening.
 */
object QuickAdd {
    private const val L = """(?<![\p{L}\d])"""
    private const val R = """(?![\p{L}\d])"""

    private val MONTHS = listOf(
        "январ[ья]|янв", "феврал[ья]|фев", "марта?|мар", "апрел[ья]|апр", "ма[йя]", "июн[ья]?", "июл[ья]?", "августа?|авг",
        "сентябр[ья]|сен|сент", "октябр[ья]|окт", "ноябр[ья]|ноя|нояб", "декабр[ья]|дек",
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

    // ---------- Английские слова: понимаются всегда, каким бы ни был язык интерфейса ----------

    /** Предлог перед английской датой: «on monday», «this friday», «on dec 12». */
    private const val ON = """(?:(?i:on|this)\s+)?"""

    /**
     * Английские месяцы — началами слов в любом регистре, кроме трёх: «May», «March» и «August» — только с большой буквы,
     * как в календаре. Без неё это обычные слова («may be enough», «march on»), и «3 may» читалось бы датой.
     */
    private val EN_MONTHS = listOf(
        """(?i:jan)(?:uary)?""", """(?i:feb)(?:ruary)?""", """(?i:mar)|March""", """(?i:apr)(?:il)?""", "May", """(?i:jun)(?:e)?""",
        """(?i:jul)(?:y)?""", """(?i:aug)|August""", """(?i:sep)(?:t(?:ember)?)?""", """(?i:oct)(?:ober)?""", """(?i:nov)(?:ember)?""",
        """(?i:dec)(?:ember)?""",
    )
    private val EN_MONTH_WORD = EN_MONTHS.map { Regex("^(?:$it)$") }
    private const val EN_ORDINAL = """(?:st|nd|rd|th)?"""

    /**
     * Английские дни недели (полное название и краткое с большой буквы): полное — в любом регистре, краткое — с большой
     * буквы или после «on / next / this». Без этого «sat», «sun» и «wed» — обычные слова, и «I sat there» читалось бы субботой.
     */
    private val EN_WEEKDAYS = listOf(
        DayOfWeek.MONDAY to ("monday" to "Mon"),
        DayOfWeek.TUESDAY to ("tuesday" to """Tue(?:s)?"""),
        DayOfWeek.WEDNESDAY to ("wednesday" to "Wed"),
        DayOfWeek.THURSDAY to ("thursday" to """Thu(?:r(?:s)?)?"""),
        DayOfWeek.FRIDAY to ("friday" to "Fri"),
        DayOfWeek.SATURDAY to ("saturday" to "Sat"),
        DayOfWeek.SUNDAY to ("sunday" to "Sun"),
    )

    /** Час словами: «six» → 6, «twenty four» → 24. */
    private const val EN_NUMWORDS =
        """one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty(?:[\s-](?:one|two|three|four))?"""
    private val EN_NUMBERS: List<Pair<String, Int>> = listOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
        "eighteen" to 18, "nineteen" to 19, "twenty" to 20,
    )

    /** «am», «pm», «a.m.», «p.m» — последняя точка необязательна. */
    private const val EN_AMPM = """(?i:am|pm|a\.m\.?|p\.m\.?)"""
    private const val EN_DAY_PARTS = """(?i:in\s+the\s+morning|in\s+the\s+afternoon|in\s+the\s+evening|at\s+night)"""

    /** Слова после «at N», из-за которых N — не время: «at 3 days», «at 5 percent». */
    private const val EN_NOT_TIME =
        """days?|weeks?|months?|years?|times?|people|percent|%|kilos?|kg|km|kilometres?|kilometers?|miles?|litres?|liters?|pages?|metres?|meters?|copies|pieces|units|items"""

    /** С учётом регистра — для русских выражений; в английских регистр задан внутри (`(?i:…)`), где это безопасно. */
    private fun rx(p: String) = Regex(p, setOf(RegexOption.IGNORE_CASE))
    private fun rxc(p: String) = Regex(p)

    private val TAG = Regex("""(?<=\s)#([\p{L}\d_-]+)""")
    private val LIST = Regex("""(?<=\s)@([\p{L}\d_-]+)""")
    private val IMPORTANT = Regex("""(?<=\s)!{1,3}(?=\s)""")
    private val SPACES = Regex("""\s+""")
    private val MONTH_STARTS = MONTHS.map { Regex("^(?:$it)$") }

    /** Дата с месяцем словом: «12 ноября», «1 янв 2027». */
    private val MONTH_ALTERNATIVES = MONTHS.joinToString("|") { "(?:$it)" }
    private val EN_MONTH_ALT = EN_MONTHS.joinToString("|") { "(?:$it)" }

    /**
     * Слова после «в N», из-за которых N — не время: «в 2 экземплярах», «в два раза», «в 3 слоя», «в 5 месяцев».
     * «час» сюда не входит: «в 2 часа» — время.
     */
    private val NOT_TIME = MONTHS.joinToString("|") { "(?:$it)" } +
        "|дн|день|недел|раз|сло|экземпляр|месяц|мес|год|человек|людей|штук|шт|литр|кг|км|см|мм|мин|страниц|стр|руб|процент|глав|аудитори|кабинет|класс|%"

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
    private const val YEAR_END = """(?:\s*г(?:ода|\.)?)?"""
    private val DAY_MONTH = rx("""$L$PREP(\d{1,2})\s+($MONTH_ALTERNATIVES)(?:\s+(\d{4})$YEAR_END)?$R""")
    private val DOTS_DATE = rx("""(?<!\d\.)$L$PREP(\d{1,2})\.(\d{1,2})(?:\.(\d{4})$YEAR_END)?$R(?!\.\d|%)""")
    private val AFTER_TOMORROW = rx("""$L${PREP}послезавтра$R""")
    private val TOMORROW = rx("""$L${PREP}завтра$R""")
    private val TODAY_WORD = rx("""$L${PREP}сегодня$R""")
    private val IN_N_UNITS = rx("""${L}через\s+(\d{1,3})\s+(дн[яей]|день|недел[юиь]|месяц[аев]*)$R""")
    private val IN_A_UNIT = rx("""${L}через\s+(неделю|месяц)$R""")
    private val NOON = rx("""${L}в\s+полдень$R""")
    private val MIDNIGHT = rx("""${L}в\s+полночь$R""")
    private val INTERVAL = rx(L + """(?:каждые|каждых|раз\s+в|на|за|через|спустя|все|последние)\s+$""")
    private val HOUR_OF_DAY = rx("""$L(?:в\s+)?(\d{1,2})\s*(утра|дня|вечера|ночи)$R""")
    private val WORD_HOUR = rx("""${L}в\s+($NUMWORDS)(?:\s+(утра|дня|вечера|ночи))?$R(?!\s*(?:$NOT_TIME))""")
    private val AT_HOUR = rx("""${L}в\s+(\d{1,2})(?::(\d{2}))?$R(?!\s*(?:$NOT_TIME))""")
    private val CLOCK = rx("""$L(\d{1,2}):(\d{2})$R""")
    private val EXCLAIMS = Regex("!{1,3}")

    // Английские: регистр внутри выражений — там, где это безопасно (см. [EN_MONTHS], [EN_WEEKDAYS]). Части выражений, которые
    // читает разбор, стоят в захватывающих скобках: `(?i:…)` — группа незахватывающая.
    private val EN_MONTH_DAY = rxc("""$L$ON($EN_MONTH_ALT)\s+(\d{1,2})$EN_ORDINAL(?:\s*,?\s*(\d{4}))?$R""")
    private val EN_DAY_MONTH = rxc("""$L$ON(\d{1,2})$EN_ORDINAL\s+(?:of\s+)?($EN_MONTH_ALT)(?:\s+(\d{4}))?$R""")
    private val EN_DAY_AFTER_TOMORROW = rxc("""${L}(?i:day\s+after\s+tomorrow)$R""")
    private val EN_TOMORROW = rxc("""${L}(?i:tomorrow)$R""")
    private val EN_YESTERDAY = rxc("""${L}(?i:yesterday)$R""")
    private val EN_TODAY = rxc("""${L}(?i:today)$R""")
    private val EN_IN_N_UNITS = rxc("""${L}(?i:in)\s+(\d{1,3})\s+((?i:days?|weeks?|months?))$R""")
    private val EN_IN_A_UNIT = rxc("""${L}(?i:in)\s+(?i:a|an|one)\s+((?i:week|month))$R""")
    private val EN_NEXT_UNIT = rxc("""${L}(?i:next)\s+((?i:week|month))$R""")
    private val EN_NOON = rxc("""${L}(?:(?i:at)\s+)?(?i:noon)$R""")
    private val EN_MIDNIGHT = rxc("""${L}(?:(?i:at)\s+)?(?i:midnight)$R""")
    private val EN_CLOCK_AMPM = rxc("""$L(?:(?i:at)\s+)?(\d{1,2})(?::(\d{2}))?\s*($EN_AMPM)$R""")
    private val EN_HOUR_OF_DAY = rxc("""$L(?:(?i:at)\s+)?(\d{1,2})\s+($EN_DAY_PARTS)$R""")
    private val EN_WORD_HOUR = rxc("""${L}(?i:at)\s+($EN_NUMWORDS)(?:\s*(?i:o'?clock))?(?:\s+($EN_DAY_PARTS|$EN_AMPM))?$R(?!\s*(?:$EN_NOT_TIME))""")
    private val EN_OCLOCK = rxc("""$L(?:(?i:at)\s+)?(\d{1,2}|$EN_NUMWORDS)\s*(?i:o'?clock)(?:\s+($EN_DAY_PARTS|$EN_AMPM))?$R""")
    private val EN_AT_HOUR = rxc("""${L}(?i:at)\s+(\d{1,2})(?::(\d{2}))?$R(?!\s*(?:$EN_NOT_TIME))""")

    /** День недели — по-русски («в пятницу», «пн») и по-английски: полное название в любом регистре, краткое — после предлога или с большой буквы. */
    private val WEEKDAY_RX: Map<DayOfWeek, List<Regex>> = WEEKDAYS.associate { (day, words) ->
        val (full, short) = EN_WEEKDAYS.first { it.first == day }.second
        day to listOf(
            rx("""${L}(?:(?:в|во)\s+)?(?:$words)$R"""),
            rxc("""${L}(?:(?i:on|next|this)\s+)?(?i:$full)$R"""),
            rxc("""${L}(?:(?i:on|next|this)\s+)(?i:${short.lowercase()})$R"""),
            rxc("""${L}$short$R"""),
        )
    }

    /** Enter может прийти до перерисовки поля. Правки чипами относятся только к показанному тексту. */
    fun forSubmit(current: String, today: Long, shown: String, draft: QuickDraft?): QuickDraft? {
        if (current.isBlank()) return null
        val latest = if (current == shown) draft else parse(current, today)
        return latest?.takeIf { it.title.isNotBlank() }
    }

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
        // «Dec 12», «December 12th 2027» — месяц перед числом.
        if (day == null) take(EN_MONTH_DAY) { m ->
            val month = enMonth(m.groupValues[1])
            val year = m.groupValues[3].toIntOrNull()
            month != null && resolveDate(m.groupValues[2].toInt(), month, year, todayDate)?.also { day = it } != null
        }
        // «12 Dec», «12th of December» — число перед месяцем, как в русском разборе.
        if (day == null) take(EN_DAY_MONTH) { m ->
            val month = enMonth(m.groupValues[2])
            val year = m.groupValues[3].toIntOrNull()
            month != null && resolveDate(m.groupValues[1].toInt(), month, year, todayDate)?.also { day = it } != null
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
        if (day == null) take(EN_DAY_AFTER_TOMORROW) { day = today + 2; true }
        if (day == null) take(TOMORROW) { day = today + 1; true }
        if (day == null) take(EN_TOMORROW) { day = today + 1; true }
        if (day == null) take(TODAY_WORD) { day = today; true }
        if (day == null) take(EN_YESTERDAY) { day = today - 1; true }
        if (day == null) take(EN_TODAY) { day = today; true }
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
            // «in 3 days», «in 2 weeks», «in 5 months».
            take(EN_IN_N_UNITS) { m ->
                val n = m.groupValues[1].toLong()
                day = enOffset(m.groupValues[2], n, today, todayDate)
                true
            }
        }
        if (day == null) {
            take(IN_A_UNIT) { m ->
                day = if (m.groupValues[1].lowercase() == "неделю") today + 7 else todayDate.plusMonths(1).toEpochDay()
                true
            }
        }
        if (day == null) take(EN_IN_A_UNIT) { m -> day = enOffset(m.groupValues[1], 1, today, todayDate); true }
        if (day == null) take(EN_NEXT_UNIT) { m -> day = enOffset(m.groupValues[1], 1, today, todayDate); true }
        if (day == null) {
            // Несколько дней недели в строке — берётся первый по положению, а не первый по списку: «в пятницу или в понедельник» — пятница.
            val first = WEEKDAY_RX.entries
                .flatMap { (dow, patterns) -> patterns.map { dow to it } }
                .mapNotNull { (dow, pattern) -> pattern.find(text)?.let { dow to (pattern to it) } }
                .minByOrNull { it.second.second.range.first }
            if (first != null) {
                val (dow, pair) = first
                val (pattern, m) = pair
                // «next monday» — ближайший день строго вперёд (в сам понедельник — через неделю); «monday», «в понедельник» — ближайший, включая сегодня.
                val next = m.value.trim().startsWith("next", ignoreCase = true)
                take(pattern) { _ ->
                    val offset = dow.value - todayDate.dayOfWeek.value
                    day = today + if (next) (offset + 6) % 7 + 1 else (offset + 7) % 7
                    true
                }
            }
        }

        // Время: «в 18:30», «в 9», «18:30», а также словами — «в шесть вечера», «в полдень», «6 утра»; по-английски — «at 5pm», «noon».
        take(NOON) { time = 12 * 60; true }
        if (time == null) take(EN_NOON) { time = 12 * 60; true }
        if (time == null) take(MIDNIGHT) { time = 0; true }
        if (time == null) take(EN_MIDNIGHT) { time = 0; true }
        if (time == null) {
            take(HOUR_OF_DAY) { m ->
                if (m.groupValues[2].equals("дня", ignoreCase = true) &&
                    INTERVAL.containsMatchIn(text.substring(0, m.range.first))) return@take false
                dayPartTime(m.groupValues[1].toInt(), m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «6 in the evening», «11 in the morning», «10 at night».
            take(EN_HOUR_OF_DAY) { m -> enTime(m.groupValues[1].toInt(), 0, m.groupValues[2])?.also { time = it } != null }
        }
        if (time == null) {
            // Час словами — только с «в», иначе «купить три банана» станет временем. «в два раза», «в три слоя» — не время.
            take(WORD_HOUR) { m ->
                dayPartTime(WORD_HOURS.getValue(m.groupValues[1].lowercase()), m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «at six», «at six o'clock», «at six in the evening» — тоже только с «at»: «six bananas» — не время.
            take(EN_WORD_HOUR) { m ->
                val hour = enNumber(m.groupValues[1]) ?: return@take false
                enTime(hour, 0, m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «в 2 экземплярах», «в 5 месяцев» — не время; «в 18 позвонить» — время.
            take(AT_HOUR) { m ->
                parseTime(m.groupValues[1], m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «5pm», «5 pm», «at 5:30 pm» — раньше «at 5» и «17:00», иначе «pm» осталось бы в названии.
            take(EN_CLOCK_AMPM) { m ->
                enTime(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull() ?: 0, m.groupValues[3])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «6 o'clock», «six o'clock» — без «at» тоже время: слово «o'clock» не оставляет сомнений.
            take(EN_OCLOCK) { m ->
                val hour = m.groupValues[1].toIntOrNull() ?: enNumber(m.groupValues[1]) ?: return@take false
                enTime(hour, 0, m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            // «at 5», «at 17:00»; «at 3 days», «at 5 percent» — не время.
            take(EN_AT_HOUR) { m ->
                parseTime(m.groupValues[1], m.groupValues[2])?.also { time = it } != null
            }
        }
        if (time == null) {
            take(CLOCK) { m -> parseTime(m.groupValues[1], m.groupValues[2])?.also { time = it } != null }
        }

        val title = text.replace(SPACES, " ").trim().trim(',', '-', '—', ' ').replaceFirstChar { it.uppercase() }
        return QuickDraft(title, day ?: today, time, priority, tags, list, recognized)
    }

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

    /**
     * Час с английской частью суток ([part] — «pm», «in the evening», «at night» или пусто): «6 in the evening» → 18:00,
     * «5 pm» → 17:00, «12 am» → 00:00, «10 at night» → 22:00 — те же правила, что и у русских «утра/дня/вечера/ночи».
     */
    private fun enTime(hour: Int, minutes: Int, part: String): Int? {
        val p = part.lowercase().replace(".", "")
        val night = "at night" in p
        val h = when {
            p.isEmpty() || "morning" in p -> hour
            p == "am" -> if (hour == 12) 0 else hour
            p == "pm" || "afternoon" in p || "evening" in p -> if (hour == 12) 12 else hour + 12
            night -> when {
                hour == 12 -> 0
                hour >= 7 -> hour + 12
                else -> hour
            }
            else -> hour
        }
        return if (h in 0..23 && minutes in 0..59) h * 60 + minutes else null
    }

    /** Число словами: «six» → 6, «twenty-four» → 24; null — не число. */
    private fun enNumber(word: String): Int? {
        var n = 0
        for (part in word.split('-', ' ').filter { it.isNotEmpty() }) n += EN_NUMBERS.firstOrNull { it.first == part }?.second ?: return null
        return n
    }

    /** Номер месяца по английскому слову («dec», «December»); null — не месяц. */
    private fun enMonth(word: String): Int? = EN_MONTH_WORD.indexOfFirst { it.matches(word) }.takeIf { it >= 0 }?.plus(1)

    /** «in 3 days», «in N weeks», «in a month», «next month»: день — сутки, неделя — 7 дней, месяц — календарный. */
    private fun enOffset(unit: String, n: Long, today: Long, todayDate: LocalDate): Long = when {
        unit.startsWith("day", ignoreCase = true) -> today + n
        unit.startsWith("week", ignoreCase = true) -> today + 7 * n
        else -> todayDate.plusMonths(n).toEpochDay()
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
        if (draft.priority == Priority.HIGH) add(tr("важная"))
        draft.tags.forEach { add("#$it") }
        draft.list?.let { add(tr("список «{0}»", it)) }
    }.joinToString(", ")

    /** Какой кусок строки во что превратился — для подсветки в поле ввода. */
    enum class QuickMarkKind { DATE, TIME, PRIORITY, TAG, LIST }

    /** Диапазон [start]..[end) (конец не включён) в исходной строке. */
    data class QuickMark(val start: Int, val end: Int, val kind: QuickMarkKind)

    private val TIME_PHRASE = Regex(
        """^(?:в\s+)?(\d{1,2}(?::\d{2})?|полдень|полночь|$NUMWORDS)(?:\s*(?:утра|дня|вечера|ночи))?$""",
        RegexOption.IGNORE_CASE,
    )

    /** То же для английских фраз: «at 5pm», «noon», «at six o'clock», «6 in the evening». */
    private val EN_TIME_PHRASE = Regex(
        """^(?:(?i:at)\s+)?(\d{1,2}(?::\d{2})?(?:\s*$EN_AMPM)?|(?i:noon|midnight)|(?i:$EN_NUMWORDS))(?:\s*(?i:o'?clock))?(?:\s+(?:$EN_DAY_PARTS|$EN_AMPM))?$""",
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
        draft.recognized.forEach { phrase ->
            val p = phrase.trim()
            place(p, if (TIME_PHRASE.matches(p) || EN_TIME_PHRASE.matches(p)) QuickMarkKind.TIME else QuickMarkKind.DATE)
        }
        return result.sortedBy { it.start }
    }
}
