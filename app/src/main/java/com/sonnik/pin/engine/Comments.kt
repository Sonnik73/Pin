package com.sonnik.pin.engine

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Комментарий к задаче: появляется, когда задачу выполняют или уточняют её данные, — вместо правки описания.
 * [at] — когда добавлен (epoch millis); [item] — текст подпункта описания, к которому он относится, null — к задаче целиком.
 * Комментарии принадлежат повтору: у периодической задачи [of] — день повтора, в котором комментарий добавили, и новый
 * повтор начинается без комментариев; у разовой задачи один «повтор», и [of] пуст. Комментарии только добавляют и удаляют.
 */
data class TaskComment(val at: Long, val text: String, val item: String?, val of: Long? = null) {
    /** Момент не записан (строка написана руками не по форме): показывается без времени. */
    val undated: Boolean get() = at == 0L
}

/**
 * Комментарии задачи в записи и в файле ([com.sonnik.pin.data.EntryEntity.comments], поле `comments`): по строке на
 * комментарий, поля через «|» — «момент | пункт | текст», а у периодической задачи день повтора вторым полем:
 * «момент | день повтора | пункт | текст». Момент — в UTC, как все моменты в файлах ([MdDoc.formatInstant]); у комментария
 * к задаче целиком поле пункта пустое. Внутри полей обратная косая — двойная, перевод строки — «\n», «|» — «\|».
 *
 * Читается и то, что написано руками: «момент | текст» — комментарий к задаче; строка без момента — комментарий без времени;
 * текст — всегда последнее поле, «|» в нём написанном руками не теряется. День повтора узнают по четырём полям с датой
 * во втором — с экранированным «|» в тексте записанное программой с ним не спутается. Что не разобралось, не теряется:
 * остаётся текстом комментария.
 */
object Comments {
    /** Уже существующий формат Pin. Причины остаются обычными комментариями, доступными старым версиям. */
    data class Move(val fromDay: Long, val fromTime: String, val toDay: Long, val toTime: String, val reason: String) {
        fun dates() = RuText.dateWithYear(fromDay) + fromTime + " → " + RuText.dateWithYear(toDay) + toTime
    }

    private const val STAMP = """[+-]?[0-9]{4,9}-[0-9]{2}-[0-9]{2}(?: (?:[01][0-9]|2[0-3]):[0-5][0-9])?"""
    private val movePrefix = Regex("^($STAMP) → ($STAMP) · ")

    fun moveText(from: Long, fromMinute: Int?, to: Long, toMinute: Int?, reason: String): String {
        fun stamp(day: Long, minute: Int?) = LocalDate.ofEpochDay(day).toString() +
            (minute?.let { " " + RuText.time(it) } ?: "")
        return stamp(from, fromMinute) + " → " + stamp(to, toMinute) + " · " + reason.trim()
    }

    /** Только причины указанного повтора, от новых к старым. Экранирование и переносы строк уже разобраны. */
    // В архиве точность до секунды. При равном времени позднее добавленная запись должна идти первой.
    fun moveHistory(comments: List<TaskComment>): List<Move> = comments.asReversed().asSequence()
        .filter { it.item == null && !it.undated }
        .sortedByDescending { it.at }
        .mapNotNull { comment ->
            val prefix = movePrefix.find(comment.text) ?: return@mapNotNull null
            val (from, to) = prefix.destructured
            val start = day(from.substringBefore(' ')) ?: return@mapNotNull null
            val end = day(to.substringBefore(' ')) ?: return@mapNotNull null
            val reason = comment.text.substring(prefix.value.length).trim()
            if (reason.isEmpty()) null else Move(start, from.dropWhile { it != ' ' }, end, to.dropWhile { it != ' ' }, reason)
        }.toList()

    /** Разрезов не больше трёх: момент, день повтора, пункт — остальное текст. */
    private const val CUTS = 3

    fun parse(stored: String?): List<TaskComment> = stored?.split('\n')?.filter { it.isNotBlank() }?.map { one(it.removeSuffix("\r")) } ?: emptyList()

    /** Строка записи и файла; null — комментариев нет. */
    fun format(list: List<TaskComment>): String? = list.takeIf { it.isNotEmpty() }?.joinToString("\n", transform = ::element)

