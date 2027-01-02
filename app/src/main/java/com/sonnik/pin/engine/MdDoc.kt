package com.sonnik.pin.engine

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Файл записи: YAML-шапка и тело в markdown. Поддерживается то подмножество YAML, которое пишет Pin и которое
 * удобно править руками: `ключ: значение`, строки в кавычках, списки `[a, b]` и списки через `- ` на следующих строках.
 * Порядок полей сохраняется; неизвестные поля читаются и могут быть записаны обратно.
 */
data class MdDoc(val fields: LinkedHashMap<String, Any>, val body: String) {
    fun string(key: String): String? = when (val v = fields[key]) {
        null -> null
        is List<*> -> v.joinToString(", ")
        else -> v.toString().takeIf { it.isNotEmpty() }
    }

    fun list(key: String): List<String> = when (val v = fields[key]) {
        null -> emptyList()
        is List<*> -> v.map { it.toString() }.filter { it.isNotBlank() }
        else -> v.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun int(key: String): Int? = string(key)?.trim()?.toIntOrNull()
    fun long(key: String): Long? = string(key)?.trim()?.toLongOrNull()
    fun bool(key: String): Boolean? = when (string(key)?.trim()?.lowercase()) {
        "true", "yes", "да", "1" -> true
        "false", "no", "нет", "0" -> false
        else -> null
    }

    /** Дата `YYYY-MM-DD` → эпохальный день. */
    fun day(key: String): Long? = string(key)?.trim()?.let { runCatching { readDate(it.take(10)).toEpochDay() }.getOrNull() }

    /** Дата-время ISO-8601 (со смещением или без) → epoch millis. */
    fun instant(key: String, zone: ZoneId): Long? = string(key)?.trim()?.let { MdDoc.parseInstant(it, zone) }

    fun render(): String = buildString(32 + fields.size * 24 + body.length) {
        append("---\n")
        for ((k, v) in fields) {
            append(k).append(": ")
            when (v) {
                is Boolean -> append(v)
                is List<*> -> {
                    append('[')
                    v.forEachIndexed { index, item ->
                        if (index > 0) append(", ")
                        append(quoteIfNeeded(item.toString(), inList = true))
                    }
                    append(']')
                }
                else -> append(quoteIfNeeded(v.toString(), inList = false))
            }
            append('\n')
        }
        append("---\n")
        if (body.isNotEmpty()) {
            append(body)
            if (!body.endsWith("\n")) append('\n')
        }
    }

    companion object {
        /**
         * Момент — всегда в UTC. Писать в поясе устройства нельзя: одна и та же запись в Москве и в Берлине давала
         * разные байты, и устройства в разных поясах на каждой синхронизации перезаписывали общий файл (а в режиме папки —
         * все файлы туда и обратно). Читается как раньше — смещение у момента своё.
         */
        fun formatInstant(millis: Long): String {
            // Всегда целая секунда UTC. Деление вниз сохраняет день до начала эпохи.
            val seconds = Math.floorDiv(millis, 1000L)
            val date = LocalDate.ofEpochDay(Math.floorDiv(seconds, 86400L))
            val time = Math.floorMod(seconds, 86400L).toInt()
            return buildString(20) {
                append(date).append('T')
                twoDigits(time / 3600)
                append(':')
                twoDigits(time / 60 % 60)
                append(':')
                twoDigits(time % 60)
                append('Z')
            }
        }

        private fun StringBuilder.twoDigits(n: Int) {
            if (n < 10) append('0')
            append(n)
        }

        fun formatDay(day: Long): String = LocalDate.ofEpochDay(day).toString()

        // Основной формат Pin имеет фиксированную ширину. Для него не создаём дерево
        // форматтера на каждое поле. Високосные годы и границы времени проверяет java.time.
        private fun digits(s: String, from: Int, count: Int): Int {
            var n = 0
            for (i in from until from + count) {
                val d = s[i] - '0'
                require(d in 0..9)
                n = n * 10 + d
            }
            return n
        }

        private fun readDate(s: String): LocalDate =
            if (s.length == 10 && s[4] == '-' && s[7] == '-') isoDate(s) else LocalDate.parse(s)

        private fun isoDate(s: String): LocalDate =
            LocalDate.of(digits(s, 0, 4), digits(s, 5, 2), digits(s, 8, 2))

        fun parseInstant(text: String, zone: ZoneId): Long? {
            if (text.length == 20 && text[19] == 'Z' && text[10] == 'T' && text[4] == '-' &&
                text[7] == '-' && text[13] == ':' && text[16] == ':') {
                runCatching {
                    isoDate(text).atTime(digits(text, 11, 2), digits(text, 14, 2), digits(text, 17, 2))
                        .toEpochSecond(ZoneOffset.UTC) * 1000L
                }.getOrNull()?.let { return it }
            }
            // Сторонние файлы могут содержать доли секунды, другое смещение или только дату.
            return runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { LocalDate.parse(text.take(10)).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
        }

        private val NEEDS_QUOTES = Regex("""^\s|\s$|^[\[{>|*&!%@`#'"-]|: | #|^(true|false|yes|no|null|~)$|^[\d.:+-]+$""", RegexOption.IGNORE_CASE)
        private val PLAIN = Regex("""^-?\d+$|^\d{4}-\d{2}-\d{2}(T[\d:.+-]+Z?)?$""")

        /**
         * Числа, даты и время записываются как есть; строки, похожие на что-то другое, — в кавычках. Элемент списка — ещё
         * и с запятой, скобкой списка или кавычкой внутри: `[3", дом]` иначе читался бы как один тег «3", дом», а `[a[b]` —
         * как значение «[a[b]» целиком. Управляющие знаки и разделители строк (U+2028, U+2029) — тоже в кавычках: без них
         * `#` после такого знака читался как начало комментария.
         */
        private fun quoteIfNeeded(s: String, inList: Boolean): String {
            if (s.isEmpty()) return "\"\""
            // Частые значения без знаков разметки пропускают две регулярные проверки.
            // Слова YAML вроде true и null короче шести знаков. Для точек, дефисов
            // и двоеточий без букв действует исходное правило (например, «1.0»).
            if (s.all { it in '0'..'9' }) return s
            if (s.length <= 5 && s.first() in 'a'..'z' && s.all { it in 'a'..'z' || it in '0'..'9' } &&
                s != "true" && s != "false" && s != "yes" && s != "no" && s != "null") return s
            if (s.length > 5 && s.first().isLetterOrDigit() && s.last() != ' ' &&
                s.all { it.isLetterOrDigit() || it in " _-.:" } && s.any { it.isLetter() } && ": " !in s) return s
            val needs = !PLAIN.matches(s) &&
                (NEEDS_QUOTES.containsMatchIn(s) || s.contains('\n') || s.any(::unusual) ||
                    (inList && s.any { it in ",[]{}\"'" }))
            return if (needs) "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"" else s
        }

        /** Знак, которому не место в открытом (без кавычек) значении: управляющий, непарный суррогат, разделитель строк Unicode. */
        private fun unusual(c: Char): Boolean =
            Character.isISOControl(c) || Character.isSurrogate(c) || c == '\u0085' || c == '\u2028' || c == '\u2029'

        private val HEADER_START = Regex("""^---[ \t]*\n""")
        private val HEADER_END = Regex("""\n---[ \t]*(\n|$)""")
        private val ITEM = Regex("""^\s+-\s+(.*)$""")
        /** Элемент списка без отступа — только после ключа-списка (так пишет libyaml). */
        private val ITEM_FLAT = Regex("""^-\s+(.*)$""")
        private val WIKILINK = Regex("""^\[\[[^\[\]]*\]\]$""")
        private val BLOCK_SCALARS = setOf("|", "|-", "|+", ">", ">-", ">+")

        /**
         * Разбор файла. Файл без шапки — только тело (заголовок можно взять из первой строки `# …`).
         * Помимо того, что пишет сам Pin, читается то, что пишут люди и другие YAML-инструменты: элементы списка без
         * отступа, комментарии после значения (в том числе в кавычках и после списка), блоки `|` и `>`, продолжение
         * значения на следующей строке с отступом. Прежде такое поле читалось пустым или искажённым — и в следующем
         * экспорте Pin записывал уже искажённое.
         */
        fun parse(text: String): MdDoc {
            val normalized = (if ('\r' in text) text.replace("\r\n", "\n") else text).removePrefix("\uFEFF")
            val fields = LinkedHashMap<String, Any>()
            val start = HEADER_START.find(normalized) ?: return MdDoc(fields, normalized)
            val end = HEADER_END.find(normalized, start.range.last + 1) ?: return MdDoc(fields, normalized)
            val lines = normalized.substring(start.range.last + 1, end.range.first + 1).split('\n')
            var lastKey: String? = null
            // Блок «|» или «>»: дальше идут строки с отступом, пока не кончатся.
            var blockKey: String? = null
            var blockIndent = -1
            var blockFolded = false
            val blockLines = ArrayList<String>()
            fun closeBlock() {
                val key = blockKey ?: return
                val indent = blockIndent.coerceAtLeast(0)
                fields[key] = blockLines.joinToString(if (blockFolded) " " else "\n") { if (it.length >= indent) it.substring(indent) else it.trimStart() }.trimEnd()
                blockKey = null
                blockLines.clear()
            }
            for (raw in lines) {
                if (blockKey != null) {
                    if (raw.isBlank()) {
                        blockLines += ""
                        continue
                    }
                    if (raw.startsWith(" ") || raw.startsWith("\t")) {
                        if (blockIndent < 0) blockIndent = raw.takeWhile { it == ' ' || it == '\t' }.length
                        blockLines += raw
                        continue
                    }
                    closeBlock()
                }
                if (raw.isBlank() || raw.trimStart().startsWith("#")) continue
                val item = when {
                    raw.first().isLetterOrDigit() -> null
                    raw.startsWith('-') && lastKey != null && fields[lastKey] is List<*> -> ITEM_FLAT.matchEntire(raw)
                    else -> ITEM.matchEntire(raw)
                }
                if (item != null && lastKey != null) {
                    @Suppress("UNCHECKED_CAST")
                    val list = (fields[lastKey] as? MutableList<String>) ?: ArrayList<String>().also { fields[lastKey!!] = it }
                    list += unquote(stripComment(item.groupValues[1].trim()))
                    continue
                }
                val colon = raw.indexOf(':')
                val indented = raw.startsWith(" ") || raw.startsWith("\t")
                val name = if (colon > 0) raw.substring(0, colon).trim() else null
                // Продолжение значения на следующей строке с отступом: «title: Очень длинный» и ниже «  заголовок».
                val previous = if (indented) lastKey?.let { fields[it] } else null
                if (indented && name != null && previous is String && previous.isNotEmpty()) {
                    fields[lastKey!!] = previous.trimEnd() + " " + raw.trim()
                    continue
                }
                if (colon <= 0) {
                    if (indented && previous is String && raw.isNotBlank()) fields[lastKey!!] = previous.trimEnd() + " " + raw.trim()
                    continue
                }
                val key = name!!
                val from = if (raw.getOrNull(colon + 1) == ' ') colon + 2 else colon + 1
                val value = raw.substring(from).trim()
                lastKey = key
                if (value in BLOCK_SCALARS) {
                    blockKey = key
                    blockFolded = value.startsWith(">")
                    blockIndent = -1
                    blockLines.clear()
                    fields[key] = ""
                    continue
                }
                val flow = flowList(value)
                fields[key] = when {
                    value.isEmpty() -> ArrayList<String>() // может продолжиться списком «- »; пустой список читается как пустое значение
                    flow != null -> splitList(flow)
                    else -> unquote(stripComment(value))
                }
            }
            closeBlock()
            // Пустые значения, за которыми не последовал список, — пустые строки.
            for ((k, v) in fields) if (v is List<*> && v.isEmpty()) fields[k] = ""
            return MdDoc(fields, normalized.substring(end.range.last + 1).removePrefix("\n"))
        }

        /**
         * Содержимое поток-списка «[a, b]» или null — значение не список. Одиночная ссылка «[[Имя]]» списком не считается
         * (иначе у неё срезались внешние скобки и оставалось «[Имя]»); за закрывающей скобкой может стоять комментарий.
         * Конец списка — последняя закрывающая скобка вне кавычек: скобка внутри элемента («[a[b]», «[ы[[, b]» — так пишут
         * руки и старые версии) не закрывает список, иначе всё значение читалось одним тегом.
         */
        private fun flowList(value: String): String? {
            if (!value.startsWith("[") || WIKILINK.matches(value)) return null
            var quote: Char? = null
            var escape = false
            var start = true
            var afterSpace = true
            var end = -1
            for (i in value.indices) {
                val c = value[i]
                when {
                    escape -> escape = false
                    quote != null -> when {
                        c == '\\' && quote == '"' -> escape = true
                        c == quote -> quote = null
                    }
                    // Кавычка открывает элемент только в его начале; «3"» в середине — обычный знак.
                    (c == '"' || c == '\'') && start -> quote = c
                    // Комментарий «# …» после списка.
                    c == '#' && afterSpace -> break
                    c == ']' -> end = i
                    c == '[' -> start = true
                    c == ',' -> start = true
                    !c.isWhitespace() -> start = false
                }
                afterSpace = c.isWhitespace()
            }
            if (quote != null || end <= 0) return null
            return value.substring(1, end)
        }

        /** Комментарий «# …» после значения — в том числе после закрывающей кавычки. */
        private fun stripComment(value: String): String {
            val q = value.firstOrNull()?.takeIf { it == '"' || it == '\'' } ?: return value.substringBefore(" #").trimEnd()
            var i = 1
            while (i < value.length) {
                val c = value[i]
                if (q == '"' && c == '\\') {
                    i += 2
                    continue
                }
                if (c == q) {
                    // «''» внутри одинарных кавычек — апостроф, а не конец.
                    if (q == '\'' && value.getOrNull(i + 1) == '\'') {
                        i += 2
                        continue
                    }
                    return value.substring(0, i + 1)
                }
                i++
            }
            return value
        }

        private fun splitList(inner: String): MutableList<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var quote: Char? = null
            var escape = false
            for (c in inner) {
                when {
                    escape -> { cur.append('\\').append(c); escape = false }
                    c == '\\' && quote == '"' -> escape = true
                    quote != null -> { cur.append(c); if (c == quote) quote = null }
                    // Кавычка открывает элемент только в его начале; в середине («3"», «don't») — обычный знак.
                    (c == '"' || c == '\'') && cur.isBlank() -> { cur.append(c); quote = c }
                    c == ',' -> { out += unquote(cur.toString().trim()); cur.clear() }
                    else -> cur.append(c)
                }
            }
            if (cur.isNotBlank()) out += unquote(cur.toString().trim())
            return out.filter { it.isNotEmpty() }.toMutableList()
        }

        private fun unquote(v: String): String = when {
            v.length >= 2 && v.startsWith("\"") && v.endsWith("\"") ->
                v.substring(1, v.length - 1).replace(ESCAPE) { m ->
                    when (val c = m.groupValues[1]) {
                        "n" -> "\n"
                        "t" -> "\t"
                        else -> c
                    }
                }
            v.length >= 2 && v.startsWith("'") && v.endsWith("'") -> v.substring(1, v.length - 1).replace("''", "'")
            else -> v
        }

        private val ESCAPE = Regex("""\\(.)""")

        /** Запрещённые в имени файла знаки — и «#», «^», «[», «]»: они ломают ссылки Obsidian («[[Заказ #1234]]» — ссылка на заголовок). */
        private val FILE_ILLEGAL = Regex("""[\\/:*?"<>|\u0000-\u001f#^\[\]]""")
        private val SPACES = Regex("""\s+""")

        /**
         * Безопасное имя файла: без запрещённых в Windows/Android символов и без «#», «^», «[», «]» (на их месте — пробел),
         * не совпадающее с устройством Windows, не длиннее 80 знаков. Одно правило для файлов записей, людей, списков
         * и файла «Поделиться людьми» ([PeopleFile.fileName]).
         */
        fun fileName(base: String): String {
            // Для обычных названий не создаём две регулярные замены.
            val simple = base.all { it.isLetterOrDigit() || it in " ._()-" } && "  " !in base
            val safe = if (simple) base else base.replace(FILE_ILLEGAL, " ").replace(SPACES, " ")
            val cleaned = safe.trim().trimEnd('.')
            return RuText.cut(Attachments.notDevice(cleaned), 80).trim().ifEmpty { "без названия" }
        }
    }
}

/** Журнал месяца — таблица markdown, по строке на событие. */
object JournalTable {
    val COLUMNS = listOf("day", "event", "id", "at", "kind", "priority", "rollovers", "on_time", "occurrence", "items_done", "items_total")
    data class Row(
        val day: Long,
        val event: String,
        val entryId: String,
        val at: Long,
        val kind: String,
        val priority: Int,
        val rollovers: Int,
        val onTime: Boolean,
        val occurrence: Long?,
        /** Для DONE: отмечено пунктов списка из скольких; null — списка не было или файл записан старой версией. */
        val itemsDone: Int? = null,
        val itemsTotal: Int? = null,
    )

