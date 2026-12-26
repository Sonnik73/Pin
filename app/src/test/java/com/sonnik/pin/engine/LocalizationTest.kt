package com.sonnik.pin.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Два языка интерфейса: как работает [Strings] и всё ли переведено. Последняя проверка читает исходники: русская строка,
 * которую видит пользователь, должна быть аргументом `tr("…")` и иметь перевод в словаре — иначе на английском она осталась бы
 * русской. Идёт в обоих модулях: исходники одни.
 */
class LocalizationTest {
    @Test
    fun `по-русски — сама строка, по-английски — перевод, без перевода — по-русски`() {
        val was = Strings.lang
        try {
            Strings.setLang(Lang.RU)
            assertEquals("Язык", tr("Язык"))
            assertEquals("Сохранить", tr("Сохранить"))
            Strings.setLang(Lang.EN)
            assertEquals("Language", tr("Язык"))
            Strings.missing.clear()
            assertEquals("Такой строки в словаре нет", tr("Такой строки в словаре нет"))
            assertTrue("отсутствующая строка запомнена", "Такой строки в словаре нет" in Strings.missing)
            assertTrue("то, что переведено, не попадает в отсутствующие", "Язык" !in Strings.missing)
            assertEquals("", tr(""))
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `подстановки в шаблоне — по номеру, null — пусто`() {
        assertEquals("a 1 b  c 1", Strings.format("a {0} b {1} c {0}", 1, null))
        assertEquals("без подстановок", Strings.format("без подстановок"))
        val was = Strings.lang
        try {
            Strings.setLang(Lang.RU)
            assertEquals("Файл: C:\\a.txt", tr("Файл: {0}", "C:\\a.txt"))
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `числа печатаются с разделителем языка интерфейса, каким бы ни был язык системы`() {
        val was = Strings.lang
        try {
            Strings.setLang(Lang.RU)
            assertEquals("ru", Strings.locale().language)
            assertEquals(',', java.text.DecimalFormatSymbols.getInstance(Strings.locale()).decimalSeparator)
            Strings.setLang(Lang.EN)
            assertEquals(java.util.Locale.ENGLISH, Strings.locale())
            assertEquals('.', java.text.DecimalFormatSymbols.getInstance(Strings.locale()).decimalSeparator)
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `язык системы превращается в конкретный, незнакомое имя — как в системе`() {
        assertEquals(Lang.RU, Lang.SYSTEM.resolve("ru"))
        assertEquals(Lang.EN, Lang.SYSTEM.resolve("en"))
        assertEquals(Lang.EN, Lang.SYSTEM.resolve("de"))
        assertEquals(Lang.RU, Lang.RU.resolve("en"))
        assertEquals(Lang.EN, Lang.EN.resolve("ru"))
        assertEquals(Lang.RU, Lang.parse("RU"))
        assertEquals(Lang.EN, Lang.parse("EN"))
        assertEquals(Lang.SYSTEM, Lang.parse("SYSTEM"))
        assertEquals(Lang.SYSTEM, Lang.parse("нет такого"))
        assertEquals(Lang.SYSTEM, Lang.parse(null))
        assertEquals(Lang.entries, listOf(Lang.SYSTEM, Lang.RU, Lang.EN))
    }

    @Test
    fun `о смене языка слушатели узнают один раз, а повторная установка того же языка их не трогает`() {
        val was = Strings.lang
        var changed = 0
        val off = Strings.listen { changed++ }
        try {
            Strings.setLang(if (was == Lang.RU) Lang.EN else Lang.RU)
            assertEquals("сменили — известили", 1, changed)
            assertEquals(if (was == Lang.RU) Lang.EN else Lang.RU, Strings.lang)
            Strings.setLang(Strings.lang)
            assertEquals("тот же язык — без извещения", 1, changed)
            off()
            Strings.setLang(was)
            assertEquals("отписанный слушатель больше не узнаёт", 1, changed)
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `в словаре нет разных переводов одной строки, ключей без кириллицы и переводов, равных ключу`() {
        val translated = HashMap<String, Pair<String, File>>()
        val problems = ArrayList<String>()
        for (part in Dictionary.parts()) {
            for ((key, value) in part.entries) {
                val where = "${part.file.name}: «$key»"
                // Одна и та же строка бывает и у телефона, и у Windows: два одинаковых перевода — не ошибка, разные — ошибка.
                translated.put(key, value to part.file)?.let { (other, file) -> if (other != value) problems += "переведена по-разному: $where и ${file.name} = «$other»" }
                if (key.none { it in CYRILLIC }) problems += "ключ не по-русски: $where"
                if (value == key) problems += "перевод совпадает с ключом: $where"
                if (value.any { it in CYRILLIC }) problems += "в переводе кириллица: $where = «$value»"
                if (value.isBlank()) problems += "пустой перевод: $where"
                if (placeholders(key) != placeholders(value)) problems += "подстановки не совпадают: $where = «$value»"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `строка, обёрнутая в tr, — не шаблон с долларом и имеет перевод`() {
        val problems = ArrayList<String>()
        for ((file, literal) in Source.ruLiterals().filter { it.second.wrapped }) {
            val key = literal.value
            if (literal.template) problems += "$file:${literal.line}: в переводимой строке есть «\$» — подстановки пишут как {0}: $key"
            if (!literal.template && !Dictionary.contains(key)) problems += "$file:${literal.line}: нет перевода: «$key»"
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /**
     * Полное покрытие: каждая русская строка в исходниках — аргумент `tr("…")` с переводом, либо явно разрешена ([Allowed]).
     * Включается, когда перевод всех строк закончен; до того печатает, сколько осталось. Формы `RuText.plural` не считаются:
     * английские даёт таблица ядра, и свой тест следит, чтобы у каждой тройки форм был английский вариант.
     *
     * Переменная `PIN_L10N_FILES` (части пути через запятую, например `ui/,widget/`) сужает отчёт выбранными файлами —
     * и перечисляет в нём все их строки целиком: так удобнее переводить по частям.
     */
    @Test
    fun `каждая русская строка интерфейса переведена`() {
        val only = System.getenv("PIN_L10N_FILES")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)
        val all = Source.ruLiterals().filter { (file, literal) ->
            !literal.wrapped && !literal.pluralForm && !literal.regex && !Allowed.isAllowed(file, literal.value)
        }
        val left = all.filter { (file, _) -> only == null || only.any { file.replace('\\', '/').contains(it) } }
        val byFile = left.groupBy({ it.first }, { it.second })
        val report = buildString {
            append("Непереведённых русских строк: ").append(left.size).append(" в ").append(byFile.size).append(" файлах")
            if (only != null) append(" (всего в исходниках: ").append(all.size).append(')')
            append(".\n")
            byFile.entries.sortedBy { it.key }.take(if (only == null) INTO_REPORT else Int.MAX_VALUE).forEach { (file, literals) ->
                append(file).append(" — ").append(literals.size).append('\n')
                literals.take(if (only == null) LINES_PER_FILE else Int.MAX_VALUE).forEach { append("    ").append(it.line + 1).append(": ").append(it.value.take(160)).append('\n') }
            }
        }
        println(report)
        // PIN_L10N_ALLOW="engine/QuickAdd.kt" — непереведённые строки выбранных файлов готовыми элементами setOf(…):
        // так то, что не надпись, переносят в [Allowed] без перепечатывания.
        System.getenv("PIN_L10N_ALLOW")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.let { parts ->
            val ready = all.filter { (file, _) -> parts.any { file.replace('\\', '/').contains(it) } }.sortedWith(compareBy({ it.first }, { it.second.line }))
            println("ALLOW ${ready.size}\n" + ready.joinToString("\n") { (_, l) -> "            \"" + kotlinQuoted(l.value) + "\"," })
        }
        if (REQUIRE_FULL) assertTrue(report, left.isEmpty())
    }

    /** Строка как литерал Kotlin: экранированы обратная косая, кавычка, доллар и управляющие знаки. */
    private fun kotlinQuoted(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '$' -> append("\\$")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.isISOControl()) append("\\u%04x".format(c.code)) else append(c)
        }
    }

    @Test
    fun `читатель исходников видит строки как компилятор — без комментариев, с экранированием и вложенными шаблонами`() {
        val source = """
            // комментарий: «В комментарии»
            /* блок: «В блоке» /* вложенный: «Ещё глубже» */ конец */
            val a = "Простая"
            val b = "Кавычка \" внутри и \n перевод, \u0410 — буква"
            val c = "Шаблон ${'$'}{ if (x) "Внутри шаблона" else "Нет" } хвост"
            val d = ${'"'}${'"'}${'"'}Сырая «строка» с " кавычками и ${'$'}name${'"'}${'"'}${'"'}
            val e = '"'
            val f = "after char ${'$'}{ listOf("раз", "два").joinToString(", ") }"
        """.trimIndent()
        val found = KotlinLiterals.scan(source)
        assertEquals(
            listOf(
                "Простая",
                "Кавычка \" внутри и \n перевод, А — буква",
                "Внутри шаблона", "Нет",
                "Шаблон \${ if (x) \"Внутри шаблона\" else \"Нет\" } хвост",
                "Сырая «строка» с \" кавычками и \$name",
                "раз", "два", ", ",
                "after char \${ listOf(\"раз\", \"два\").joinToString(\", \") }",
            ),
            found.map { it.value },
        )
        assertEquals(listOf(false, false, false, false, true, true, false, false, false, true), found.map { it.template })
    }

    private companion object {
        const val INTO_REPORT = 400
        const val LINES_PER_FILE = 6

        /**
         * Перевод всех строк закончен: пробел в покрытии падает тестом. Новая русская строка — либо аргумент `tr("…")`
         * с переводом, либо (если она не надпись) строка в [Allowed] с причиной в комментарии.
         */
        const val REQUIRE_FULL = true
    }
}

private val CYRILLIC = '\u0400'..'\u04FF'

/** Номера подстановок `{0}`, `{1}`… в шаблоне. */
private fun placeholders(template: String): Set<Int> =
    Regex("""\{(\d+)}""").findAll(template).map { it.groupValues[1].toInt() }.toSet()

/**
 * Одна строка в исходнике: значение, есть ли в ней подстановка «\$», обёрнута ли в `tr(`, форма ли она `RuText.plural`,
 * образец ли регулярного выражения, и на какой она строке.
 */
internal class RuLiteral(
    val value: String, val template: Boolean, val wrapped: Boolean, val line: Int,
    val pluralForm: Boolean = false, val regex: Boolean = false,
)

/** Чтение Kotlin-исходников: строковые литералы без комментариев — так же, как их видит компилятор. */
internal object KotlinLiterals {
    class Raw(val start: Int, val end: Int, val value: String, val template: Boolean)

    fun scan(text: String): List<Raw> {
        val out = ArrayList<Raw>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '/' && text.startsWith("//", i) -> i = text.indexOf('\n', i).let { if (it < 0) text.length else it }
                c == '/' && text.startsWith("/*", i) -> i = blockEnd(text, i)
                c == '"' -> i = stringEnd(text, i, out)
                c == '\'' -> i = charEnd(text, i)
                else -> i++
            }
        }
        return out
    }

    /** Конец блочного комментария (в Kotlin они вкладываются). */
    private fun blockEnd(text: String, from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            if (text.startsWith("/*", i)) { depth++; i += 2 } else if (text.startsWith("*/", i)) { depth--; i += 2; if (depth == 0) return i } else i++
        }
        return text.length
    }

    private fun charEnd(text: String, from: Int): Int {
        var i = from + 1
        while (i < text.length) {
            if (text[i] == '\\') i += 2 else if (text[i] == '\'') return i + 1 else i++
        }
        return text.length
    }

    /** Строка от открывающей кавычки до закрывающей; строки внутри `${ … }` попадают в [out] отдельными литералами. */
    private fun stringEnd(text: String, from: Int, out: MutableList<Raw>): Int {
        val end: Int
        if (text.startsWith("\"\"\"", from)) {
            var i = from + 3
            while (i < text.length) {
                if (text.startsWith("\"\"\"", i) && (i + 3 >= text.length || text[i + 3] != '"')) { i += 3; break }
                i = if (text.startsWith("\${", i)) templateEnd(text, i + 1, out) else i + 1
            }
            end = i
        } else {
            var i = from + 1
            while (i < text.length) {
                val c = text[i]
                i = when {
                    c == '\\' -> i + 2
                    c == '"' -> { i++; break }
                    c == '$' && i + 1 < text.length && text[i + 1] == '{' -> templateEnd(text, i + 1, out)
                    c == '\n' -> break
                    else -> i + 1
                }
            }
            end = i
        }
        val raw = text.substring(from, end)
        val value = if (raw.startsWith("\"\"\"")) raw.substring(3, raw.length - 3) else unescape(raw.substring(1, raw.length - 1))
        out += Raw(from, end, value, template = TEMPLATE.containsMatchIn(value))
        return end
    }

    /** В строке есть подстановка «\$имя» или «\${…}». */
    private val TEMPLATE = Regex("""\$[a-zA-Z_]|\$\{""")

    /** Конец `${ … }` с учётом вложенных скобок, строк и комментариев. */
    private fun templateEnd(text: String, brace: Int, out: MutableList<Raw>): Int {
        var depth = 0
        var i = brace
        while (i < text.length) {
            val c = text[i]
            when {
                c == '{' -> { depth++; i++ }
                c == '}' -> { depth--; i++; if (depth == 0) return i }
                c == '"' -> i = stringEnd(text, i, out)
                c == '\'' -> i = charEnd(text, i)
                c == '/' && text.startsWith("//", i) -> i = text.indexOf('\n', i).let { if (it < 0) text.length else it }
                c == '/' && text.startsWith("/*", i) -> i = blockEnd(text, i)
                else -> i++
            }
        }
        return text.length
    }

    private fun unescape(body: String): String {
        if ('\\' !in body) return body
        return buildString {
            var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c != '\\') { append(c); i++; continue }
                when (val e = body.getOrNull(i + 1)) {
                    't' -> append('\t'); 'b' -> append('\b'); 'n' -> append('\n'); 'r' -> append('\r')
                    '"' -> append('"'); '\'' -> append('\''); '\\' -> append('\\'); '$' -> append('$')
                    'u' -> { append(body.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                    null -> {}
                    else -> append(e)
                }
                i += 2
            }
        }
    }
}

/** Словарь: части `engine/En*.kt` — файл и его пары «русская строка → английская». */
internal object Dictionary {
    class Part(val file: File, val entries: List<Pair<String, String>>)

    fun parts(): List<Part> {
        val dir = File(Source.root, "app/src/main/java/com/sonnik/pin/engine")
        val files = requireNotNull(dir.listFiles { f: File -> f.name.startsWith("En") && f.extension == "kt" }) { "нет папки со словарём: $dir" }
        return files.sortedBy { it.name }.map { file ->
            val literals = KotlinLiterals.scan(file.readText(Charsets.UTF_8))
            // Файл части — только список пар: литералы идут по два — ключ, перевод.
            check(literals.size % 2 == 0) { "${file.name}: нечётное число строк — ждём пары «ключ to перевод»" }
            Part(file, literals.chunked(2) { it[0].value to it[1].value })
        }
    }

    fun contains(key: String): Boolean = Strings.english.containsKey(key)
}

/** Что не переводится — и почему. Ключ — путь от корня репозитория; `ALL` — весь файл. */
internal object Allowed {
    private const val ALL = "<весь файл>"

    private val files: Map<String, Set<String>> = mapOf(
        // Словарь разбора русских дат импорта («каждый», «день», «неделя»…) — не надписи: по ним узнают слова в чужом файле.
        "app/src/main/java/com/sonnik/pin/engine/ImportPhrases.kt" to setOf(
            "кажд", "ежедневно", "дн,ден", "недел", "месяц", "год", "лет", "через", "назад", "последн", "будн", "выходн", "рабоч",
        ),
        // Маркер, по которому ядро узнаёт день рождения в строке повода, собранной не этим файлом.
        "app/src/main/java/com/sonnik/pin/engine/PhoneEvents.kt" to setOf(
            "рождения",
        ),
        // Словарь распознавания русского ввода быстрого добавления: слова и начала слов, по которым узнают день и время.
        "app/src/main/java/com/sonnik/pin/engine/QuickAdd.kt" to setOf(
            "(?:\\s*г(?:ода|\\.)?)?",
            "январ[ья]|янв",
            "феврал[ья]|фев",
            "марта?|мар",
            "апрел[ья]|апр",
            "ма[йя]",
            "июн[ья]?",
            "июл[ья]?",
            "августа?|авг",
            "сентябр[ья]|сен|сент",
            "октябр[ья]|окт",
            "ноябр[ья]|ноя|нояб",
            "декабр[ья]|дек",
            "(?:каждые|каждых|раз\\s+в|на|за|через|спустя|все|последние)\\s+$",
            "понедельник|пн",
            "вторник|вт",
            "сред[ау]|ср",
            "четверг|чт",
            "пятниц[ау]|пт",
            "суббот[ау]|сб",
            "воскресенье|вс",
            "(?:(?:на|к|ко|в|во|до)\\s+)?",
            "|дн|день|недел|раз|сло|экземпляр|месяц|мес|год|человек|людей|штук|шт|литр|кг|км|см|мм|мин|страниц|стр|руб|процент|глав|аудитори|кабинет|класс|%",
            "двадцать четыре",
            "двадцать три",
            "двадцать два",
            "двадцать один",
            "четырнадцать",
            "одиннадцать",
            "шестнадцать",
            "семнадцать",
            "восемнадцать",
            "девятнадцать",
            "пятнадцать",
            "двенадцать",
            "двадцать",
            "четыре",
            "восемь",
            "девять",
            "десять",
            "пять",
            "шесть",
            "семь",
            "три",
            "два",
            "один",
            "\$L\${PREP}послезавтра\$R",
            "\$L\${PREP}завтра\$R",
            "\$L\${PREP}сегодня\$R",
            "\${L}через\\s+(\\d{1,3})\\s+(дн[яей]|день|недел[юиь]|месяц[аев]*)\$R",
            "\${L}через\\s+(неделю|месяц)\$R",
            "\${L}в\\s+полдень\$R",
            "\${L}в\\s+полночь\$R",
            "\$L(?:в\\s+)?(\\d{1,2})\\s*(утра|дня|вечера|ночи)\$R",
            "\${L}в\\s+(\$NUMWORDS)(?:\\s+(утра|дня|вечера|ночи))?\$R(?!\\s*(?:\$NOT_TIME))",
            "\${L}в\\s+(\\d{1,2})(?::(\\d{2}))?\$R(?!\\s*(?:\$NOT_TIME))",
            "\${L}(?:(?:в|во)\\s+)?(?:\$words)\$R",
            "нед",
            "мес",
            "неделю",
            "утра",
            "дня",
            "вечера",
            "ночи",
        ),
        // Ключи таблицы английских форм: с ними сравнивают тройки из вызовов RuText.plural, пользователю не показывают.
        "app/src/main/java/com/sonnik/pin/engine/RuText.kt" to setOf(
            "день|дня|дней",
            "задача|задачи|задач",
            "запись|записи|записей",
            "год|года|лет",
            "месяц|месяца|месяцев",
            "период|периода|периодов",
            "событие|события|событий",
            "пункт|пункта|пунктов",
            "пункта|пунктов|пунктов",
            "раз|раза|раз",
            "минуту|минуты|минут",
            "час|часа|часов",
            "важная|важные|важных",
            "перенесена|перенесены|перенесено",
            "список|списка|списков",
            "которую|которые|которые",
        ),
        // Windows: имена настоящих папок Диска и приставка в данных записи — не надписи.
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/MainWindow.kt" to setOf("Мой диск"),
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/PinData.kt" to setOf("Поздравить:"),
        // Windows: сообщения исключений, которые никто не видит (их ловят и показывают своё).
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/SecretStore.kt" to setOf("Windows не закрыла секрет защитой учётной записи"),
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/Services.kt" to setOf(
            "GitHub прислал не всё за \$BODY_TIMEOUT_SECONDS секунд",
            "GitHub ответил кодом \${response.statusCode()}",
            "ответ GitHub больше мегабайта",
        ),
        // Windows: «блок» — узнают русское сообщение Windows о блокировке части файла; «Pin: копия…» — комментарий в файле копии.
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/Store.kt" to setOf("блок", "Pin: копия на этом компьютере"),
        // Windows: число и форма («21 важная») — русский текст только в формах RuText.plural.
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/Today.kt" to setOf("\$important \${RuText.plural(important, \"важная\", \"важные\", \"важных\")}"),
        // Windows: «N дней» — число перед формой множественного числа в окне людей.
        "desktop/src/main/kotlin/com/sonnik/pin/desktop/People.kt" to setOf("\$left \${RuText.plural(left, \"день\", \"дня\", \"дней\")}"),
        // Шаблон «, N лет» — запятая и число перед формой множественного числа: русского текста в нём нет.
        "app/src/main/java/com/sonnik/pin/ui/CalendarScreen.kt" to setOf(
            ", \$it \${RuText.plural(it, \"год\", \"года\", \"лет\")}",
        ),
        // Телефон: сообщения исключений поставщика контента — для приложений, которые читают записи Pin, а не надписи.
        "app/src/main/java/com/sonnik/pin/ecosystem/PinProvider.kt" to setOf(
            "Неизвестный путь: \$uri",
            "Параметр \$name должен быть числом: \$raw",
            "Неизвестная колонка: \$it",
            "Только чтение",
        ),
        // Телефон: сообщение исключения оборванного архива — его ловят и перечитывают файл, пользователь его не видит.
        "app/src/main/java/com/sonnik/pin/sync/FileSync.kt" to setOf("архив оборван"),
        // Телефон: имя копии конфликта — имя записи, переведённое слово в tr и штамп времени; своего русского текста нет.
        "app/src/main/java/com/sonnik/pin/sync/SyncEngine.kt" to setOf(
            "\${r.name.removeSuffix(\".md\")} \${tr(\"(конфликт {0})\", stamp)}.md",
        ),
        // Телефон: подсказка распознавателя речи — он слушает по-русски (ru-RU), и пример ему нужен русский.
        "app/src/main/java/com/sonnik/pin/ui/QuickAdd.kt" to setOf("Например: «завтра в шесть позвонить маме»"),
        // Телефон: образец состояния в предпросмотре окна обновления — в программе этот текст собирает ядро.
        "app/src/main/java/com/sonnik/pin/ui/UpdateUi.kt" to setOf("GitHub временно ограничил запросы"),
        // Названия встроенных праздников — данные: пишутся в базу и файлы, по ним запись опознаётся.
        "app/src/main/java/com/sonnik/pin/engine/Holidays.kt" to setOf(
            "Новый год",
            "Рождество",
            "Старый Новый год",
            "Татьянин день — День студентов",
            "День святого Валентина",
            "День защитника Отечества",
            "День Сил специальных операций",
            "Международный женский день",
            "День космонавтики",
            "Праздник весны и труда",
            "День Победы",
            "День защиты детей",
            "День России",
            "День молодёжи",
            "День семьи, любви и верности",
            "День ВДВ",
            "День Воздушно-космических сил",
            "День Государственного флага",
            "День знаний",
            "День Сухопутных войск",
            "День пожилых людей",
            "День учителя",
            "День военного связиста",
            "День народного единства",
            "День ракетных войск и артиллерии",
            "День Конституции",
            "День РВСН",
            "Канун Нового года",
        ),
        // Словарь распознавания русского текста: начала названий месяцев в читаемом файле людей.
        "app/src/main/java/com/sonnik/pin/engine/BirthdayText.kt" to setOf(
            "январ", "феврал", "март", "апрел", "ма", "июн", "июл", "август", "сентябр", "октябр", "ноябр", "декабр",
            "мая", "май",
        ),
        // Разбор файлов: «да»/«нет» — логические значения; «без названия» — имя файла записи без заголовка, одно на всех устройствах.
        "app/src/main/java/com/sonnik/pin/engine/MdDoc.kt" to setOf(
            "да",
            "нет",
            "без названия",
        ),
        // Priority.parse узнаёт русские слова из файлов и старой базы.
        "app/src/main/java/com/sonnik/pin/engine/Model.kt" to setOf(
            "низкий",
            "важный",
            "высокий",
        ),
        // Русские названия категорий людей — данные: по ним Relation.known узнаёт категорию, записанную словом. На экран — через tr.
        "app/src/main/java/com/sonnik/pin/engine/Occasions.kt" to setOf(
            "жена",
            "муж",
            "родственник",
            "друг",
            "коллега",
            "знакомый",
        ),
        // Сообщения require/error — программная ошибка, экран их не показывает.
        "app/src/main/java/com/sonnik/pin/engine/Recurrence.kt" to setOf(
            "Интервал должен быть не меньше дня: \$n",
            "Нужен хотя бы один день недели",
            "Недостижимо: в неделе есть нужный день",
            "Число месяца 1–31: \$dayOfMonth",
            "Неверная дата: \$month-\$day",
            "Такой даты нет: \$month-\$day",
        ),
        "app/src/main/java/com/sonnik/pin/engine/LogicalDay.kt" to setOf("Граница дня должна быть в пределах суток: \$boundaryMinutes"),
        // Сообщение исключения TooBig: ловится по типу внутри Archive.readContent и наружу не выходит.
        "app/src/main/java/com/sonnik/pin/data/Archive.kt" to setOf("вложение больше предела"),
        // «Поздравить: » — приставка в названии записи дня рождения: данные, по ней запись узнают.
        "app/src/main/java/com/sonnik/pin/data/RecordEdits.kt" to setOf("Поздравить: \${RuText.nfc(name).trim()}"),
        "app/src/main/java/com/sonnik/pin/data/Repository.kt" to setOf("Поздравить:"),
    )

    fun isAllowed(file: String, literal: String): Boolean = files[file]?.let { ALL in it || literal in it } ?: false
}

/** Русские строки в исходниках программы (без тестов). */
internal object Source {
    val root: File = generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "settings.gradle.kts").isFile && File(it, "desktop/build.gradle.kts").isFile }
        ?: error("не нашёл корень репозитория — запущено из ${System.getProperty("user.dir")}")

    private val dirs = listOf("app/src/main/java", "desktop/src/main/kotlin")

    private val beforeTr = Regex("""(?<!\w)tr\s*\(\s*$""")
    /** Аргумент-форма в `RuText.plural(n, "день", "дня", "дней")`: английские формы даёт таблица ядра, переводить литерал не нужно. */
    private val beforePlural = Regex("""(?<!\w)(?:RuText\s*\.\s*)?plural\s*\([^()]*,\s*$""")
    /** Образец регулярного выражения: по нему узнают слова, пользователю его не показывают. */
    private val beforeRegex = Regex("""(?<!\w)Regex\s*\(\s*$""")
    private val cyrillic = Regex("""[\u0400-\u04FF]""")

    private val all: List<Pair<String, RuLiteral>> by lazy {
        val out = ArrayList<Pair<String, RuLiteral>>()
        for (dir in dirs) {
            File(root, dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                val path = file.relativeTo(root).invariantSeparatorsPath
                if (path.startsWith("app/src/main/java/com/sonnik/pin/engine/En")) return@forEach // сам словарь
                val text = file.readText(Charsets.UTF_8)
                for (raw in KotlinLiterals.scan(text)) {
                    if (!cyrillic.containsMatchIn(raw.value)) continue
                    val before = text.substring(maxOf(0, raw.start - 40), raw.start)
                    // Перед формой множественного числа стоят её сестры и первый аргумент — окно шире.
                    val beforeForm = text.substring(maxOf(0, raw.start - 200), raw.start)
                    out += path to RuLiteral(
                        value = raw.value,
                        template = raw.template,
                        wrapped = beforeTr.containsMatchIn(before),
                        line = text.substring(0, raw.start).count { it == '\n' },
                        pluralForm = beforePlural.containsMatchIn(beforeForm),
                        regex = beforeRegex.containsMatchIn(before),
                    )
                }
            }
        }
        out
    }

    fun ruLiterals(): List<Pair<String, RuLiteral>> = all
}
