package com.sonnik.pin.engine

/**
 * Небольшой разбор markdown для предпросмотра: заголовки, списки, чекбоксы, цитаты, код, жирный/курсив, ссылки,
 * человек в тексте — «[[Аня]]». Не стремится к полной CommonMark — только то, что пишут в заметках к задачам. Отрисовка — в Compose.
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
        data class Mention(override val text: String) : Inline
    }

    sealed interface Block {
        data class Heading(val level: Int, val inlines: List<Inline>) : Block
        data class Paragraph(val inlines: List<Inline>) : Block
        /** Пункт списка; [marker] — «•» или «1.». [indent] — уровень вложенности. */
        data class Item(val indent: Int, val marker: String, val inlines: List<Inline>) : Block
        /** Чекбокс `- [ ]` / `- [x]`; [line] — номер строки в исходном тексте, чтобы отметить его. */
        data class Task(val indent: Int, val checked: Boolean, val inlines: List<Inline>, val line: Int) : Block
        data class Quote(val inlines: List<Inline>) : Block
        data class Code(val text: String) : Block
        data object Rule : Block
    }

    private val TASK = Regex("""^(\s*)[-*+]\s+\[([ xXхХ])]\s?(.*)$""")
    private val BULLET = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val ORDERED = Regex("""^(\s*)(\d{1,3})[.)]\s+(.*)$""")
    private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val RULE = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")
    /** Забор кода — три и больше бэктиков или тильд (CommonMark). */
    private val FENCE = Regex("""^\s*(`{3,}|~{3,})""")

    /** Закрывает ли строка забор [open]: тот же знак, не короче. */
    private fun closesFence(line: String, open: String): Boolean =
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
                    val (indent, mark, rest) = task.destructured
                    blocks += Block.Task(level(indent), mark != " ", inline(rest), i)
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
    private val MENTION = Regex(MENTION_PATTERN)

    /**
     * Выражение без ссылки «[текст](адрес)» и без курсива: их ищут [LinkScan] и [ItalicScan]. В общем выражении обе работали
     * квадратично — на строке из тысяч «[» без «](» или из тысяч незакрытых «*» каждый знак искал свою пару до конца строки
     * (50 000 знаков — 15 секунд): такое описание, вставленное из чужого файла, замораживало приложение.
     */
    private val INLINE = Regex(
        """\*\*\*(.+?)\*\*\*""" + // 1 жирный курсив
            """|\*\*(.+?)\*\*|__(.+?)__""" + // 2, 3 жирный
            """|~~(.+?)~~""" + // 4 зачёркнутый
            """|`([^`]+)`""" + // 5 код
            """|((?i:https?)://[^\s<>()]+[^\s<>().,;:!?'"»])""" + // 6 голая ссылка — и «HTTPS://»
            "|" + MENTION_PATTERN, // 7 человек «[[Аня]]»
    )

    fun inline(text: String): List<Inline> {
        val out = ArrayList<Inline>()
        val links = LinkScan(text)
        val italics = ItalicScan(text)
        var link = links.next(0)
        var italic = italics.next(0)
        var pos = 0
        var m = INLINE.find(text)
        // Берётся то, что начинается раньше. Начала совпали — решает порядок веток прежнего выражения: жирный и жирный курсив
        // раньше курсива, ссылка раньше человека «[[Аня]]». Курсив и ссылка начинаются разными знаками — в одном месте не встречаются.
        while (m != null || link != null || italic != null) {
            val regexAt = m?.range?.first ?: Int.MAX_VALUE
            val at = minOf(regexAt, link?.start ?: Int.MAX_VALUE, italic?.start ?: Int.MAX_VALUE)
            val end: Int
            when {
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
                        g[3].isNotEmpty() -> Inline.Bold(g[3])
                        g[4].isNotEmpty() -> Inline.Strike(g[4])
                        g[5].isNotEmpty() -> Inline.Code(g[5])
                        g[6].isNotEmpty() -> Inline.Link(g[6], g[6])
                        else -> Inline.Mention(mentionName(g[7]))
                    }
                    end = match.range.last + 1
                }
            }
            // Кусок мог начаться раньше и накрыть начало уже найденного — оно больше не начинается своим знаком; ищем следующее после него.
            pos = end
            if (m != null && m.range.first < pos) m = INLINE.find(text, pos)
            if (link != null && link.start < pos) link = links.next(pos)
            if (italic != null && italic.start < pos) italic = italics.next(pos)
        }
        if (pos < text.length) out += Inline.Plain(text.substring(pos))
        return out
    }

    /** Как `\w` в выражениях: буквы и цифры ASCII с «_». */
    private fun isWord(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    /** Как `\s` в выражениях: пробел и остальные пробельные знаки ASCII. */
    private fun isSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C'

    /** Конец строки для «.» в выражениях: «.» не берёт ни один из этих знаков. */
    private fun isLineEnd(c: Char): Boolean = c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029'

    /**
     * Ссылки «[текст](адрес)» по очереди, слева направо — то же правило, что у ветки прежнего общего выражения
     * `\[([^\]]+)]\(([^)\s]+)\)`: текст — до первой «]» и не пустой, за ней «(», адрес — до «)» или пробела и не пустой,
     * закрывающая скобка сразу за адресом. Где стоит первая «]» и где кончается адрес, запоминается, а не ищется заново
     * от каждой «[».
     */
    private class LinkScan(private val text: String) {
        /** Границы: [start] — «[», [textEnd] — «]», [urlStart]..[urlEnd] — адрес, [end] — сразу после «)». */
        class Found(val start: Int, val textEnd: Int, val urlStart: Int, val urlEnd: Int, val end: Int)

        /** Откуда искать следующую «[». */
        private var from = 0

        /** Первая «]» в просмотренном отрезке (−1 — не найдена); [seenClose] — докуда просмотрено. */
        private var close = -1
        private var seenClose = 0

        /** То же для конца адреса — первой «)» или пробела. */
        private var stop = -1
        private var seenStop = 0

        /** Следующая ссылка, начинающаяся не раньше [at]: взятая целиком — после неё, накрытая — с места, где кончилось накрывшее. */
        fun next(at: Int): Found? {
            var p = text.indexOf('[', maxOf(from, at))
            while (p >= 0) {
                val c = closing(p)
                if (c >= p + 2 && c + 1 < text.length && text[c + 1] == '(') {
                    val e = urlEnd(c + 2)
                    if (e >= c + 3 && e < text.length && text[e] == ')') {
                        from = p + 1
                        return Found(p, c, c + 2, e, e + 1)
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

        /** Первая «)» или пробел не раньше [q] (длина строки — дальше таких знаков нет). */
        private fun urlEnd(q: Int): Int {
            if (stop in 0 until q) {
                stop = -1
                seenStop = maxOf(seenStop, q)
            }
            if (stop < 0) {
                var i = maxOf(seenStop, q)
                while (i < text.length && text[i] != ')' && !isSpace(text[i])) i++
                stop = i
                seenStop = i + 1
            }
            return stop
        }
    }

    /**
     * Курсив «*текст*» и «_текст_» по очереди, слева направо — то же правило, что у веток прежнего общего выражения
     * `(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?!\w)` и `(?<!\w)_(?!\s)(.+?)(?<!\s)_(?!\w)`: открывающий знак — не после буквы,
     * цифры или «_» (для «*» — ещё и не после «*») и не перед пробелом; закрывающий — не после пробела и не перед буквой
     * или цифрой, на той же строке; между ними хотя бы один знак. Открывающий без пары был бедой: на строке из тысяч
     * « *a» каждый искал закрывающий до конца строки. Здесь закрывающий знак и конец строки запоминаются, а не ищутся заново.
     */
    private class ItalicScan(private val text: String) {
        /** [start] — открывающий знак, [end] — сразу после закрывающего; [underscore] — «_текст_», иначе «*текст*». */
        class Found(val start: Int, val end: Int, val underscore: Boolean)

        /** Откуда искать следующий открывающий знак. */
        private var from = 0
        private val starClose = Seek { closes(it, '*') }
        private val underClose = Seek { closes(it, '_') }
        private val lineEnd = Seek { isLineEnd(text[it]) }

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

        /**
         * Первый знак не меньше [q], удовлетворяющий [test] (длина строки — такого нет). Запросы идут по возрастанию,
         * поэтому поиск продолжается с места прошлой находки, а не с начала строки.
         */
        private inner class Seek(private val test: (Int) -> Boolean) {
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
    }

    /** Имя из цели ссылки Obsidian: «[[Папка/Аня#Заголовок]]», «[[Аня^12]]» → «Аня». */
    fun mentionName(target: String): String = target.trim().substringAfterLast('/').substringBefore('#').substringBefore('^').trim()

    /** Имена в упоминании и у человека совпадают — без разницы регистра и «е»/«ё»: «[[аня]]» — тоже Аня. */
    fun sameName(a: String, b: String): Boolean = Search.normalize(a) == Search.normalize(b)

    /**
     * «[[Старое имя]]» → «[[Новое имя]]» по всему тексту, остальное не меняется. Старого имени в тексте нет — null.
     * Ссылку узнаём и с папкой, и с частью после «#» или «^» («[[Люди/Аня#Заметки]]»): меняется только имя;
     * подпись после «|» («[[аня|А.]]») снимается — она была у прежнего имени.
     */
    fun renameMention(text: String, from: String, to: String): String? {
        var changed = false
        val out = MENTION.replace(text) { m ->
            val target = m.groupValues[1]
            if (!sameName(mentionName(target), from)) return@replace m.value
            changed = true
            val nameStart = target.lastIndexOf('/').let { if (it < 0) 0 else it + 1 }
            val rest = target.substring(nameStart)
            val nameEnd = rest.indexOfFirst { it == '#' || it == '^' }.let { if (it < 0) rest.length else it }
            val head = target.substring(0, nameStart)
            val tail = target.substring(nameStart + nameEnd)
            "[[" + head + to.trim() + tail + "]]"
        }
        return if (changed) out else null
    }

    /**
     * Поручить строку чекбокса [line] человеку: «[[Имя]]» встаёт в конец строки вместо прежнего. Имени нет (null) —
     * упоминание снимается. Строка — не чекбокс или менять нечего: тот же текст.
     */
    fun setMention(text: String, line: Int, name: String?): String {
        val current = text.split('\n').getOrNull(line) ?: return text
        val bare = current.removeSuffix("\r")
        val next = mentioned(bare, name)?.plus(if (bare == current) "" else "\r") ?: return text
        if (next == current) return text
        val lines = text.split('\n').toMutableList()
        lines[line] = next
        return lines.joinToString("\n")
    }

    /** Почему именем нельзя пользоваться в упоминаниях `[[Имя]]`: null — имя подходит. Одно правило для редакторов и импорта. */
    fun nameProblem(name: String): String? = when {
        name.isBlank() -> "Напишите имя"
        name.any { it == '[' || it == ']' || it == '|' } -> "Имя не может содержать знаки [ ] |"
        else -> null
    }

    /**
     * Поставить человека на строку с курсором [cursor]: строка становится (или остаётся) пунктом «- [ ]», «[[Имя]]» встаёт
     * в её конец вместо прежнего. Возвращает новый текст и курсор сразу после имени; null — в имени есть «[», «]» или «|»,
     * из них упоминания не собрать.
     */
    fun insertMention(text: String, cursor: Int, name: String): Pair<String, Int>? {
        if (nameProblem(name) != null) return null
        val at = cursor.coerceIn(0, text.length)
        val start = if (at == 0) 0 else text.lastIndexOf('\n', at - 1) + 1
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        val raw = text.substring(start, end).removeSuffix("\r")
        val bullet = BULLET.matchEntire(raw)
        val line = when {
            TASK.matches(raw) -> raw
            // Пункт списка «- текст» становится чекбоксом: отступ и маркер остаются.
            bullet != null -> raw.replaceRange(bullet.groups[2]!!.range.first, bullet.groups[2]!!.range.first, "[ ] ")
            // Пустая строка или просто текст — новый пункт «- [ ]».
            else -> if (raw.isBlank()) "- [ ]" else "- [ ] " + raw.trim()
        }
        val next = mentioned(line, name) ?: return null
        val cr = if (end > start + raw.length) "\r" else ""
        return (text.substring(0, start) + next + cr + text.substring(end)) to (start + next.length)
    }

    /**
     * Строка чекбокса с человеком в конце (имени нет — без него); null — строка не чекбокс. Одно упоминание в строке —
     * поручение, оно и заменяется (где бы ни стояло). Несколько («Позвонить [[Борис]] и [[Вика]]») — все остаются, новый
     * человек добавляется в конец: раньше новая фамилия стирала их все.
     */
    private fun mentioned(line: String, name: String?): String? {
        val who = name?.trim()?.takeIf(String::isNotEmpty)
        val found = MENTION.findAll(line).toList()
        // Уже упомянут в тексте пункта — вторая ссылка не нужна.
        if (who != null && found.size > 1 && found.any { sameName(mentionName(it.groupValues[1]), who) }) return line
        // Снятое упоминание не должно оставлять двойных пробелов; отступ строки слева — не трогаем.
        val bare = (if (who == null || found.size <= 1) MENTION.replace(line, "") else line).trimEnd().replace(MANY_SPACES, " ")
        if (!TASK.matches(bare)) return null
        return bare + (who?.let { " [[$it]]" } ?: "")
    }

    private val MANY_SPACES = Regex("""(?<=\S) {2,}""")

    /** Переключить чекбокс в строке [line] исходного текста. Если там не чекбокс (или пример в блоке кода) — текст не меняется. */
    fun toggleTask(text: String, line: Int): String {
        val lines = text.split('\n').toMutableList()
        val m = TASK.matchEntire(lines.getOrNull(line)?.removeSuffix("\r") ?: return text) ?: return text
        if (codeLines(lines).getOrNull(line) == true) return text
        val markIndex = m.groups[2]!!.range.first
        val current = lines[line]
        val next = if (m.groupValues[2] == " ") 'x' else ' '
        lines[line] = current.substring(0, markIndex) + next + current.substring(markIndex + 1)
        return lines.joinToString("\n")
    }

    /**
     * Снять все галочки: новый повтор периодической задачи начинается с чистого списка. Текст пунктов, отступы
     * и маркеры остаются как были, строки без чекбокса не меняются. Пример внутри блока кода — не пункт, его не трогаем.
     * Нечего снимать — тот же текст.
     */
    fun resetChecklist(text: String): String {
        val lines = text.split('\n').toMutableList()
        val code = codeLines(lines)
        var changed = false
        for (i in lines.indices) {
            if (code[i]) continue
            val line = lines[i]
            val m = TASK.matchEntire(line.removeSuffix("\r")) ?: continue
            if (m.groupValues[2] == " ") continue
            val mark = m.groups[2]!!.range.first
            lines[i] = line.substring(0, mark) + ' ' + line.substring(mark + 1)
            changed = true
        }
        return if (changed) lines.joinToString("\n") else text
    }

    private val CONTINUE = Regex("""^(\s*)([-*+] \[[ xXхХ]] |[-*+] |(\d{1,3})([.)]) |> )(.*)$""")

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
        val rest = m.groupValues[5]
        // Пустой пункт: Enter заканчивает список — маркер стирается, нового переноса нет.
        if (rest.isBlank() && after.substring(cursor).let { it.isEmpty() || it.startsWith("\n") }) {
            val text = after.substring(0, lineStart) + after.substring(cursor)
            return text to lineStart
        }
        val next = when {
            m.groupValues[3].isNotEmpty() -> "${m.groupValues[3].toInt() + 1}${m.groupValues[4]} "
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
            if (m.groupValues[2] != " ") done++
        }
        return done to total
    }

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