    fun render(month: String, rows: List<Row>, zone: ZoneId): String = buildString(rows.size * 96 + 256) {
        append("---\ntype: journal\nmonth: ").append(month).append("\n---\n")
        append("| ").append(COLUMNS.joinToString(" | ")).append(" |\n")
        append("|").append(COLUMNS.joinToString("|") { "---" }).append("|\n")
        // В пределах месяца дни и моменты ночного переноса повторяются сотни раз.
        val days = HashMap<Long, String>()
        val times = HashMap<Long, String>()
        fun day(d: Long) = days[d] ?: MdDoc.formatDay(d).also { if (days.size < 256) days[d] = it }
        fun time(t: Long) = times[t] ?: MdDoc.formatInstant(t).also { if (times.size < 256) times[t] = it }
        val kinds = HashMap<String, String>()
        fun kind(name: String) = kinds[name] ?: name.lowercase().also { if (kinds.size < 32) kinds[name] = it }
        val ordered = if ((1 until rows.size).all { rows[it - 1].at <= rows[it].at }) rows
            else rows.sortedWith { a, b -> a.at.compareTo(b.at) }
        for (r in ordered) {
            append("| ").append(day(r.day)).append(" | ").append(r.event)
                .append(" | ").append(r.entryId).append(" | ").append(time(r.at))
                .append(" | ").append(kind(r.kind)).append(" | ").append(r.priority)
                .append(" | ").append(r.rollovers).append(" | ")
            if (r.event == "DONE") append(r.onTime)
            append(" | ")
            r.occurrence?.let { append(day(it)) }
            append(" | ")
            r.itemsDone?.let { append(it) }
            append(" | ")
            r.itemsTotal?.let { append(it) }
            append(" |\n")
        }
    }

