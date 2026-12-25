package com.sonnik.pin.engine

/**
 * Дни рождения из простого текста: на каждой строке имя и дата, в любом порядке.
 * «Аня 10.11.1997», «Мама — 04.03», «10/11/1997 Серёга», «Вася: 5 марта 1990», «Петя 1.2.85», «Аня 1997-11-10».
 * Строки без даты, пустые и начинающиеся с «#» пропускаются (их номера — в [Result.skipped]).
 */
object BirthdayText {
    data class Result(val people: List<SharedPerson>, val skipped: List<Int>)

    private val NUMERIC = Regex("""(?<![\d])(\d{1,2})[./\-](\d{1,2})(?:[./\-](\d{2}|\d{4}))?(?![\d])""")
    /** «1997-11-10» — год первым: иначе строка читалась бы как «11-10» без года. */
    private val ISO = Regex("""(?<![\d])(\d{4})-(\d{1,2})-(\d{1,2})(?![\d])""")
    private val MONTHS = listOf(
        "январ", "феврал", "март", "апрел", "ма", "июн", "июл", "август", "сентябр", "октябр", "ноябр", "декабр",
    )
    private val WORDY = Regex("""(?<![\d])(\d{1,2})\s+([а-яё]+)\.?(?:\s+(\d{4})(?!\d)(?:\s*г(?:ода|\.)?(?![\p{L}]))?)?""", RegexOption.IGNORE_CASE)
    /** Разделитель между именем и датой. Дефис — только между пробелами: «Анна-Мария» остаётся одним именем. */
    private val DASH = Regex("""\s[—–\-]\s""")
    private val SEPARATORS = Regex("""[:;,|\t]+""")
    /** Знаки, которые отбрасываются по краям имени: «Аня 7 Марта 1990 года.» — имя «Аня», без точки. */
    private val EDGE = " \t—–-:;,|.!?"

    /** [currentYear] — чтобы понять двузначный год: «97» → 1997, «05» → 2005. */
    fun parse(text: String, currentYear: Int): Result {
        val people = ArrayList<SharedPerson>()
        val skipped = ArrayList<Int>()
        text.lines().forEachIndexed { index, raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val found = findDate(line, currentYear)
            if (found == null) {
                skipped += index + 1
                return@forEachIndexed
            }
            val (date, range) = found
            val name = (line.substring(0, range.first) + " " + line.substring(range.last + 1))
                .replace(DASH, " ")
                .replace(SEPARATORS, " ")
                .replace(Regex("""\s+"""), " ")
                .trim(*EDGE.toCharArray())
            if (name.isEmpty()) {
                skipped += index + 1
                return@forEachIndexed
            }
            people += SharedPerson(name = RuText.nfc(name), month = date.second, day = date.first, year = date.third)
        }
        return Result(people, skipped)
    }

    /** Дата в строке: (день, месяц, год?) и где она стоит. */
    private fun findDate(line: String, currentYear: Int): Pair<Triple<Int, Int, Int?>, IntRange>? {
        ISO.find(line)?.let { m ->
            val day = m.groupValues[3].toInt()
            val month = m.groupValues[2].toInt()
            val year = m.groupValues[1].toInt()
            return if (valid(day, month, year)) Triple(day, month, year) to m.range else null
        }
        NUMERIC.findAll(line).forEach { m ->
            val first = m.groupValues[1].toInt()
            val second = m.groupValues[2].toInt()
            val year = m.groupValues[3].takeIf { it.isNotEmpty() }?.let { fullYear(it, currentYear) }
            // «10.11» — день первый; «03/25» — так пишут в США: месяц первым, день дальше.
            if (valid(first, second, year)) return Triple(first, second, year) to m.range
            if (second > 12 && valid(second, first, year)) return Triple(second, first, year) to m.range
        }
        // «Ване 5 лет, родился 7 мая»: первое «число и слово» — не месяц, берётся следующее.
        WORDY.findAll(line).forEach { m ->
            val word = m.groupValues[2].lowercase()
            val month = MONTHS.indexOfFirst { stem ->
                if (stem == "ма") word == "мая" || word == "май" else word.startsWith(stem)
            } + 1
            val day = m.groupValues[1].toInt()
            val year = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
            if (month > 0 && valid(day, month, year)) return Triple(day, month, year) to m.range
        }
        return null
    }

    private fun fullYear(text: String, currentYear: Int): Int {
        val y = text.toInt()
        if (text.length == 4) return y
        val century = currentYear / 100 * 100
        return if (century + y > currentYear) century - 100 + y else century + y
    }

    private fun valid(day: Int, month: Int, year: Int?) = runCatching {
        if (year == null) java.time.MonthDay.of(month, day)
        else {
            require(RuText.yearAllowed(year))
            java.time.LocalDate.of(year, month, day)
        }
    }.isSuccess
}
