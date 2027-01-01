package com.sonnik.pin.engine

import java.time.OffsetDateTime

/**
 * Небольшой разбор markdown для предпросмотра: заголовки, списки, чекбоксы, цитаты, код, жирный/курсив, ссылки,
 * человек в тексте — «[[Аня]]». Не стремится к полной CommonMark — только то, что пишут в заметках к задачам. Отрисовка — в Compose.
 *
 * Вложенность списков — два пробела на уровень, как пишет сам Pin (в CommonMark — три-четыре): отступ в три пробела
 * здесь не поддерживается сознательно, это закреплено тестами.
 */
object Markdown {
    sealed interface Inline {
        val text: String

        data class Plain(override val text: String) : Inline
        data class Bold(override val text: String) : Inline
        data class Italic(override val text: String) : Inline
        data class BoldItalic(override val text: String) : Inline
        data class Strike(override val text: String) : Inline
        data class Code(override val text: String) : Inline
        data class Link(override val text: String, val url: String) : Inline

        /** Человек в тексте — «[[Аня]]», как ссылка Obsidian; [text] — имя без скобок. */
        data class Mention(override val text: String, val label: String = text) : Inline
    }

    sealed interface Block {
        data class Heading(val level: Int, val inlines: List<Inline>) : Block
        data class Paragraph(val inlines: List<Inline>) : Block
        /** Пункт списка; [marker] — «•» или «1.». [indent] — уровень вложенности. */
        data class Item(val indent: Int, val marker: String, val inlines: List<Inline>) : Block
        /**
         * Чекбокс `- [ ]` / `- [x]` или нумерованный `1. [ ]`; [line] — номер строки в исходном тексте, чтобы отметить его.
         * [number] — маркер нумерованного пункта как в исходнике («1.», «12)»); null — маркированный «-», «*», «+».
         * [doneAt] — момент отметки из конца строки (см. [DONE_MARK]); null — его нет, отметка старой версии или строка не отмечена.
         */
        data class Task(
            val indent: Int,
            val checked: Boolean,
            val inlines: List<Inline>,
            val line: Int,
            val number: String? = null,
            val doneAt: Long? = null,
        ) : Block
        data class Quote(val inlines: List<Inline>) : Block
        data class Code(val text: String) : Block
        data object Rule : Block
    }

    /** Чекбокс: маркированный `- [ ]` или нумерованный `1. [ ]` (число до трёх знаков, «.» или «)») — «[/]» и «[!]» не считаются. */
    private val TASK = Regex("""^(\s*)([-*+]|\d{1,3}[.)])\s+\[([ xXхХ])]\s?(.*)$""")
    /**
     * Момент отметки в конце строки пункта — « ✅ 2026-12-16T06:30:00Z». Пишет его правило сохранения
     * ([com.sonnik.pin.data.TaskEdits]), когда пункт отмечают; момент — в UTC, как все моменты в файлах, читается и со
     * смещением пояса. Только дата без времени («✅ 2026-12-16», как пишет плагин Tasks в Obsidian) — не момент: остаётся текстом.
     */
    private val DONE_MARK = Regex("""[ \t]+✅[ \t]*(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2}))[ \t]*$""")
    private val BULLET = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val ORDERED = Regex("""^(\s*)(\d{1,3})[.)]\s+(.*)$""")
    private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val RULE = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")
    /** Забор кода — три и больше бэктиков или тильд (CommonMark). */
    internal val FENCE = Regex("""^\s*(`{3,}|~{3,})""")

    /** Закрывает ли строка забор [open]: тот же знак, не короче. */
    internal fun closesFence(line: String, open: String): Boolean =
        FENCE.find(line)?.groupValues?.get(1)?.let { it[0] == open[0] && it.length >= open.length } == true

    /**
     * Какие строки — код внутри забора. Чекбоксы там пример, а не пункты: счётчик, снятие галочек и переключение
     * одной строки их не видят, как и разбор ([parse]). Забор из четырёх бэктиков не закрывается тремя изнутри.
     */
    private fun codeLines(lines: List<String>): BooleanArray {
        val inCode = BooleanArray(lines.size)
        var fence: String? = null
        for (i in lines.indices) {
            val open = FENCE.find(lines[i])?.groupValues?.get(1)
            if (fence == null) {
                fence = open
            } else if (open != null && closesFence(lines[i], fence)) {
                inCode[i] = true
                fence = null
                continue
            }
            inCode[i] = fence != null
        }
        return inCode
    }