    /**
     * Список с новым комментарием в конце; null — [text] пустой, запись не меняется. [item] — текст подпункта или null;
     * [of] — день повтора периодической задачи (null — разовая задача).
     */
    fun with(old: String?, at: Long, text: String, item: String? = null, of: Long? = null): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        return format(parse(old) + TaskComment(at, clean, item?.replace('\n', ' ')?.trim()?.ifEmpty { null }, of))
    }

    /** Список без комментария [gone] (первого такого же); null — его в списке нет. Последний тоже убирается: остаётся пустой список. */
    fun without(old: String?, gone: TaskComment): List<TaskComment>? {
        val list = parse(old)
        val index = list.indexOf(gone)
        return if (index < 0) null else list.filterIndexed { i, _ -> i != index }
    }

    /** Комментарии с днём повтора — по повторам, в порядке добавления. */
    fun byOccurrence(list: List<TaskComment>): Map<Long, List<TaskComment>> = list.filter { it.of != null }.groupBy { it.of!! }

    /**
     * Комментарии без дня — с днём [of]: у периодической задачи они относятся к её текущему повтору (разовая задача
     * с комментариями стала периодической, или строка написана руками без дня). Запись не меняется, если таких нет.
     */
    fun atOccurrence(stored: String?, of: Long): String? {
        val list = parse(stored)
        if (list.none { it.of == null }) return stored
        return format(list.map { if (it.of == null) it.copy(of = of) else it })
    }

    private fun element(c: TaskComment): String {
        // Написанное руками без момента пишется обратно как было.
        if (c.undated && c.item == null && c.of == null) return c.text
        val head = if (c.undated) "" else MdDoc.formatInstant(c.at)
        val of = c.of
        return when {
            of != null -> "$head | ${LocalDate.ofEpochDay(of)} |${field(c.item)} | ${escape(c.text)}"
            c.item == null -> "$head | | ${escape(c.text)}"
            else -> "$head |${field(c.item)} | ${escape(c.text)}"
        }
    }

    /** Поле пункта: пустое — пустое («| |»), иначе с пробелом перед ним. */
    private fun field(item: String?): String = item?.let { " " + escape(it) } ?: ""

    private fun one(raw: String): TaskComment {
        val (all, rest) = cut(raw)
        if (all.size == 1) {
            // Один момент без текста — пустой комментарий; всё остальное без разделителей — текст без момента.
            val bare = instant(all[0])
            return if (bare == null) TaskComment(0L, raw.trim(), null) else TaskComment(bare, "", null)
        }
        // Без момента: пустое первое поле (« | пункт | текст») — к пункту; иначе вся строка — текст комментария к задаче.
        val moment = if (all[0].isEmpty()) 0L else MdDoc.parseInstant(all[0], ZoneOffset.UTC)
        // Момент написан, но не разобрался — вся строка текст без времени.
        if (moment == null) return TaskComment(0L, raw.trim(), null)
        val at = moment
        // День повтора — вторым полем, только когда это правда день: иначе полей три, а в тексте (последнем поле) был «|».
        val of = if (all.size == 4) day(all[1]) else null
        // Текст — последнее поле целиком: написанное руками с «|» в тексте не теряется.
        return when {
            of != null -> TaskComment(at, unescape(rest[3].trim()), unescape(all[2]).ifEmpty { null }, of)
            all.size == 2 -> TaskComment(at, unescape(rest[1].trim()), null)
            else -> TaskComment(at, unescape(rest[2].trim()), unescape(all[1]).ifEmpty { null })
        }
    }

    /** Только вся строка — момент (дата-время ISO); «2026-12-16: позвонил» моментом не считается. */
    private fun instant(s: String): Long? =
        runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()

    /** День повтора в файле — «2026-12-16». */
    private fun day(s: String): Long? = runCatching { LocalDate.parse(s).toEpochDay() }.getOrNull()

    /**
     * Части строки по разделителю «|», не больше [CUTS] разрезов (пробелы вокруг разделителя не в счёт, поля бывают пустыми),
     * и хвост строки от начала каждого поля как есть — последнее поле читают из него. Первая — обрезанные поля, вторая — хвосты.
     */
    private fun cut(raw: String): Pair<List<String>, List<String>> {
        val fields = ArrayList<String>()
        val rest = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < raw.length && fields.size < CUTS) {
            when {
                // «\|» — не разделитель.
                raw[i] == '\\' -> i += 2
                raw[i] == '|' -> {
                    fields += raw.substring(start, i)
                    rest += raw.substring(start)
                    i++
                    start = i
                }
                else -> i++
            }
        }
        val tail = raw.substring(start.coerceAtMost(raw.length))
        return (fields + tail).map(String::trim) to rest + tail
    }

    /** Обратная косая — двойная, перевод строки — «\n», «|» — «\|». */
    private fun escape(s: String): String = buildString(s.length) {
        for (c in s) {
            when {
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> Unit
                c == '|' -> append("\\|")
                else -> append(c)
            }
        }
    }

    /** Обратно [escape]; написанное руками «\x» с неизвестным x остаётся как есть. */
    private fun unescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val next = s.getOrNull(i + 1)
            if (c != '\\' || next == null) {
                append(c)
                i++
                continue
            }
            when {
                next == 'n' -> append('\n')
                next == '\\' -> append('\\')
                next == '|' -> append('|')
                else -> append(c).also { append(next) }
            }
            i += 2
        }
    }
}
