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
            if (line.trimStart().startsWith("```")) {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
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

    private val INLINE = Regex(
        """\*\*\*(.+?)\*\*\*""" + // 1 жирный курсив
            """|\*\*(.+?)\*\*|__(.+?)__""" + // 2, 3 жирный
            """|(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?!\w)|(?<!\w)_(?!\s)(.+?)(?<!\s)_(?!\w)""" + // 4, 5 курсив
            """|~~(.+?)~~""" + // 6 зачёркнутый
            """|`([^`]+)`""" + // 7 код
            """|\[([^\]]+)]\(([^)\s]+)\)""" + // 8, 9 ссылка
            """|(https?://[^\s<>()]+[^\s<>().,;:!?'"»])""" + // 10 голая ссылка
            "|" + MENTION_PATTERN, // 11 человек «[[Аня]]»
    )

    fun inline(text: String): List<Inline> {
        val out = ArrayList<Inline>()
        var pos = 0
        for (m in INLINE.findAll(text)) {
            if (m.range.first > pos) out += Inline.Plain(text.substring(pos, m.range.first))
            val g = m.groupValues
            out += when {
                g[1].isNotEmpty() -> Inline.BoldItalic(g[1])
                g[2].isNotEmpty() -> Inline.Bold(g[2])
                g[3].isNotEmpty() -> Inline.Bold(g[3])
                g[4].isNotEmpty() -> Inline.Italic(g[4])
                g[5].isNotEmpty() -> Inline.Italic(g[5])
                g[6].isNotEmpty() -> Inline.Strike(g[6])
                g[7].isNotEmpty() -> Inline.Code(g[7])
                g[8].isNotEmpty() -> Inline.Link(g[8], g[9])
                g[10].isNotEmpty() -> Inline.Link(g[10], g[10])
                else -> Inline.Mention(g[11].trim())
            }
            pos = m.range.last + 1
        }
        if (pos < text.length) out += Inline.Plain(text.substring(pos))
        return out
    }

    /** Имена в упоминании и у человека совпадают — без разницы регистра и «е»/«ё»: «[[аня]]» — тоже Аня. */
    fun sameName(a: String, b: String): Boolean = Search.normalize(a) == Search.normalize(b)

    /** «[[Старое имя]]» → «[[Новое имя]]» по всему тексту, остальное не меняется. Старого имени в тексте нет — null. */
    fun renameMention(text: String, from: String, to: String): String? {
        var changed = false
        val out = MENTION.replace(text) { m ->
            val same = sameName(m.groupValues[1], from)
            if (same) changed = true
            if (same) "[[" + to.trim() + "]]" else m.value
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

    /**
     * Поставить человека на строку с курсором [cursor]: строка становится (или остаётся) пунктом «- [ ]», «[[Имя]]» встаёт
     * в её конец вместо прежнего. Возвращает новый текст и курсор сразу после имени; null — в имени есть «[», «]» или «|»,
     * из них упоминания не собрать.
     */
    fun insertMention(text: String, cursor: Int, name: String): Pair<String, Int>? {
        if (name.isBlank() || name.any { it == '[' || it == ']' || it == '|' }) return null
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

    /** Строка чекбокса с человеком в конце (имени нет — без него); null — строка не чекбокс. */
    private fun mentioned(line: String, name: String?): String? {
        val who = name?.trim()?.takeIf(String::isNotEmpty)
        // Снятое упоминание не должно оставлять двойных пробелов; отступ строки слева — не трогаем.
        val bare = MENTION.replace(line, "").trimEnd().replace(MANY_SPACES, " ")
        if (!TASK.matches(bare)) return null
        return bare + (who?.let { " [[$it]]" } ?: "")
    }

    private val MANY_SPACES = Regex("""(?<=\S) {2,}""")

    /** Переключить чекбокс в строке [line] исходного текста. Если там не чекбокс — текст не меняется. */
    fun toggleTask(text: String, line: Int): String {
        val lines = text.split('\n').toMutableList()
        val m = TASK.matchEntire(lines.getOrNull(line)?.removeSuffix("\r") ?: return text) ?: return text
        val markIndex = m.groups[2]!!.range.first
        val current = lines[line]
        val next = if (m.groupValues[2] == " ") 'x' else ' '
        lines[line] = current.substring(0, markIndex) + next + current.substring(markIndex + 1)
        return lines.joinToString("\n")
    }

    /**
     * Снять все галочки: новый повтор периодической задачи начинается с чистого списка. Текст пунктов, отступы
     * и маркеры остаются как были, строки без чекбокса не меняются. Нечего снимать — тот же текст.
     */
    fun resetChecklist(text: String): String {
        val lines = text.split('\n').toMutableList()
        var changed = false
        for (i in lines.indices) {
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

    /** Сколько подпунктов отмечено и сколько всего — для подписи «☑ 2/5». */
    fun checklist(text: String): Pair<Int, Int> {
        var done = 0
        var total = 0
        for (line in text.split('\n')) {
            val m = TASK.matchEntire(line.removeSuffix("\r")) ?: continue
            total++
            if (m.groupValues[2] != " ") done++
        }
        return done to total
    }
}