    fun parse(text: String): List<Block> {
        val lines = text.replace("\r\n", "\n").split('\n')
        val blocks = ArrayList<Block>()
        val paragraph = StringBuilder()
        fun flush() {
            if (paragraph.isNotEmpty()) {
                blocks += Block.Paragraph(inline(paragraph.toString()))
                paragraph.clear()
            }
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val open = FENCE.find(line)?.groupValues?.get(1)
            if (open != null) {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !closesFence(lines[i], open)) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i])
                    i++
                }
                blocks += Block.Code(code.toString())
                i++
                continue
            }
            val task = TASK.matchEntire(line)
            val heading = HEADING.matchEntire(line)
            val bullet = BULLET.matchEntire(line)
            val ordered = ORDERED.matchEntire(line)
            when {
                line.isBlank() -> flush()
                task != null -> {
                    flush()
                    val (indent, marker, mark, rest) = task.destructured
                    // Момент отметки — не текст пункта: на экран он идёт отдельно ([Block.Task.doneAt]).
                    val (text, doneAt) = splitDoneMark(rest)
                    blocks += Block.Task(level(indent), mark != " ", inline(text), i, marker.takeIf { it[0].isDigit() }, if (mark == " ") null else doneAt)
                }
                RULE.matches(line) -> { flush(); blocks += Block.Rule }
                heading != null -> {
                    flush()
                    blocks += Block.Heading(heading.groupValues[1].length, inline(heading.groupValues[2]))
                }
                bullet != null -> {
                    flush()
                    blocks += Block.Item(level(bullet.groupValues[1]), "•", inline(bullet.groupValues[2]))
                }
                ordered != null -> {
                    flush()
                    blocks += Block.Item(level(ordered.groupValues[1]), ordered.groupValues[2] + ".", inline(ordered.groupValues[3]))
                }
                line.trimStart().startsWith(">") -> {
                    flush()
                    blocks += Block.Quote(inline(line.trimStart().removePrefix(">").trimStart()))
                }
                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(line.trim())
                }
            }
            i++
        }
        flush()
        return blocks
    }

    private fun level(indent: String): Int = indent.replace("\t", "    ").length / 2

    /**
     * Человек в тексте — «[[Аня]]». После имени может стоять подпись, как в ссылках Obsidian («[[Аня|А.]]»):
     * разбор её не сохраняет.
     */
    private const val MENTION_PATTERN = """\[\[([^\[\]|]+)(?:\|[^\[\]]*)?]]"""
    private fun documentTarget(target: String) = target.substringBefore('/', "") in DOCUMENT_PATHS
    private val DOCUMENT_PATHS = setOf(
        "notes", "tasks", "plans", "people", "lists", "moments", "habits", "gifts", "holidays", "birthdays",
    )

    /**
     * Выражение без ссылки «[текст](адрес)», без курсива и без жирного «__текст__»: их ищут [LinkScan], [ItalicScan]
     * и [BoldScan]. В общем выражении ссылки и курсив работали квадратично — на строке из тысяч «[» без «](» или из тысяч
     * незакрытых «*» каждый знак искал свою пару до конца строки (50 000 знаков — 15 секунд): такое описание,
     * вставленное из чужого файла, замораживало приложение.
     */
    private val INLINE = Regex(
        """\*\*\*(.+?)\*\*\*""" + // 1 жирный курсив
            """|\*\*(.+?)\*\*""" + // 2 жирный
            """|~~(.+?)~~""" + // 3 зачёркнутый
            """|`([^`]+)`""" + // 4 код
            """|((?i:https?)://[^\s<>()]+[^\s<>().,;:!?'"»])""" + // 5 голая ссылка — и «HTTPS://»
            "|" + MENTION_PATTERN, // 6 человек «[[Аня]]»
    )

    fun inline(text: String): List<Inline> {
        val out = ArrayList<Inline>()
        val links = LinkScan(text)
        val italics = ItalicScan(text)
        val bolds = BoldScan(text)
        var link = links.next(0)
        var italic = italics.next(0)
        var bold = bolds.next(0)
        var pos = 0
        var m = INLINE.find(text)
        val code = WikiLinks.CodeScan(text)
        // Берётся то, что начинается раньше. Начала совпали — решает порядок веток прежнего общего выражения: жирный
        // (в том числе «__текст__») и жирный курсив раньше курсива, ссылка раньше человека «[[Аня]]». Ссылка начинается
        // не тем знаком, что жирный и курсив, — в одном месте с ними не встречается.
        while (m != null || link != null || italic != null || bold != null) {
            val regexAt = m?.range?.first ?: Int.MAX_VALUE
            val at = minOf(regexAt, link?.start ?: Int.MAX_VALUE, italic?.start ?: Int.MAX_VALUE, bold?.start ?: Int.MAX_VALUE)
            val end: Int
            when {
                bold != null && bold.start == at -> {
                    if (bold.start > pos) out += Inline.Plain(text.substring(pos, bold.start))
                    out += Inline.Bold(text.substring(bold.start + 2, bold.end - 2))
                    end = bold.end
                    bold = bolds.next(end)
                }
                italic != null && italic.start == at && regexAt != at -> {
                    if (italic.start > pos) out += Inline.Plain(text.substring(pos, italic.start))
                    out += Inline.Italic(text.substring(italic.start + 1, italic.end - 1))
                    end = italic.end
                    italic = italics.next(end)
                }
                link != null && link.start == at -> {
                    if (link.start > pos) out += Inline.Plain(text.substring(pos, link.start))
                    // Ссылка, которую не открывают (javascript:, неизвестная схема, путь внутри папки), — текст: нажимать нечего;
                    // адрес без схемы, если это сайт, — со схемой (см. [safeUrl]).
                    val url = safeUrl(text.substring(link.urlStart, link.urlEnd))
                    out += if (url == null) {
                        Inline.Plain(text.substring(link.start, link.end))
                    } else {
                        Inline.Link(text.substring(link.start + 1, link.textEnd), url)
                    }
                    end = link.end
                    link = links.next(end)
                }
                else -> {
                    val match = m!!
                    if (match.range.first > pos) out += Inline.Plain(text.substring(pos, match.range.first))
                    val g = match.groupValues
                    out += when {
                        g[1].isNotEmpty() -> Inline.BoldItalic(g[1])
                        g[2].isNotEmpty() -> Inline.Bold(g[2])
                        g[3].isNotEmpty() -> Inline.Strike(g[3])
                        g[4].isNotEmpty() -> Inline.Code(g[4])
                        g[5].isNotEmpty() -> Inline.Link(g[5], g[5])
                        !code.isProse(match.range.first) -> Inline.Plain(match.value)
                        else -> if (documentTarget(g[6])) {
                            Inline.Mention(g[6], match.value.removeSuffix("]]").substringAfter('|', g[6]))
                        } else Inline.Mention(mentionName(g[6]))
                    }
                    end = match.range.last + 1
                }
            }
            // Кусок мог начаться раньше и накрыть начало уже найденного — оно больше не начинается своим знаком; ищем следующее после него.
            pos = end
            if (m != null && m.range.first < pos) m = INLINE.find(text, pos)
            if (link != null && link.start < pos) link = links.next(pos)
            if (italic != null && italic.start < pos) italic = italics.next(pos)
            if (bold != null && bold.start < pos) bold = bolds.next(pos)
        }
        if (pos < text.length) out += Inline.Plain(text.substring(pos))
        return out
    }

    /** Буква или цифра — любая, не только латиница (так же считает CommonMark). */
    private fun isLetterOrDigit(c: Char): Boolean = Character.isLetterOrDigit(c)

    /** Граница слова для курсива и жирного «__»: буква или цифра (любой алфавит) и «_». */
    private fun isWord(c: Char): Boolean = c == '_' || isLetterOrDigit(c)

    /** Как `\s` в выражениях: пробел и остальные пробельные знаки ASCII. */
    private fun isSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C'

    /** Конец строки для «.» в выражениях: «.» не берёт ни один из этих знаков. */
    private fun isLineEnd(c: Char): Boolean = c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029'

    /**
     * Ссылки «[текст](адрес)» по очереди, слева направо: текст — до первой «]» и не пустой, за ней «(», адрес не пустой,
     * закрывающая скобка сразу за адресом. Адрес — до первой непарной «)» или пробела (скобки считаются парами, как в
     * CommonMark: `https://x/(y)`) либо в угловых скобках — `[a](<https://x/(y)>)`, до «>». Где стоит первая «]» и где
     * кончается пробелами адрес, запоминается, а не ищется заново от каждой «[».
     */
    private class LinkScan(private val text: String) {
        /** Границы: [start] — «[», [textEnd] — «]», [urlStart]..[urlEnd] — адрес, [end] — сразу после «)». */
        class Found(val start: Int, val textEnd: Int, val urlStart: Int, val urlEnd: Int, val end: Int)

        /** Откуда искать следующую «[». */
        private var from = 0

        /** Первая «]» в просмотренном отрезке (−1 — не найдена); [seenClose] — докуда просмотрено. */
        private var close = -1
        private var seenClose = 0

        /** Первый пробельный знак (или конец строки) не меньше запроса — адрес не может его пересечь. */
        private val spaceEnd = Seek(text) { isSpace(text[it]) }

        /** Слово, в котором уже найдены пары скобок: [wordFrom]..[wordTo]; [matchOf] — для «(» на [i] индекс её «)» + 1, 0 — пары нет. */
        private var wordFrom = -1
        private var wordTo = -1
        private var matchOf = IntArray(0)

        /** Следующая ссылка, начинающаяся не раньше [at]: взятая целиком — после неё, накрытая — с места, где кончилось накрывшее. */
        fun next(at: Int): Found? {
            var p = text.indexOf('[', maxOf(from, at))
            while (p >= 0) {
                val c = closing(p)
                if (c >= p + 2 && c + 1 < text.length && text[c + 1] == '(') {
                    val d = destination(c + 1)
                    if (d != null) {
                        from = p + 1
                        return Found(p, c, d[0], d[1], d[2])
                    }
                }
                p = text.indexOf('[', p + 1)
            }
            from = text.length
            return null
        }

        /** Первая «]» после [p]: поиск продолжается с места прошлой находки, а не с начала строки. */
        private fun closing(p: Int): Int {
            if (close in 0..p) {
                close = -1
                seenClose = maxOf(seenClose, p + 1)
            }
            if (close < 0) {
                close = text.indexOf(']', maxOf(seenClose, p + 1))
                seenClose = if (close < 0) text.length else close + 1
            }
            return close
        }

        /**
         * Адрес после «(» на [open]: [urlStart], [urlEnd] и место сразу после «)»; null — адреса нет. В угловых скобках —
         * до «>» без пробелов; иначе до парной скобки, и раньше не должно встретиться ни одного пробела.
         */
        private fun destination(open: Int): IntArray? {
            if (open + 1 < text.length && text[open + 1] == '<') {
                var i = open + 2
                while (i < text.length && text[i] != '>' && !isSpace(text[i])) i++
                return if (i > open + 2 && i + 1 < text.length && text[i] == '>' && text[i + 1] == ')') intArrayOf(open + 2, i, i + 2) else null
            }
            val e = closeParen(open)
            return if (e > open + 1 && e < text.length && e < spaceEnd.first(open + 1)) intArrayOf(open + 1, e, e + 1) else null
        }

        /** «)», парная «(» на [open], или длина строки (пары нет: «[a]((b)» — не ссылка). */
        private fun closeParen(open: Int): Int {
            if (open !in wordFrom until wordTo) scanParens(open)
            val m = matchOf[open - wordFrom]
            return if (m == 0) text.length else m - 1
        }

        /**
         * Пары скобок слова с «(» на [at] (слова — отрезки без пробелов, адрес слова не пересекает) — один проход со стеком.
         * Запросы идут по словам слева направо, поэтому каждое слово разбирается один раз, а не заново от каждой «[».
         */
        private fun scanParens(at: Int) {
            var s = at
            while (s > 0 && !isSpace(text[s - 1])) s--
            var e = at
            while (e < text.length && !isSpace(text[e])) e++
            val match = IntArray(e - s)
            val stack = IntArray(e - s)
            var top = 0
            for (i in s until e) {
                when (text[i]) {
                    '(' -> { stack[top++] = i }
                    ')' -> if (top > 0) match[stack[--top] - s] = i + 1
                }
            }
            wordFrom = s
            wordTo = e
            matchOf = match
        }
    }

    /**
     * Первый знак не меньше [q], удовлетворяющий [test] (длина строки — такого нет). Запросы идут по возрастанию,
     * поэтому поиск продолжается с места прошлой находки, а не с начала строки.
     */
    private class Seek(private val text: String, private val test: (Int) -> Boolean) {
        private var found = -1
        private var seen = 0

        fun first(q: Int): Int {
            if (found in 0 until q) {
                found = -1
                seen = maxOf(seen, q)
            }
            if (found < 0) {
                var i = maxOf(seen, q)
                while (i < text.length && !test(i)) i++
                found = i
                seen = i + 1
            }
            return found
        }
    }

    /**
     * Жирный «__текст__» по очереди, слева направо — только по границам слова, как в CommonMark: открывающий «__» не стоит
     * сразу после буквы или цифры, закрывающий — сразу перед ними (любой алфавит); между ними хотя бы один знак на той же
     * строке. Без границ «foo__bar__baz» распадался на «foo», жирный «bar» и «baz». В выражении с такими границами
     * (взгляд назад и вперёд) строка из тысяч «x __a» работала квадратично — каждый открывающий искал закрывающий до конца
     * строки; здесь закрывающие знаки и конец строки запоминаются, а не ищутся заново.
     */
    private class BoldScan(private val text: String) {
        /** [start] — открывающий «__», [end] — сразу после закрывающего. */
        class Found(val start: Int, val end: Int)

        /** Откуда искать следующий открывающий знак. */
        private var from = 0
        private val close = Seek(text) { q -> q + 1 < text.length && text[q] == '_' && text[q + 1] == '_' && (q + 2 == text.length || !isLetterOrDigit(text[q + 2])) }
        private val lineEnd = Seek(text) { isLineEnd(text[it]) }

        /** Следующий жирный, начинающийся не раньше [at] (взятый целиком — после него; накрытый — с места, где кончилось накрывшее). */
        fun next(at: Int): Found? {
            var p = maxOf(from, at)
            while (p + 2 < text.length) {
                if (text[p] == '_' && text[p + 1] == '_' && (p == 0 || !isLetterOrDigit(text[p - 1]))) {
                    val q = close.first(p + 3)
                    if (q < text.length && q + 1 < lineEnd.first(p + 2)) {
                        from = p + 1
                        return Found(p, q + 2)
                    }
                }
                p++
            }
            from = text.length
            return null
        }
    }

    /**
     * Курсив «*текст*» и «_текст_» по очереди, слева направо — то же правило, что у веток прежнего общего выражения
     * `(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?!\w)` и `(?<!\w)_(?!\s)(.+?)(?<!\s)_(?!\w)`: открывающий знак — не после буквы,
     * цифры или «_» (для «*» — ещё и не после «*») и не перед пробелом; закрывающий — не после пробела и не перед буквой
     * или цифрой, на той же строке; между ними хотя бы один знак. Буквы и цифры — любого алфавита ([isWord]): «слово*курсив*слово»
     * остаётся текстом, как и «word*italic*word». Открывающий без пары был бедой: на строке из тысяч « *a» каждый искал
     * закрывающий до конца строки. Здесь закрывающий знак и конец строки запоминаются, а не ищутся заново.
     */
    private class ItalicScan(private val text: String) {
        /** [start] — открывающий знак, [end] — сразу после закрывающего; [underscore] — «_текст_», иначе «*текст*». */
        class Found(val start: Int, val end: Int, val underscore: Boolean)

        /** Откуда искать следующий открывающий знак. */
        private var from = 0
        private val starClose = Seek(text) { closes(it, '*') }
        private val underClose = Seek(text) { closes(it, '_') }
        private val lineEnd = Seek(text) { isLineEnd(text[it]) }

        /** Следующий курсив, начинающийся не раньше [at] (взятый целиком — после него; накрытый — с места, где кончилось накрывшее). */
        fun next(at: Int): Found? {
            var p = maxOf(from, at)
            while (p < text.length) {
                val c = text[p]
                if ((c == '*' || c == '_') && opens(p, c)) {
                    val close = (if (c == '*') starClose else underClose).first(p + 2)
                    if (close < text.length && close < lineEnd.first(p + 1)) {
                        from = p + 1
                        return Found(p, close + 1, c == '_')
                    }
                }
                p++
            }
            from = text.length
            return null
        }

        /** Открывающий знак [c] на [p]: не после буквы, цифры или «_» (для «*» — ещё и не после «*»), не перед пробелом и не в конце строки. */
        private fun opens(p: Int, c: Char): Boolean =
            p + 1 < text.length && !isSpace(text[p + 1]) &&
                (p == 0 || !(isWord(text[p - 1]) || (c == '*' && text[p - 1] == '*')))

        /** Закрывающий знак [c] на [q]: не после пробела и не перед буквой или цифрой. */
        private fun closes(q: Int, c: Char): Boolean =
            text[q] == c && !isSpace(text[q - 1]) && (q + 1 == text.length || !isWord(text[q + 1]))
    }

    /** Имя из цели ссылки Obsidian: «[[Папка/Аня#Заголовок]]», «[[Аня^12]]» → «Аня». */
    fun mentionName(target: String): String = WikiLinks.withoutHeading(target.trim().substringAfterLast('/')).substringBefore('^').trim()

    /** Имена в упоминании и у человека совпадают — без разницы регистра и «е»/«ё»: «[[аня]]» — тоже Аня. */
    fun sameName(a: String, b: String): Boolean = Search.normalize(a) == Search.normalize(b)

    /**
     * «[[Старое имя]]» → «[[Новое имя]]» по всему тексту, остальное не меняется. Старого имени в тексте нет — null.
     * Ссылку узнаём и с папкой, и с частью после «#» или «^» («[[Люди/Аня#Заметки]]»): меняется только имя;
     * подпись после «|» («[[аня|А.]]») снимается — она была у прежнего имени.
     */
    fun renameMention(text: String, from: String, to: String, personId: String? = null): String? {
        if ("[[" !in text) return null
        var start = 0
        val out = StringBuilder()
        WikiLinks.visit(text) { _, _, offset, m ->
            val (embed, target, alias) = m.destructured
            if (documentTarget(target) || !sameName(mentionName(target), from)) return@visit
            val nameStart = target.lastIndexOf('/') + 1
            val rest = target.substring(nameStart)
            val tail = rest.drop(WikiLinks.withoutHeading(rest).substringBefore('^').length)
            out.append(text, start, offset + m.range.first).append(embed).append("[[")
            if (personId == null) out.append(target.take(nameStart)).append(to.trim()).append(tail)
            else out.append("people/").append(personId).append(tail).append('|').append(alias.ifBlank { to.trim() })
            out.append("]]")
            start = offset + m.range.last + 1
        }
        return if (start == 0) null else out.append(text, start, text.length).toString()
    }

    /**
     * Поручить строку чекбокса [line] человеку: «[[Имя]]» встаёт в конец текста пункта вместо прежнего (момент отметки, если
     * он есть, остаётся за именем). Имени нет (null) — упоминание снимается. Строка — не чекбокс или менять нечего: тот же текст.
     */
    fun setMention(text: String, line: Int, name: String?, isPerson: (String) -> Boolean = { true }): String {
        val current = text.split('\n').getOrNull(line) ?: return text
        val bare = current.removeSuffix("\r")
        val next = mentioned(bare, name, isPerson)?.plus(if (bare == current) "" else "\r") ?: return text
        if (next == current) return text
        val lines = text.split('\n').toMutableList()
        lines[line] = next
        return lines.joinToString("\n")
    }

    /** Почему именем нельзя пользоваться в упоминаниях `[[Имя]]`: null — имя подходит. Одно правило для редакторов и импорта. */
    fun nameProblem(name: String): String? = when {
        name.isBlank() -> tr("Напишите имя")
        name.any { it == '[' || it == ']' || it == '|' } -> tr("Имя не может содержать знаки [ ] |")
        else -> null
    }

    /** Подпись пункта без номера, флажка и служебной даты выполнения. */
    fun withoutListMarker(line: String): String {
        val task = TASK.matchEntire(line)
        return if (task != null) withoutDoneMark(task.groupValues[4])
            else line.drop(listContentStart(line) ?: 0)
    }

    /** Начало текста после маркера списка, включая нумерованные строки и отступы. */
    private fun listContentStart(line: String): Int? =
        BULLET.matchEntire(line)?.groups?.get(2)?.range?.first
            ?: ORDERED.matchEntire(line)?.groups?.get(3)?.range?.first

    /**
     * Кнопки «☐ пункт» и «• список». В тексте оформляем текущую строку, из просмотра
     * (курсор отсутствует) дописываем в конец. У готового пункта продолжаем список ниже.
     * Возвращаем текст и место для ввода, не трогая галочки, отметки времени и поручения.
     */
    fun insertListItem(text: String, cursor: Int?, checkbox: Boolean): Pair<String, Int> {
        val at = (cursor ?: text.length).coerceIn(0, text.length)
        val start = text.lastIndexOf('\n', at - 1) + 1
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        val line = text.substring(start, end).removeSuffix("\r")
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        val content = listContentStart(line)
        val task = TASK.matchEntire(line)
        val box = if (checkbox) "[ ] " else ""

        fun insert(pos: Int, prefix: String, caret: Int = pos) =
            text.replaceRange(pos, pos, prefix) to (caret + prefix.length)

        val lineEnd = start + line.length
        val newline = if ("\r\n" in text) "\r\n" else "\n"
        if (content == null) {
            if (cursor == null && line.isNotBlank()) return insert(lineEnd, newline + "- " + box)
            val pos = start + indent.length
            return insert(pos, "- " + box, maxOf(pos, at))
        }

        val pos = start + content
        val empty = if (task == null) line.substring(content).isBlank()
            else task.groupValues[3] == " " && task.groupValues[4].isBlank()
        // Пустой пункт можно переоформить, но не вкладывать второй маркер в первый.
        if (empty) return text.replaceRange(pos, lineEnd, box) to (pos + box.length)
        if (cursor != null && checkbox && task == null) {
            // Сохраняем маркер, например «2) хлеб» → «2) [ ] хлеб».
            return insert(pos, box, maxOf(pos, at))
        }
        val bullet = line.substring(indent.length, content).trimEnd()
        val next = if (bullet.first().isDigit()) "${bullet.dropLast(1).toInt() + 1}${bullet.last()}" else bullet
        return insert(lineEnd, newline + indent + next + " " + box)
    }

    /**
     * Поставить человека на строку с курсором [cursor]: строка становится (или остаётся) пунктом «- [ ]» или «1. [ ]»,
     * «[[Имя]]» встаёт в её конец вместо прежнего. Возвращает новый текст и курсор сразу после имени; null — в имени
     * есть «[», «]» или «|», из них упоминания не собрать.
     */
    fun insertMention(text: String, cursor: Int, name: String, isPerson: (String) -> Boolean = { true }): Pair<String, Int>? {
        if (nameProblem(if (name.startsWith("people/")) name.substringAfter('|') else name) != null) return null
        val at = cursor.coerceIn(0, text.length)
        val start = if (at == 0) 0 else text.lastIndexOf('\n', at - 1) + 1
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        val raw = text.substring(start, end).removeSuffix("\r")
        val content = listContentStart(raw)
        val line = when {
            TASK.matches(raw) -> raw
            // Пункт списка «- текст» или «1. текст» становится чекбоксом: отступ и маркер остаются.
            content != null -> raw.replaceRange(content, content, "[ ] ")
            // Пустая строка или просто текст — новый пункт «- [ ]».
            else -> if (raw.isBlank()) "- [ ]" else "- [ ] " + raw.trim()
        }
        val next = mentioned(line, name, isPerson) ?: return null
        val cr = if (end > start + raw.length) "\r" else ""
        // Курсор — сразу после имени; момент отметки в конце строки остаётся позади.
        return (text.substring(0, start) + next + cr + text.substring(end)) to (start + next.length - DONE_MARK.find(next)?.value.orEmpty().length)
    }

    /**
     * Строка чекбокса с человеком в конце текста пункта (имени нет — без него); null — строка не чекбокс. Одно упоминание
     * в строке — поручение, оно и заменяется (где бы ни стояло). Несколько («Позвонить [[Борис]] и [[Вика]]») — все остаются,
     * новый человек добавляется в конец: раньше новая фамилия стирала их все. Момент отметки в конце строки — после имени.
     */
    private fun mentioned(line: String, name: String?, isPerson: (String) -> Boolean): String? {
        val who = name?.trim()?.takeIf(String::isNotEmpty)
        // Короткие ссылки на заметки тоже выглядят как [[Имя]]. Меняем только реальные поручения.
        val found = mutableListOf<MatchResult>()
        WikiLinks.visit(line) { _, _, _, match ->
            val (embed, target) = match.destructured
            if (embed.isEmpty() && (target.startsWith("people/") || !documentTarget(target) && isPerson(mentionName(target)))) {
                found += match
            }
        }
        // Уже упомянут в тексте пункта — вторая ссылка не нужна.
        if (who != null && found.size > 1 && found.any {
            val target = it.groupValues[2]
            if (target.startsWith("people/")) target == who.substringBefore('|')
            else sameName(mentionName(target), who.substringAfter('|'))
        }) return line
        val mark = DONE_MARK.find(line)?.value.orEmpty()
        val body = line.dropLast(mark.length)
        // Удаляем только распознанные ссылки, сохраняя буквальные примеры и отступ строки.
        val bare = if (found.isEmpty() || (who != null && found.size > 1)) body.trimEnd() else buildString {
            var start = 0
            for (match in found) {
                val at = match.range.first
                append(body, start, at)
                start = match.range.last + 1
                if (endsWith(' ') && body.getOrNull(start) == ' ') start++
            }
            append(body, start, body.length)
        }.trimEnd()
        if (!TASK.matches(bare)) return null
        return bare + (who?.let { " [[$it]]" } ?: "") + mark
    }

    /** Текст пункта ([rest] — то, что за галочкой) без момента отметки и сам момент (epoch millis); момента нет — [rest] и null. */
    fun splitDoneMark(rest: String): Pair<String, Long?> {
        if ('✅' !in rest) return rest to null
        val m = DONE_MARK.find(rest) ?: return rest to null
        val at = runCatching { OffsetDateTime.parse(m.groupValues[1]).toInstant().toEpochMilli() }.getOrNull() ?: return rest to null
        return rest.substring(0, m.range.first) to at
    }

    fun withoutDoneMark(rest: String): String = splitDoneMark(rest).first

    /**
     * Строка пункта заново по её разбору [m] ([TASK], строка без «\r» в конце): галочка — [check], прежний момент отметки снят,
     * [doneAt] не null — записан момент. Отступ, маркер, номер, текст пункта и «\r» на месте.
     */
    private fun taskLine(line: String, m: MatchResult, check: Char, doneAt: Long? = null): String {
        val bare = line.removeSuffix("\r")
        return bare.substring(0, m.groups[3]!!.range.first) + check + bare.substring(m.groups[3]!!.range.first + 1, m.groups[4]!!.range.first) +
            withoutDoneMark(m.groupValues[4]) + (if (doneAt == null) "" else " ✅ " + MdDoc.formatInstant(doneAt)) + line.substring(bare.length)
    }

    /**
     * Моменты отметки подпунктов в новом описании [next] — по сравнению с прежним [old]. Строка, что была не отмечена и стала
     * отмеченной, — тот же пункт (текст совпадает), — получает момент [at], если у неё его ещё нет. Не отмеченная строка
     * момента не носит: устаревший снимается. Прочие строки не трогаются: отмеченная прежде без момента (отметка старой версии
     * или руками в файле) его не получает. Нечего менять — та же строка [next], а не копия.
     */
    fun stampChecks(old: String, next: String, at: Long): String {
        val before = old.split('\n')
        val after = next.split('\n')
        val code = codeLines(after)
        val lines = after.toMutableList()
        var changed = false
        for (i in lines.indices) {
            if (code[i]) continue
            val m = TASK.matchEntire(lines[i].removeSuffix("\r")) ?: continue
            val (text, doneAt) = splitDoneMark(m.groupValues[4])
            val was = before.getOrNull(i)?.removeSuffix("\r")?.let(TASK::matchEntire)
            val checked = m.groupValues[3] != " "
            when {
                checked && doneAt == null && was != null && was.groupValues[3] == " " && withoutDoneMark(was.groupValues[4]) == text -> {
                    lines[i] = taskLine(lines[i], m, m.groupValues[3][0], at)
                    changed = true
                }
                !checked && doneAt != null -> {
                    lines[i] = taskLine(lines[i], m, m.groupValues[3][0])
                    changed = true
                }
            }
        }
        return if (changed) lines.joinToString("\n") else next
    }

    /** Описание без моментов отметки — текст пунктов как был: для календаря, где метка — мусор. */
    fun withoutDoneMarks(text: String): String {
        if ('✅' !in text) return text
        return text.split('\n').joinToString("\n") { line ->
            val m = TASK.matchEntire(line.removeSuffix("\r")) ?: return@joinToString line
            if (splitDoneMark(m.groupValues[4]).second == null) line else taskLine(line, m, m.groupValues[3][0])
        }
    }

    /**
     * Переключить чекбокс в строке [line] исходного текста (маркированный или нумерованный). Если там не чекбокс (или пример
     * в блоке кода) — текст не меняется. Момент отметки уходит вместе с галочкой; отмеченной строке его даёт сохранение
     * ([stampChecks]).
     */
    fun toggleTask(text: String, line: Int): String {
        val lines = text.split('\n').toMutableList()
        val current = lines.getOrNull(line) ?: return text
        val m = TASK.matchEntire(current.removeSuffix("\r")) ?: return text
        if (codeLines(lines).getOrNull(line) == true) return text
        lines[line] = taskLine(current, m, if (m.groupValues[3] == " ") 'x' else ' ')
        return lines.joinToString("\n")
    }

    /**
     * Снять все галочки: новый повтор периодической задачи начинается с чистого списка. Текст пунктов, отступы
     * и маркеры (в том числе номера) остаются как были, строки без чекбокса не меняются; моменты отметки уходят с галочками.
     * Пример внутри блока кода — не пункт, его не трогаем. Нечего снимать — тот же текст.
     */
    fun resetChecklist(text: String): String {
        val lines = text.split('\n').toMutableList()
        val code = codeLines(lines)
        var changed = false
        for (i in lines.indices) {
            if (code[i]) continue
            val line = lines[i]
            val m = TASK.matchEntire(line.removeSuffix("\r")) ?: continue
            // Не отмеченная строка без момента — уже чистая.
            if (m.groupValues[3] == " " && splitDoneMark(m.groupValues[4]).second == null) continue
            lines[i] = taskLine(line, m, ' ')
            changed = true
        }
        return if (changed) lines.joinToString("\n") else text
    }

    /** Пункт, который продолжается по Enter: чекбокс (с номером или без), маркированный, нумерованный или цитата. */
    private val CONTINUE = Regex("""^(\s*)([-*+] \[[ xXхХ]] |(\d{1,3})([.)]) \[[ xXхХ]] |[-*+] |(\d{1,3})([.)]) |> )(.*)$""")

    /**
     * Продолжение списка по Enter: [before] — текст до нажатия, [after] — после, [cursor] — курсор после.
     * Если вставлен ровно один перенос строки после пункта списка — новая строка получает тот же маркер
     * (чекбокс — пустой, номер — следующий). Перенос после пустого пункта убирает маркер и заканчивает список.
     * Возвращает новый текст и курсор или null, если делать ничего не нужно.
     */
    fun continueList(before: String, after: String, cursor: Int): Pair<String, Int>? {
        if (after.length != before.length + 1 || cursor < 1 || cursor > after.length || after[cursor - 1] != '\n') return null
        if (after.removeRange(cursor - 1, cursor) != before) return null
        val lineStart = after.lastIndexOf('\n', cursor - 2).let { if (cursor < 2) 0 else it + 1 }
        val line = after.substring(lineStart, cursor - 1)
        val m = CONTINUE.matchEntire(line) ?: return null
        val indent = m.groupValues[1]
        val marker = m.groupValues[2]
        val rest = m.groupValues[7]
        // Пустой пункт: Enter заканчивает список — маркер стирается, нового переноса нет.
        if (rest.isBlank() && after.substring(cursor).let { it.isEmpty() || it.startsWith("\n") }) {
            val text = after.substring(0, lineStart) + after.substring(cursor)
            return text to lineStart
        }
        val next = when {
            // Нумерованный чекбокс продолжается пустым чекбоксом со следующим номером.
            m.groupValues[3].isNotEmpty() -> "${m.groupValues[3].toInt() + 1}${m.groupValues[4]} [ ] "
            m.groupValues[5].isNotEmpty() -> "${m.groupValues[5].toInt() + 1}${m.groupValues[6]} "
            marker.contains('[') -> marker.substring(0, marker.indexOf('[')) + "[ ] "
            else -> marker
        }
        val insert = indent + next
        return (after.substring(0, cursor) + insert + after.substring(cursor)) to (cursor + insert.length)
    }

    /** Сколько подпунктов отмечено и сколько всего — для подписи «☑ 2/5». Пример в блоке кода не считается. */
    fun checklist(text: String): Pair<Int, Int> {
        val lines = text.split('\n')
        val code = codeLines(lines)
        var done = 0
        var total = 0
        for (i in lines.indices) {
            if (code[i]) continue
            val m = TASK.matchEntire(lines[i].removeSuffix("\r")) ?: continue
            total++
            if (m.groupValues[3] != " ") done++
        }
        return done to total
    }

    /**
     * Текст подпункта в строке [line] описания — каким его узнаёт комментарий к пункту ([com.sonnik.pin.engine.Comments]):
     * без галочки и метки момента, разметка и скобки имени сняты, края обрезаны. null — в этой строке нет подпункта.
     */
    fun itemText(text: String, line: Int): String? =
        parse(text).filterIsInstance<Block.Task>().firstOrNull { it.line == line }?.let { plain(it.inlines).trim() }

    /** Строка как текст: разметка снята, у ссылки — её подпись, у человека — имя. */
    fun plain(inlines: List<Inline>): String = inlines.joinToString("") { if (it is Inline.Mention) it.label else it.text }

    private val SAFE_SCHEMES = setOf("http", "https", "mailto", "tel")
    private val SITE_HOST = Regex("""[a-z0-9-]+(\.[a-z0-9-]+)+(:\d+)?""")
    /** Локальный путь без схемы: диск («C:\Docs\a.pdf») или сетевая папка («\\server\share»). */
    private val LOCAL_PATH = Regex("""^[a-zA-Z]:[\\/].*|^\\\\.*""", RegexOption.DOT_MATCHES_ALL)

    /**
     * Адрес, который в описании показывают ссылкой: сайт, почта или телефон (`http:`, `https:`, `mailto:`, `tel:`); адрес без
     * схемы, если он выглядит доменом («[сайт](example.com/page)» — сайт); файл на компьютере — диск, сетевая папка или
     * `file:///`. `javascript:`, неизвестная схема, путь внутри папки («notes/план.md») и сетевой `file://сервер/…` — не
     * ссылка, а текст: нажимать нечего. Чем открывать адрес, решает платформа: на телефоне файл с другого компьютера не открывают.
     */
    fun safeUrl(url: String?): String? {
        val text = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val scheme = if (':' in text && !LOCAL_PATH.matches(text)) text.substringBefore(':').lowercase() else ""
        return when {
            scheme in SAFE_SCHEMES -> text
            scheme == "file" && text.startsWith("file:///", ignoreCase = true) -> text
            scheme.isEmpty() && (LOCAL_PATH.matches(text) || text.startsWith("//")) -> text
            scheme.isEmpty() && text.none { it.isWhitespace() } && SITE_HOST.matches(text.substringBefore('/').lowercase()) -> "https://$text"
            else -> null
        }
    }
}