    fun parse(text: String, zone: ZoneId): List<Row> = parse(MdDoc.parse(text), zone)

    /** Заголовок разбираем один раз. В памяти только текущая строка и повторяющиеся даты одного месяца. */
    fun parse(doc: MdDoc, zone: ZoneId): List<Row> {
        val lines = doc.body.lineSequence().map { it.trim() }.filter { it.startsWith('|') }.iterator()
        if (!lines.hasNext()) return emptyList()
        val header = lines.next().trim('|').split('|').map { it.trim().lowercase() }
        val dayColumn = header.indexOf("day")
        val eventColumn = header.indexOf("event")
        val idColumn = header.indexOf("id")
        val atColumn = header.indexOf("at")
        val kindColumn = header.indexOf("kind")
        val priorityColumn = header.indexOf("priority")
        val rolloversColumn = header.indexOf("rollovers")
        val onTimeColumn = header.indexOf("on_time")
        val occurrenceColumn = header.indexOf("occurrence")
        val itemsDoneColumn = header.indexOf("items_done")
        val itemsTotalColumn = header.indexOf("items_total")
        val days = HashMap<String, Long>()
        val times = HashMap<String, Long>()
        fun date(value: String): Long? {
            if (value.isEmpty()) return null
            return days[value] ?: runCatching { LocalDate.parse(value).toEpochDay() }.getOrNull()
                ?.also { if (days.size < 256) days[value] = it }
        }
        fun time(value: String): Long? {
            if (value.isEmpty()) return null
            return times[value] ?: MdDoc.parseInstant(value, zone)?.also { if (times.size < 256) times[value] = it }
        }
        val result = ArrayList<Row>()
        // Храним только ячейки из заголовка. Не разрезаем строку дважды
        // (split и последующий trim) и не создаём список на каждое событие.
        val cells = Array(header.size) { "" }
        val kinds = HashMap<String, String>()
        val actions = HashMap<String, String>()
        fun upper(value: String, cache: MutableMap<String, String>): String =
            cache[value] ?: value.uppercase().also { if (cache.size < 32) cache[value] = it }
        for (line in lines) {
            var start = 0
            var end = line.length
            while (start < end && line[start] == '|') start++
            while (end > start && line[end - 1] == '|') end--
            var count = 0
            while (start < end && count < cells.size) {
                val bar = line.indexOf('|', start)
                var last = if (bar < 0 || bar > end) end else bar
                val next = last + 1
                while (start < last && line[start].isWhitespace()) start++
                while (last > start && line[last - 1].isWhitespace()) last--
                cells[count++] = line.substring(start, last)
                start = next
            }
            fun get(column: Int) = if (column in 0 until count) cells[column] else ""
            val day = date(get(dayColumn)) ?: continue
            val event = upper(get(eventColumn), actions)
            val id = get(idColumn)
            if (id.isEmpty() || event.isEmpty()) continue
            result += Row(
                day = day, event = event, entryId = id,
                at = time(get(atColumn)) ?: LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli(),
                kind = upper(get(kindColumn), kinds).ifEmpty { EntryType.ONE_TIME.name },
                priority = get(priorityColumn).toIntOrNull() ?: Priority.NORMAL.level,
                rollovers = get(rolloversColumn).toIntOrNull() ?: 0,
                onTime = get(onTimeColumn).equals("true", ignoreCase = true),
                occurrence = date(get(occurrenceColumn)),
                itemsDone = get(itemsDoneColumn).toIntOrNull(),
                itemsTotal = get(itemsTotalColumn).toIntOrNull(),
            )
        }
        return result
    }
}