/** Общие границы ссылок для графа, предпросмотра и правки поручений. */
internal object WikiLinks {
    /** В старых поручениях «Анна #2» — имя с номером. Раздел у ссылки пишется вплотную к имени. */
    fun withoutHeading(raw: String): String {
        val hash = raw.indexOf('#')
        if (hash < 0 || (hash > 0 && raw[hash - 1] == ' ' && hash < raw.lastIndex &&
                raw.substring(hash + 1).all(Char::isDigit))) return raw
        return raw.substring(0, hash)
    }

    private val token = Regex("""(!?)\[\[([^\[\]|\r\n]+)(?:\|([^\[\]\r\n]*))?]]""")
    /** Код в ограждениях пропускаем одинаково в графе, карточках и переходах к разделу. */
    inline fun prose(text: String, visit: (String, Int, Int) -> Unit) {
        var fence: String? = null
        var offset = 0
        for ((index, row) in text.lineSequence().withIndex()) {
            if (fence == null) {
                fence = Markdown.FENCE.find(row)?.groupValues?.get(1)
                if (fence == null) visit(row, index, offset)
            } else if (Markdown.closesFence(row, fence)) fence = null
            offset += row.length
            offset += if (text.startsWith("\r\n", offset)) 2 else 1
        }
    }

    /** Проверяем начала ссылок слева направо. Код закрывает столько же обратных кавычек, сколько открыло. */
    class CodeScan(private val row: String) {
        private var cursor = 0
        private var ticks = 0
        fun isProse(at: Int): Boolean {
            while (cursor < at) {
                if (row[cursor++] != '`') continue
                val start = cursor - 1
                while (cursor < at && row[cursor] == '`') cursor++
                val count = cursor - start
                if (ticks == 0) ticks = count else if (ticks == count) ticks = 0
            }
            return ticks == 0 && row.getOrNull(at - 1) != '\\'
        }
    }

    fun visit(text: String, withLines: Boolean = true, visit: (String, Int, Int, MatchResult) -> Unit) {
        fun scan(row: String, line: Int, offset: Int) {
            if ("[[" !in row) return
            val code = if ('`' in row || '\\' in row) CodeScan(row) else null
            for (m in token.findAll(row)) {
                if (code != null && !code.isProse(m.range.first)) continue
                visit(row, line, offset, m)
            }
        }
        // Ссылка не может пересечь перевод строки. Для поиска по обычному тексту
        // достаточно одного прохода. Коду и обратным ссылкам нужны границы строк.
        if (!withLines && '`' !in text && "~~~" !in text) scan(text, 0, 0)
        else prose(text, ::scan)
    }
}
