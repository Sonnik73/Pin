package com.sonnik.pin.engine

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Одна задача из чужого файла — до того, как стала записью Pin. */
data class ImportedTask(
    val title: String,
    val body: String = "",
    /** Логический день (epoch day); null — без даты. */
    val dueDay: Long? = null,
    /** Минуты от полуночи; null — весь день или времени нет. */
    val timeMinutes: Int? = null,
    /** [Priority.level]. */
    val priority: Int = Priority.NORMAL.level,
    val tags: List<String> = emptyList(),
    /** Проект/список → список Pin. */
    val listName: String? = null,
    val done: Boolean = false,
    val completedAt: Long? = null,
    /** Только когда правило однозначно переводится; иначе задача разовая, а текст повтора — в [body] строкой «Повтор: …». */
    val repeat: RepeatRule? = null,
    val createdAt: Long? = null,
    /** Строка файла — для отчёта. */
    val line: Int = 0,
    /** id в чужой программе (`taskId` TickTick, `UID` календаря); у Todoist в выгрузке id нет. */
    val sourceId: String? = null,
    /** Отменённая задача (TickTick «Abandoned»): закрыта, но не выполнена. */
    val abandoned: Boolean = false,
) {
    /**
     * Ключ записи в источнике — по нему повторный импорт того же файла узнаёт свои записи и не заводит двойников:
     * id, когда он есть (TickTick, календарь), иначе «источник + название + день» (у Todoist в выгрузке id нет).
     */
    fun sourceKey(source: ImportSource): String =
        sourceId?.trim()?.takeIf { it.isNotEmpty() }?.let { "${source.key}:$it" } ?: "${source.key}:${Search.normalize(title)}|${dueDay ?: ""}"
}

/** Событие календаря, повторяющееся каждый год, → важная дата Pin. */
data class ImportedMoment(
    val title: String,
    val day: Long,
    val body: String = "",
    val line: Int = 0,
    /** `UID` события; null — в файле его нет. */
    val sourceId: String? = null,
    val tags: List<String> = emptyList(),
) {
    /** То же, что [ImportedTask.sourceKey]. */
    fun sourceKey(source: ImportSource): String =
        sourceId?.trim()?.takeIf { it.isNotEmpty() }?.let { "${source.key}:$it" } ?: "${source.key}:${Search.normalize(title)}|$day"
}

/** Строка файла, из которой ничего не вышло ([ImportReport.skipped]), — или то, что не перенеслось в прочитанной задаче ([ImportReport.warnings]). */
data class ImportSkipped(val line: Int, val reason: ImportReason, val detail: String = "")

enum class ImportReason { NO_TITLE, BAD_DATE, UNSUPPORTED, LIMIT, OTHER }

/** Что прочиталось из чужого файла. */
data class ImportReport(
    val source: ImportSource,
    val tasks: List<ImportedTask>,
    val moments: List<ImportedMoment>,
    /** Строки, из которых не получилось ничего. */
    val skipped: List<ImportSkipped>,
    /** Что не перенеслось в задачах, которые всё равно прочитаны: непонятная дата, непереводимый повтор, обрезанное поле. */
    val warnings: List<ImportSkipped> = emptyList(),
    /**
     * Что не так с файлом целиком — уже на языке интерфейса (не распознан, обрезан по пределу); null — в порядке.
     * Задачи могут быть прочитаны и при этом: файл больше предела читается с начала.
     */
    val problem: String? = null,
) {
    /** Ключи источников задач — по одному на задачу, в порядке [tasks] ([ImportedTask.sourceKey]). */
    val taskKeys: List<String> by lazy { numberedKeys(tasks.map { it.sourceKey(source) to it.sourceId.isNullOrBlank() }) }

    /** Ключи источников важных дат — по одному, в порядке [moments]. */
    val momentKeys: List<String> by lazy { numberedKeys(moments.map { it.sourceKey(source) to it.sourceId.isNullOrBlank() }) }

    /** Строки краткого отчёта для окна предпросмотра: сколько задач, дат и списков, что пропущено и почему. */
    fun summary(): List<String> = buildList {
        problem?.let { add(it) }
        add(tr("Задач: {0}", tasks.size))
        val lists = tasks.mapNotNull { it.listName?.trim()?.lowercase(Locale.ROOT) }.distinct().size
        if (lists > 0) add(tr("Списков: {0}", lists))
        if (moments.isNotEmpty()) add(tr("Важных дат: {0}", moments.size))
        if (skipped.isNotEmpty()) {
            add(tr("Пропущено: {0}", skipped.sumOf { if (it.reason == ImportReason.LIMIT) it.detail.toIntOrNull() ?: 1 else 1 }))
            skipped.groupingBy { it.reason }.eachCount().toSortedMap().forEach { (reason, n) -> add("- " + skippedLabel(reason, n)) }
        }
        if (warnings.isNotEmpty()) {
            add(tr("Перенесено не всё: {0}", warnings.size))
            warnings.groupingBy { it.reason }.eachCount().toSortedMap().forEach { (reason, n) -> add("- " + warningLabel(reason, n)) }
        }
    }

    private fun skippedLabel(reason: ImportReason, n: Int): String = when (reason) {
        ImportReason.NO_TITLE -> tr("без названия: {0}", n)
        ImportReason.BAD_DATE -> tr("непонятная дата: {0}", n)
        ImportReason.UNSUPPORTED -> tr("не поддерживается: {0}", n)
        ImportReason.LIMIT -> tr("за пределом лимита: {0}", n)
        ImportReason.OTHER -> tr("другое: {0}", n)
    }

    private fun warningLabel(reason: ImportReason, n: Int): String = when (reason) {
        ImportReason.BAD_DATE -> tr("дата не понятна — задача без даты: {0}", n)
        ImportReason.UNSUPPORTED -> tr("не перенесено (повтор, исключения дат): {0}", n)
        ImportReason.LIMIT -> tr("слишком длинное поле обрезано: {0}", n)
        ImportReason.NO_TITLE -> tr("без названия: {0}", n)
        ImportReason.OTHER -> tr("другое: {0}", n)
    }
}

enum class ImportSource(val key: String) { TODOIST("todoist"), TICKTICK("ticktick"), ICS("ics") }

/**
 * Ключи без id ([noId] — «источник + название + день») при повторе в одном файле получают номер: «…|20750#2». Две
 * задачи с одним названием и днём — разные задачи, и при повторном импорте обе должны узнать себя. Ключи с id не
 * нумеруются: один id в файле дважды — это одна запись.
 */
private fun numberedKeys(items: List<Pair<String, Boolean>>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { (key, noId) ->
        if (!noId) return@map key
        val n = (seen[key] ?: 0) + 1
        seen[key] = n
        if (n == 1) key else "$key#$n"
    }
}

/**
 * Импорт из других планировщиков — только разбор чужого файла в нейтральный список ([ImportReport]), без базы и окон:
 * выгрузка проекта Todoist (CSV), выгрузка TickTick (CSV) и календарь `.ics` (RFC 5545). Что делать с прочитанным, решает
 * `data/ImportEdits`.
 *
 * Чужой файл — это данные, а не код: разбор терпит незнакомые столбцы и строки, BOM, CRLF, `;` вместо запятой, кавычки и
 * переносы строк в поле; всё, что не удалось понять, попадает в отчёт. Лимиты ([MAX_FILE_CHARS], [MAX_ROWS], [MAX_FIELD_CHARS])
 * защищают от файла в сотни мегабайт: он читается с начала, остальное отмечается в отчёте.
 */
object PlannersImport {
    const val MAX_FILE_CHARS = 8 * 1024 * 1024
    const val MAX_FILE_BYTES = 64 * 1024 * 1024
    const val MAX_ROWS = 50_000
    const val MAX_COLUMNS = 512
    const val MAX_FIELD_CHARS = 100_000
    const val MAX_TITLE_CHARS = 500

    /** Слова «сегодня», «завтра»… чужого файла — и русские, и английские всегда, каким бы ни был язык интерфейса (проверяет тест). */
    internal fun dayWords(): Map<String, Long> = ImportPhrases.dayWords()

    /** Сколько знаков непонятой даты или повтора приводится в описании задачи. */
    const val MAX_QUOTE_CHARS = 200

    // ---------- Откуда берётся текст ----------

    /**
     * Байты файла → текст: по BOM (UTF-8, UTF-16), иначе строгий UTF-8, иначе однобайтовая кодировка — windows-1251, если
     * старшие коды составляют заметную долю букв (так сохраняет Excel на русской Windows), иначе windows-1252 (latin-1).
     * Файл больше [MAX_FILE_BYTES] читается с начала до границы знака UTF-8.
     */
    fun read(bytes: ByteArray): String {
        var data = bytes
        if (data.size > MAX_FILE_BYTES) {
            var back = 0
            while (back < 4 && (data[MAX_FILE_BYTES - back - 1].toInt() and 0xC0) == 0x80) back++
            data = data.copyOf(MAX_FILE_BYTES - back)
        }
        if (data.size >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) {
            return String(data, 3, data.size - 3, Charsets.UTF_8)
        }
        if (data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xFE.toByte()) return String(data, 2, data.size - 2, Charsets.UTF_16LE)
        if (data.size >= 2 && data[0] == 0xFE.toByte() && data[1] == 0xFF.toByte()) return String(data, 2, data.size - 2, Charsets.UTF_16BE)
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString()
        }.getOrNull()
        if (utf8 != null) return utf8
        // Однобайтовая кодировка. Кириллица windows-1251 занимает те же коды, что и латиница с диакритикой в windows-1252,
        // поэтому смотрим на долю старших кодов среди букв: в русском тексте большинство букв — кириллица, в западном
        // латиница с диакритикой — редкие гости. Текст из одних латинских слов с редким русским словом угадать нельзя.
        var latin = 0
        var high = 0
        for (b in data) {
            val c = b.toInt() and 0xFF
            if (c in 0x41..0x5A || c in 0x61..0x7A) latin++ else if (c in 0xC0..0xFF) high++
        }
        return String(data, charset(if (high * 5 > (latin + high) * 2) "windows-1251" else "windows-1252") ?: Charsets.ISO_8859_1)
    }

    /** Однобайтовая кодировка по имени; null — в этой среде её нет (маловероятно, но чужий файл не должен ронять разбор). */
    private fun charset(name: String): Charset? = runCatching { Charset.forName(name) }.getOrNull()

    /** Какой это файл — по первым строкам, без разбора целиком. null — не похож ни на один. */
    fun detect(text: String): ImportSource? {
        val t = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (t.startsWith("BEGIN:VCALENDAR", ignoreCase = true)) return ImportSource.ICS
        for (raw in t.lineSequence().take(60)) {
            val names = headerNames(raw.split(',', ';', '\t'))
            if ("TYPE" in names && "CONTENT" in names && "DESCRIPTION" in names) return ImportSource.TODOIST
            if ("TITLE" in names && "CONTENT" in names && ("LIST NAME" in names || "CREATED TIME" in names || "DATE REPEAT" in names)) return ImportSource.TICKTICK
        }
        return null
    }

    // ---------- Todoist ----------

    /**
     * Выгрузка проекта Todoist («Export as CSV» и шаблон импорта — один формат; порядок столбцов зависит от версии, поэтому
     * разбор по именам). Один файл — один проект: [projectName] (обычно имя файла) станет списком Pin.
     *
     * - `TYPE=task` — задача; `section` — секция: её имя становится тегом задач ниже; `note` — комментарий к задаче строкой
     *   выше («> Автор: текст»); `meta` — служебная строка.
     * - Вложенность (`INDENT`): подзадача без своей даты, повтора и описания — пункт «- [ ]» в описании родителя; со своей
     *   датой, повтором или описанием — отдельная задача, иначе её данные потерялись бы в чужом описании.
     * - `DATE` — как пишет Todoist: дата или повтор словами, на языке `DATE_LANG` (английский и русский), часто без года
     *   («Nov 19», «tomorrow at 9am», «every monday»). Относительные слова считаются от [clock]: для файла, скачанного
     *   раньше, передайте часы, остановленные на времени изменения файла. Год у даты без года подбирается так, чтобы дата
     *   была ближайшей к этому же моменту.
     * - Повтор переносится, только когда переводится в [RepeatRule] однозначно («every day», «every! 3 days», «every mon, fri»,
     *   «every weekday», «every 15»); иначе задача разовая, а текст повтора — в описании строкой «Повтор: …».
     * - Метки — «@метка» в названии или столбец `LABELS`; приоритет 1–2 → высокая, 3 → обычная, 4 → низкая.
     * - Выполненных задач в выгрузке нет; `RESPONSIBLE` не переносится, `DURATION` и `DEADLINE` — строкой в описании.
     */
    fun todoist(csv: String, projectName: String? = null, zone: ZoneId, clock: Clock): ImportReport {
        val bounded = bound(csv)
        val rows = Csv.parse(bounded.text, Csv.delimiter(bounded.text.lineSequence().firstOrNull { it.isNotBlank() } ?: ""))
        val problem = bounded.problem ?: rows.problem()
        val header = rows.list.indexOfFirst { r -> r.cells.size <= MAX_COLUMNS && headerNames(r.cells).let { "TYPE" in it && "CONTENT" in it } }
        if (header < 0) {
            return ImportReport(ImportSource.TODOIST, emptyList(), emptyList(), emptyList(), problem = tr("Это не файл Todoist: нет столбцов TYPE и CONTENT"))
        }
        val col = columns(rows.list[header].cells)
        val listName = projectName?.trim()?.takeIf { it.isNotEmpty() }
        val today = today(clock, zone)
        val skipped = ArrayList<ImportSkipped>()
        val warnings = ArrayList<ImportSkipped>()
        val tasks = ArrayList<ImportedTask>()
        val parentOf = ArrayList<Int?>()
        val descriptions = ArrayList<String>()
        val extras = ArrayList<String>()
        val notes = ArrayList<String>()
        val levels = HashMap<Int, Int>()
        var section: String? = null
        var last = -1

        fun body(i: Int): String = listOf(descriptions[i], extras[i], notes[i]).filter { it.isNotEmpty() }.joinToString("\n\n")

        for (r in rows.list.subList(header + 1, rows.list.size)) {
            if (r.cells.all { it.isBlank() }) continue
            fun cell(name: String): String = col[name]?.let { r.cells.getOrNull(it).orEmpty() }.orEmpty()
            when (val type = cell("TYPE").trim().lowercase(Locale.ROOT)) {
                "meta" -> Unit
                "section" -> {
                    section = cell("CONTENT").trim().takeIf { it.isNotEmpty() }
                    levels.clear()
                }
                "note" -> {
                    val text = cell("CONTENT").trim()
                    if (text.isEmpty()) continue
                    if (last < 0) {
                        // Комментарий к самому проекту — задачи строкой выше нет.
                        skipped += ImportSkipped(r.line, ImportReason.UNSUPPORTED, "note")
                        continue
                    }
                    val author = cell("AUTHOR").trim().substringBefore(" (").trim()
                    val quote = newLines(text).lines().mapIndexed { i, line -> "> " + (if (i == 0 && author.isNotEmpty()) "$author: " else "") + line }
                    notes[last] = listOf(notes[last], quote.joinToString("\n")).filter { it.isNotEmpty() }.joinToString("\n")
                }
                "task" -> {
                    val labels = ArrayList<String>()
                    var title = newLines(LABEL.replace(cell("CONTENT")) { m ->
                        labels += m.groupValues[1]
                        ""
                    }).replace(SPACES, " ").replace('\n', ' ').trim()
                    title = cut(title, MAX_TITLE_CHARS, r.line, "CONTENT", warnings)
                    if (title.isEmpty()) {
                        skipped += ImportSkipped(r.line, ImportReason.NO_TITLE)
                        continue
                    }
                    for (label in cell("LABELS").split(',', ';')) label.trim().takeIf { it.isNotEmpty() }?.let { labels += it }
                    section?.let { labels += it }
                    val indent = cell("INDENT").trim().toIntOrNull()?.coerceIn(1, 4) ?: 1
                    val parent = levels.keys.filter { it < indent }.maxOrNull()?.let { levels[it] }

                    val extra = ArrayList<String>()
                    var day: Long? = null
                    var time: Int? = null
                    var repeat: RepeatRule? = null
                    val date = cell("DATE").trim()
                    if (date.isNotEmpty()) {
                        val recurrence = ImportPhrases.repeat(date, null)
                        if (recurrence != null) {
                            repeat = recurrence.rule
                            time = recurrence.time
                            // Выгрузка хранит повтор без первого дня («every day»): серия начинается сегодня — так же ставит
                            // задачу с повтором сам Pin. Непереводимый повтор — разовая задача без даты.
                            day = if (recurrence.rule != null) today.toEpochDay() else null
                            if (repeat == null) {
                                extra += tr("Повтор: {0}", short(date))
                                warnings += ImportSkipped(r.line, ImportReason.UNSUPPORTED, short(date))
                            }
                        } else {
                            val parsed = ImportPhrases.date(date, today, zone)
                            if (parsed == null) {
                                extra += tr("Дата: {0}", short(date))
                                warnings += ImportSkipped(r.line, ImportReason.BAD_DATE, short(date))
                            } else {
                                day = parsed.day
                                time = parsed.time
                            }
                        }
                    }
                    val deadline = cell("DEADLINE").trim()
                    if (deadline.isNotEmpty()) {
                        extra += tr("Дедлайн: {0}", ImportPhrases.date(deadline, today, zone)?.let { RuText.dateWithYear(it.day) } ?: short(deadline))
                    }
                    val duration = cell("DURATION").trim().toIntOrNull()
                    if (duration != null && duration > 0) extra += tr("По оценке: {0} мин", duration)
                    val priority = when (cell("PRIORITY").trim()) {
                        "1", "2" -> Priority.HIGH.level
                        "4" -> Priority.LOW.level
                        else -> Priority.NORMAL.level
                    }
                    tasks += ImportedTask(title, "", day, time, priority, labels, listName, repeat = repeat, line = r.line)
                    parentOf += parent
                    descriptions += cut(newLines(cell("DESCRIPTION")).trim(), MAX_FIELD_CHARS, r.line, "DESCRIPTION", warnings)
                    extras += extra.joinToString("\n")
                    notes += ""
                    levels.keys.removeAll { it > indent }
                    levels[indent] = tasks.size - 1
                    last = tasks.size - 1
                }
                "" -> skipped += ImportSkipped(r.line, ImportReason.OTHER, "TYPE")
                else -> skipped += ImportSkipped(r.line, ImportReason.UNSUPPORTED, short("TYPE=$type"))
            }
        }
        val merged = mergeChildren(tasks.mapIndexed { i, t -> t.copy(body = body(i)) }, parentOf)
        return ImportReport(ImportSource.TODOIST, merged, emptyList(), skipped, warnings, problem)
    }

    // ---------- TickTick ----------

    /**
     * Выгрузка TickTick (Settings → Backup → CSV; официального описания нет, разбор — по именам столбцов, они менялись
     * от версии к версии). Перед заголовком идут служебные строки («Date:», «Version:», легенда статусов).
     *
     * - `List Name` → список Pin («Inbox» без папки — без списка); `Folder Name` и колонка доски не переносятся.
     * - `Content` → описание; чек-лист — строки «▫»/«▪» становятся пунктами «- [ ]»/«- [x]».
     * - Подзадача (`parentId`) без своей даты, повтора и описания — пункт в описании родителя, если родитель закрыт так же;
     *   иначе отдельная задача (как в Todoist).
     * - Даты — «2026-10-14T15:18:27+0000»: день и время берутся в поясе задачи (`Timezone`), иначе в поясе устройства;
     *   «Is Floating» — как написано; «Is All Day» или одна дата — без времени.
     * - `Status`: 2 (или 1) — выполнена, -1 — отменена (закрывается как «Не получилось»: в выполненные не попадает);
     *   легенда статусов читается из начала файла. `Completed Time` → время выполнения.
     * - Повтор (`Date Repeat`/`Repeat`): `RRULE:FREQ=…` или словами («Every monday») — правилом Pin, когда переводится
     *   однозначно; иначе задача разовая, текст повтора — в описании.
     * - Напоминания (`Reminder`) и исполнитель не переносятся.
     */
    fun tickTick(csv: String, zone: ZoneId, clock: Clock): ImportReport {
        val bounded = bound(csv)
        val headerLine = bounded.text.lineSequence().take(60).firstOrNull { l ->
            val names = headerNames(l.split(',', ';', '\t'))
            "TITLE" in names && ("CONTENT" in names || "KIND" in names || "LIST NAME" in names)
        }
        val rows = Csv.parse(bounded.text, Csv.delimiter(headerLine ?: ""))
        val problem = bounded.problem ?: rows.problem()
        val header = rows.list.indexOfFirst { r -> r.cells.size <= MAX_COLUMNS && tickColumns(r.cells).let { "title" in it && it.size >= 3 } }
        if (header < 0) {
            return ImportReport(ImportSource.TICKTICK, emptyList(), emptyList(), emptyList(), problem = tr("Это не файл TickTick: нет строки с названиями столбцов"))
        }
        val col = tickColumns(rows.list[header].cells)
        val legend = statusLegend(rows.list.subList(0, header))
        val today = today(clock, zone)
        val skipped = ArrayList<ImportSkipped>()
        val warnings = ArrayList<ImportSkipped>()
        val tasks = ArrayList<ImportedTask>()
        val parentIds = ArrayList<String?>()
        for (r in rows.list.subList(header + 1, rows.list.size)) {
            if (r.cells.all { it.isBlank() }) continue
            fun cell(key: String): String = col[key]?.let { r.cells.getOrNull(it).orEmpty() } ?: ""
            val title = cut(cell("title").trim(), MAX_TITLE_CHARS, r.line, "Title", warnings)
            if (title.isEmpty()) {
                skipped += ImportSkipped(r.line, ImportReason.NO_TITLE)
                continue
            }
            val extra = ArrayList<String>()
            var rowZone = zone
            cell("timezone").trim().takeIf { it.isNotEmpty() }?.let { id -> zoneOrNull(id)?.let { rowZone = it } }
            val floating = truthy(cell("floating"))
            var day: Long? = null
            var time: Int? = null
            val due = cell("due").trim().ifEmpty { cell("start").trim() }
            if (due.isNotEmpty()) {
                val parsed = parseStamp(due)
                if (parsed == null) {
                    extra += tr("Дата: {0}", short(due))
                    warnings += ImportSkipped(r.line, ImportReason.BAD_DATE, short(due))
                } else {
                    val local = inZone(parsed, floating, rowZone)
                    day = local.toLocalDate().toEpochDay()
                    if (!(truthy(cell("allday")) || parsed.dateOnly)) time = local.hour * 60 + local.minute
                }
            }

            // Статус: «2» (в старых файлах — «1») — выполнена, «-1» — отменена; что значит код, говорит легенда из начала файла.
            val status = cell("status").trim()
            val completed = parseStamp(cell("completed").trim())
            val word = legend[status]
            val abandoned = word?.let { w -> ABANDONED.any { w.startsWith(it) } } ?: (status == "-1")
            var done = !abandoned && (
                completed != null ||
                    word?.let { w -> DONE_WORDS.any { w.startsWith(it) } } == true ||
                    (word == null && (status == "2" || status == "1"))
                )
            val repeatText = cell("repeat").trim()
            var repeat: RepeatRule? = null
            if (repeatText.isNotEmpty() && !abandoned) {
                val rule = Ics.parseRrule(repeatText)
                val anchor = day?.let { LocalDate.ofEpochDay(it) }
                // Счётчик и конец ряда (COUNT, UNTIL) у задачи Pin не выразить: такое правило оставляет задачу разовой.
                repeat = if (rule != null) {
                    if (rule.count != null || rule.until != null) null else anchor?.let { toRepeatRule(rule, it) }
                } else {
                    ImportPhrases.repeat(repeatText, anchor)?.rule
                }
                if (repeat != null) done = false else {
                    extra += tr("Повтор: {0}", short(repeatText))
                    warnings += ImportSkipped(r.line, ImportReason.UNSUPPORTED, short(repeatText))
                }
            }

            val tags = cell("tags").split(',', ';').mapNotNull { it.trim().removePrefix("#").trim().takeIf { t -> t.isNotEmpty() } }
            val list = cell("list").trim()
            val listName = list.takeIf { it.isNotEmpty() && !(it.equals("inbox", ignoreCase = true) && cell("folder").isBlank()) }
            val checklist = truthy(cell("checklist")) || cell("kind").contains("CHECKLIST", ignoreCase = true)
            tasks += ImportedTask(
                title = title,
                body = body(cut(newLines(cell("content")).trim(), MAX_FIELD_CHARS, r.line, "Content", warnings).let { checklistBody(it, checklist) }, extra),
                dueDay = day,
                timeMinutes = time,
                priority = when (val p = cell("priority").trim()) {
                    "5" -> Priority.HIGH.level
                    "3" -> Priority.NORMAL.level
                    "1" -> Priority.LOW.level
                    "0", "" -> Priority.NORMAL.level
                    else -> priorityWord(p)
                },
                tags = tags,
                listName = listName,
                done = done,
                // Повторяющаяся в Pin всегда открыта: время выполнения закрытого повтора ей не нужно. У отменённой
                // оно остаётся — по нему правило ставит запись «Не получилось» на свой день.
                completedAt = completed?.takeIf { done || abandoned }?.let { stampMillis(it, rowZone) },
                repeat = repeat,
                createdAt = parseStamp(cell("created").trim())?.let { stampMillis(it, rowZone) },
                line = r.line,
                sourceId = cell("id").trim().takeIf { it.isNotEmpty() },
                abandoned = abandoned,
            )
            parentIds += cell("parent").trim().takeIf { it.isNotEmpty() }
        }
        val bySource = HashMap<String, Int>()
        tasks.forEachIndexed { i, t -> t.sourceId?.let { bySource.putIfAbsent(it, i) } }
        val merged = mergeChildren(tasks, parentIds.map { bySource[it] })
        return ImportReport(ImportSource.TICKTICK, merged, emptyList(), skipped, warnings, problem)
    }

    // ---------- Календарь ----------

    /**
     * Календарь iCalendar (RFC 5545): `VEVENT` и `VTODO` → задачи, со своим `UID` в [ImportedTask.sourceId].
     *
     * - Задача ставится на день начала (`DTSTART`; у `VTODO` сначала `DUE`), с временем — с временем. Вся дата (`VALUE=DATE`) —
     *   без времени; длящееся несколько дней событие — на первом дне, в описании строка «По: <дата>».
     * - Значение с `Z` пересчитывается в пояс календаря (`X-WR-TIMEZONE`), иначе устройства; дата с `TZID` и дата без пояса —
     *   часы на месте события, как написаны; определения `VTIMEZONE` не читаются.
     * - `FREQ=YEARLY` (с `COUNT` и без) → важная дата ([ImportedMoment]); другой повтор — повторяющаяся задача, когда
     *   `RRULE` переводится в [RepeatRule] целиком (интервал, дни недели, день месяца, дата года); иначе разовая на первое
     *   событие со строкой «Повтор: …» в описании. `EXDATE` и изменённые отдельные повторяющиеся события (`RECURRENCE-ID`)
     *   не переносятся — отмечается в отчёте.
     * - `STATUS:COMPLETED` / `COMPLETED` → выполнена; `STATUS:CANCELLED` пропускается; `CATEGORIES` → теги; `LOCATION` и
     *   «По: …» — строками в описании; `VALARM` игнорируется; подзадачи (`RELATED-TO;RELTYPE=PARENT`) — как в TickTick.
     * - Список Pin — имя календаря (`X-WR-CALNAME`/`NAME`), иначе [listName] (обычно имя файла).
     */
    fun ics(text: String, zone: ZoneId, clock: Clock, listName: String? = null): ImportReport {
        val bounded = bound(text)
        val lines = Ics.numbered(bounded.text)
        val problem = bounded.problem ?: if (lines.size >= Ics.MAX_LINES) tr("В файле больше {0} строк — прочитано начало", Ics.MAX_LINES) else null
        if (lines.none { it.text.trimStart().startsWith("BEGIN:VCALENDAR", ignoreCase = true) }) {
            return ImportReport(ImportSource.ICS, emptyList(), emptyList(), emptyList(), problem = tr("Это не календарный файл: нет строки BEGIN:VCALENDAR"))
        }
        val skipped = ArrayList<ImportSkipped>()
        val warnings = ArrayList<ImportSkipped>()
        val tasks = ArrayList<ImportedTask>()
        val moments = ArrayList<ImportedMoment>()
        val parentIds = ArrayList<String?>()
        var calName: String? = null
        var calZone: String? = null
        val props = ArrayList<IcsLine>()
        var kind: String? = null
        var kindLine = 0
        var level = 0
        var inCalendar = false

        fun prop(name: String): IcsLine? = props.firstOrNull { it.name == name }

        // Один компонент верхнего уровня прочитан целиком.
        fun finish() {
            val k = kind ?: return
            val line = kindLine
            kind = null
            if (k == "VTIMEZONE") return
            if (k != "VEVENT" && k != "VTODO") {
                skipped += ImportSkipped(line, ImportReason.UNSUPPORTED, k)
                return
            }
            val status = prop("STATUS")?.value?.trim()?.uppercase(Locale.ROOT)
            val uid = prop("UID")?.value?.let { Ics.unescape(it).trim() }?.takeIf { it.isNotEmpty() }
            if (status == "CANCELLED") {
                skipped += ImportSkipped(line, ImportReason.UNSUPPORTED, "STATUS:CANCELLED")
                return
            }
            // Изменённый отдельный повтор (обычно выполненный экземпляр повторяющейся задачи): своё событие он бы задвоил.
            if (prop("RECURRENCE-ID") != null) {
                skipped += ImportSkipped(line, ImportReason.UNSUPPORTED, "RECURRENCE-ID")
                return
            }
            val title = cut(prop("SUMMARY")?.value?.let { Ics.unescape(it).replace('\n', ' ') }.orEmpty().trim(), MAX_TITLE_CHARS, line, "SUMMARY", warnings)
            if (title.isEmpty()) {
                skipped += ImportSkipped(line, ImportReason.NO_TITLE)
                return
            }
            val related = prop("RELATED-TO")
            val parentId = related?.takeIf { (it.param("RELTYPE") ?: "PARENT").uppercase(Locale.ROOT) == "PARENT" }
                ?.value?.let { Ics.unescape(it).trim() }?.takeIf { it.isNotEmpty() }
            val description = prop("DESCRIPTION")?.value?.let { newLines(Ics.unescape(it)).trim() }.orEmpty()
                .let { cut(it, MAX_FIELD_CHARS, line, "DESCRIPTION", warnings) }
            val extra = ArrayList<String>()
            prop("LOCATION")?.value?.let { Ics.unescape(it).trim() }?.takeIf { it.isNotEmpty() }
                ?.let { extra += tr("Место: {0}", cut(it, MAX_TITLE_CHARS, line, "LOCATION", warnings)) }

            val startProp = prop("DTSTART")
            val dueProp = if (k == "VTODO") prop("DUE") ?: startProp else startProp
            val start = startProp?.let { Ics.parseDate(it.value, it.params) }
            val anchor = dueProp?.let { Ics.parseDate(it.value, it.params) } ?: start
            val calendarZone = zoneOrNull(calZone)
            val whenOf = anchor?.let { icsWhen(it, zone, calendarZone) }
            if ((startProp != null && start == null) || (dueProp != null && anchor == null)) {
                warnings += ImportSkipped(line, ImportReason.BAD_DATE, short((dueProp ?: startProp)?.value?.trim().orEmpty()))
            }

            val ruleProp = prop("RRULE")
            val rule = ruleProp?.let { Ics.parseRrule(it.value) }
            val startDay = whenOf?.day
            var repeat: RepeatRule? = null
            if (rule != null && startDay != null) {
                val ruleText = ruleProp.value.trim()
                // Ежегодное событие — важная дата, а не задача: у Pin так помнят годовщины.
                val moment = rule.freq == "YEARLY"
                val translated = toRepeatRule(rule, LocalDate.ofEpochDay(startDay), allowLimit = moment)
                if (moment) {
                    // Счётчик, интервал и прочие части у важной даты теряются — текст правила остаётся в описании для справки.
                    val plain = translated != null && rule.count == null && rule.until == null && rule.interval == 1 && rule.byDay.isEmpty() && rule.byMonth.size <= 1 && rule.byMonthDay.size <= 1
                    if (!plain) extra += tr("Повтор: {0}", short(ruleText))
                } else if (translated != null) {
                    repeat = translated
                } else {
                    extra += tr("Повтор: {0}", short(ruleText))
                    warnings += ImportSkipped(line, ImportReason.UNSUPPORTED, short(ruleText))
                }
            }
            val categories = Ics.list(prop("CATEGORIES")?.value.orEmpty())
            if (rule != null && rule.freq == "YEARLY" && startDay != null) {
                val bodyLines = extra + listOfNotNull(whenOf.minutes?.let { tr("Время: {0}", RuText.time(it)) })
                moments += ImportedMoment(title, startDay, body(description, bodyLines), line, uid, categories)
                return
            }
            if (whenOf != null) {
                val end = prop("DTEND")?.let { Ics.parseDate(it.value, it.params) }
                val last = lastDay(whenOf, end, prop("DURATION")?.value, zone, calendarZone)
                if (last != null && last > whenOf.day) extra += tr("По: {0}", RuText.dateWithYear(last))
            }
            if (props.any { it.name == "EXDATE" }) warnings += ImportSkipped(line, ImportReason.UNSUPPORTED, "EXDATE")
            val completedProp = prop("COMPLETED")
            val completed = completedProp?.let { Ics.parseDate(it.value, it.params) }
            val created = prop("CREATED")?.let { Ics.parseDate(it.value, it.params) }
            tasks += ImportedTask(
                title = title,
                body = body(description, extra),
                dueDay = whenOf?.day,
                timeMinutes = whenOf?.minutes,
                priority = when (prop("PRIORITY")?.value?.trim()?.toIntOrNull()) {
                    in 1..4 -> Priority.HIGH.level
                    in 6..9 -> Priority.LOW.level
                    else -> Priority.NORMAL.level
                },
                tags = categories,
                listName = calName ?: listName?.trim()?.takeIf { it.isNotEmpty() },
                done = status == "COMPLETED" || completedProp != null,
                completedAt = completed?.let { stampMillis(it, zone) },
                repeat = repeat,
                createdAt = created?.let { stampMillis(it, zone) },
                line = line,
                sourceId = uid,
            )
            parentIds += parentId
        }

        for (raw in lines) {
            val l = Ics.parseLine(raw.text) ?: continue
            val value = l.value.trim()
            when (l.name) {
                "BEGIN" -> when {
                    !inCalendar -> if (value.equals("VCALENDAR", ignoreCase = true)) inCalendar = true
                    kind == null -> {
                        kind = value.uppercase(Locale.ROOT)
                        kindLine = raw.line
                        level = 1
                        props.clear()
                    }
                    // Вложенный компонент (VALARM, STANDARD…): его строки не свойства задачи.
                    else -> level++
                }
                "END" -> when {
                    inCalendar && value.equals("VCALENDAR", ignoreCase = true) -> {
                        finish()
                        inCalendar = false
                    }
                    inCalendar && kind != null -> if (level == 1) finish() else level--
                    else -> Unit
                }
                // Свойства самого календаря — между BEGIN:VCALENDAR и первым компонентом.
                "X-WR-CALNAME", "NAME" -> if (inCalendar && kind == null && calName == null && value.isNotEmpty()) calName = Ics.unescape(value)
                "X-WR-TIMEZONE" -> if (inCalendar && kind == null && calZone == null) calZone = value
                else -> if (inCalendar && kind != null && level == 1 && props.size < MAX_COLUMNS * 4) props += l
            }
        }
        // Файл оборвался без END: компонент всё равно берём.
        finish()
        val bySource = HashMap<String, Int>()
        tasks.forEachIndexed { i, t -> t.sourceId?.let { bySource.putIfAbsent(it, i) } }
        val merged = mergeChildren(tasks, parentIds.map { bySource[it] })
        return ImportReport(ImportSource.ICS, merged, moments, skipped, warnings, problem)
    }

    // ---------- Общее для трёх разборов ----------

    private class Bounded(val text: String, val problem: String?)

    /** Файл больше предела читается с начала — программа не должна повиснуть на чужом файле. */
    private fun bound(text: String): Bounded =
        if (text.length > MAX_FILE_CHARS) Bounded(text.substring(0, MAX_FILE_CHARS), tr("Файл больше {0} МБ — прочитано начало", MAX_FILE_CHARS / 1024 / 1024))
        else Bounded(text, null)

    private fun today(clock: Clock, zone: ZoneId): LocalDate = Instant.ofEpochMilli(clock.millis()).atZone(zone).toLocalDate()

    /** Поле длиннее предела обрезается — и это отмечается в отчёте, а не теряется молча. */
    private fun cut(text: String, max: Int, line: Int, field: String, warnings: MutableList<ImportSkipped>): String {
        if (text.length <= max) return text
        warnings += ImportSkipped(line, ImportReason.LIMIT, field)
        return RuText.cut(text, max)
    }

    /** Непонятое значение в описании задачи — не длиннее [MAX_QUOTE_CHARS]: чужая ячейка может быть в мегабайт. */
    private fun short(text: String): String = if (text.length <= MAX_QUOTE_CHARS) text else RuText.cut(text, MAX_QUOTE_CHARS) + "…"

    private fun headerNames(cells: List<String>): Set<String> =
        cells.mapTo(HashSet()) { it.trim().trim('"').trim('\uFEFF').trim().uppercase(Locale.ROOT) }

    /** Столбец → индекс: имя без регистра, в кавычках или нет; повторное имя не переопределяет первое. */
    private fun columns(cells: List<String>): Map<String, Int> {
        val out = HashMap<String, Int>()
        cells.forEachIndexed { i, c -> out.putIfAbsent(c.trim().trim('"').trim('\uFEFF').trim().uppercase(Locale.ROOT), i) }
        return out
    }

    private fun newLines(text: String): String = if ('\r' in text) text.replace("\r\n", "\n").replace('\r', '\n') else text

    private fun body(description: String, extra: List<String>): String = (listOf(description) + extra).filter { it.isNotEmpty() }.joinToString("\n")

    private val SPACES = Regex("""\s+""")
    private val LABEL = Regex("""(?<![\p{L}\d])@([\p{L}\d_-]+)""")
    private const val OPEN_ITEM = "\u25AB"
    private const val DONE_ITEM = "\u25AA"

    /** Описание TickTick: чек-лист записан строками «▫ пункт» / «▪ отмечен» — они становятся пунктами markdown. */
    private fun checklistBody(content: String, checklist: Boolean): String {
        if (!checklist && content.lines().none { it.trimStart().startsWith(OPEN_ITEM) || it.trimStart().startsWith(DONE_ITEM) }) return content
        return content.lines().joinToString("\n") { raw ->
            val line = raw.trim()
            when {
                line.startsWith(DONE_ITEM) -> "- [x] " + line.removePrefix(DONE_ITEM).removePrefix("\uFE0F").trim()
                line.startsWith(OPEN_ITEM) -> "- [ ] " + line.removePrefix(OPEN_ITEM).removePrefix("\uFE0F").trim()
                else -> raw.trimEnd()
            }
        }
    }

    /** Имена столбцов TickTick → известные ключи. Разбор по именам: порядок столбцов менялся от версии к версии. */
    private val TICK_COLUMNS: Map<String, String> = mapOf(
        "folder name" to "folder", "list name" to "list", "title" to "title", "kind" to "kind", "tags" to "tags", "content" to "content",
        "is check list" to "checklist", "start date" to "start", "due date" to "due", "date start time" to "start", "date end time" to "due",
        "date repeat" to "repeat", "repeat" to "repeat", "priority" to "priority", "status" to "status", "created time" to "created",
        "completed time" to "completed", "timezone" to "timezone", "is all day" to "allday", "is floating" to "floating",
        "taskid" to "id", "task id" to "id", "parentid" to "parent", "parent id" to "parent", "column" to "column", "column name" to "column",
    )

    private fun tickColumns(cells: List<String>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        cells.forEachIndexed { i, c ->
            val key = TICK_COLUMNS[c.trim().trim('"').trim('\uFEFF').trim().lowercase(Locale.ROOT)] ?: return@forEachIndexed
            out.putIfAbsent(key, i)
        }
        return out
    }

    private val ABANDONED = listOf("abandon", "won", "wont", "cancel", "dropped", "skip", "trash", "deleted")
    private val DONE_WORDS = listOf("complet", "archiv", "done", "finish", "closed")
    private val LEGEND_LINE = Regex("""\s*(-?\d+)\s+(\S+)""")

    /**
     * Легенда статусов TickTick из начала файла: «Status:» и под ним «0 Normal», «-1 Abandoned», «2 Completed» — то ли
     * отдельными строками, то ли одним полем в кавычках. Код → слово; строки легенды начинаются с числа.
     */
    private fun statusLegend(before: List<CsvRow>): Map<String, String> {
        val out = HashMap<String, String>()
        for (row in before) {
            for (cell in row.cells) {
                for (text in newLines(cell).lines()) {
                    LEGEND_LINE.matchAt(text, 0)?.let { out[it.groupValues[1]] = it.groupValues[2].lowercase(Locale.ROOT).trim(',', '.', ';') }
                }
            }
        }
        return out
    }

    private fun truthy(text: String): Boolean = text.trim().lowercase(Locale.ROOT) in listOf("true", "1", "yes", "y")

    /** Приоритет словами (встречается в некоторых выгрузках): числом его пишут чаще — там разбор цифрами. */
    private fun priorityWord(text: String): Int = when (text.lowercase(Locale.ROOT)) {
        "high", "important", "urgent" -> Priority.HIGH.level
        "low", "minor" -> Priority.LOW.level
        else -> Priority.NORMAL.level
    }

    private class When(val day: Long, val minutes: Int?)

    /** Момент из `IcsDate`: с `Z` или смещением — по часам [calZone] (пояс календаря), иначе [zone]; остальные — как написаны. */
    private fun icsWhen(d: IcsDate, zone: ZoneId, calZone: ZoneId?): When {
        val instant = d.instant()
        val local = if (instant == null) d.local else LocalDateTime.ofInstant(instant, calZone ?: zone)
        return When(local.toLocalDate().toEpochDay(), if (d.allDay) null else local.hour * 60 + local.minute)
    }

    /** Последний день длящегося события: `DTEND` не включается (вся дата — и дата с полуночью — значит «по предыдущий»); иначе `DURATION`. */
    private fun lastDay(start: When, end: IcsDate?, duration: String?, zone: ZoneId, calZone: ZoneId?): Long? {
        if (end != null) {
            val w = icsWhen(end, zone, calZone)
            return w.day - if (end.allDay || w.minutes == 0) 1 else 0
        }
        val minutes = duration?.let(::parseDuration) ?: return null
        val total = (start.minutes ?: 0) + minutes
        return start.day + (if (start.minutes == null && total % 1440 == 0) total / 1440 - 1 else total / 1440)
    }

    private val DURATION = Regex("""([+-])?P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?""")

    /** `P1D`, `P2W`, `PT1H30M`, `P1DT12H` → минуты; null — не разобралось или отрицательная. */
    private fun parseDuration(text: String): Int? {
        val m = DURATION.matchEntire(text.trim()) ?: return null
        if (m.groupValues[1] == "-") return null
        val weeks = m.groups[2]?.value?.toIntOrNull() ?: 0
        val days = m.groups[3]?.value?.toIntOrNull() ?: 0
        val hours = m.groups[4]?.value?.toIntOrNull() ?: 0
        val minutes = m.groups[5]?.value?.toIntOrNull() ?: 0
        val seconds = m.groups[6]?.value?.toIntOrNull() ?: 0
        val total = (days + 7 * weeks).toLong() * 1440 + hours * 60L + minutes + if (seconds > 0) 1 else 0
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().takeIf { weeks + days + hours + minutes + seconds > 0 }
    }

    /** Пояс по имени из файла (`Timezone`, `X-WR-TIMEZONE`, `TZID`); null — имя незнакомое (Windows-название, своя зона). */
    private fun zoneOrNull(id: String?): ZoneId? {
        val t = id?.trim()?.removeSurrounding("\"")?.removePrefix("TZID=")?.takeIf { it.isNotEmpty() } ?: return null
        // Бывает с путём впереди: «/mozilla.org/20050126_1/Europe/Berlin» — пробуем суффиксы.
        val parts = t.split('/')
        for (i in parts.indices) runCatching { ZoneId.of(parts.drop(i).joinToString("/")) }.getOrNull()?.let { return it }
        return null
    }

    /** Момент времени значения TickTick: со смещением — он и есть; без — часы пояса [zone]. */
    private fun stampMillis(stamp: Stamp, zone: ZoneId): Long = stamp.local.toInstant(stamp.offset ?: zone.rules.getOffset(stamp.local)).toEpochMilli()

    /** Момент времени значения iCalendar: `Z` или смещение — он и есть; `TZID` и плавающие — часы [zone] (определения зон не читаются). */
    private fun stampMillis(d: IcsDate, zone: ZoneId): Long = (d.instant() ?: d.local.atZone(zone).toInstant()).toEpochMilli()

    private class Stamp(val local: LocalDateTime, val offset: ZoneOffset?, val dateOnly: Boolean)

    private val STAMP = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})(?:[T ](\d{1,2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?\s*(Z|[+-]\d{2}:?\d{2})?)?""")

    /** Время TickTick: `2026-10-14T15:18:27+0000`, `2026-10-14 08:00:00`, `2026-10-14T08:00:00Z` или одна дата. */
    private fun parseStamp(text: String): Stamp? {
        val m = STAMP.matchEntire(text.trim()) ?: return null
        val date = runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull() ?: return null
        val hour = m.groups[4] ?: return Stamp(date.atStartOfDay(), null, dateOnly = true)
        val time = runCatching { LocalTime.of(hour.value!!.toInt(), m.groupValues[5].toInt(), m.groupValues[6].ifEmpty { "0" }.toInt()) }.getOrNull() ?: return null
        val zone = m.groupValues[7]
        val offset = when {
            zone.isEmpty() -> null
            zone.equals("Z", ignoreCase = true) -> ZoneOffset.UTC
            else -> runCatching {
                val sign = if (zone[0] == '-') -1 else 1
                val digits = zone.drop(1).replace(":", "")
                ZoneOffset.ofHoursMinutes(sign * digits.take(2).toInt(), sign * digits.drop(2).toInt())
            }.getOrNull()
        }
        if (zone.isNotEmpty() && offset == null) return null
        return Stamp(LocalDateTime.of(date, time), offset, dateOnly = false)
    }

    /** Часы в поясе [zone]: значение со смещением (не «плавающее») пересчитывается, остальное — как написано. */
    private fun inZone(stamp: Stamp, floating: Boolean, zone: ZoneId): LocalDateTime =
        if (stamp.offset != null && !floating) LocalDateTime.ofInstant(stamp.local.toInstant(stamp.offset), zone) else stamp.local

    // ---------- RRULE → RepeatRule ----------

    /**
     * Правило `RRULE` → правило Pin, если оно переводится целиком: только частота, интервал, дни недели, день месяца или
     * дата года (как в [start]). Счётчик, конец ряда и всё остальное ([IcsRule.other]) Pin не умеет — null; для yearly —
     * важной даты — счётчик допустим ([allowLimit]).
     */
    private fun toRepeatRule(r: IcsRule, start: LocalDate, allowLimit: Boolean = false): RepeatRule? {
        // Последний день месяца общепринято пишут «все семь дней недели;BYSETPOS=-1»; прочие порядковые номера («2TU») Pin не умеет.
        val lastOfMonth = r.freq == "MONTHLY" && r.byDay.size == 7 && r.byDay.mapNotNull(Ics::dayOfWeek).size == 7
        if (r.other || (r.bySetpos.isNotEmpty() && !(lastOfMonth && r.bySetpos == listOf(-1))) || ((r.count != null || r.until != null) && !allowLimit)) {
            return null
        }
        val n = r.interval
        val plain = r.byMonthDay.isEmpty() && r.byMonth.isEmpty()
        return when (r.freq) {
            "DAILY" -> if (plain && r.byDay.isEmpty()) (if (n == 1) RepeatRule.Daily else RepeatRule.EveryNDays(n)) else null
            "WEEKLY" -> if (plain) {
                val days = r.byDay.mapNotNull(Ics::dayOfWeek)
                // Порядковый день («2TU» — второй вторник) простым днём недели не считается.
                when {
                    days.isEmpty() -> if (n == 1) RepeatRule.Weekly(setOf(start.dayOfWeek)) else null
                    days.size != r.byDay.size -> null
                    n == 1 -> RepeatRule.Weekly(days.toSet())
                    // «Каждые две недели по вторникам» с началом во вторник — это каждые 14 дней; с началом в другой день
                    // правила не равны (ряд шёл бы не с того дня).
                    days.size == 1 && days[0] == start.dayOfWeek -> (7L * n).takeIf { it in 2..Int.MAX_VALUE.toLong() }?.let { RepeatRule.EveryNDays(it.toInt()) }
                    else -> null
                }
            } else null
            // Число месяца здесь и есть суть правила, поэтому BYMONTHDAY не мешает; BYMONTH с ним вместе Pin не умеет.
            "MONTHLY" -> if (n == 1 && r.byMonth.isEmpty()) {
                when {
                    lastOfMonth -> RepeatRule.Monthly(null)
                    r.byDay.isNotEmpty() -> null
                    r.byMonthDay.size == 1 -> r.byMonthDay[0].let { d -> if (d == -1) RepeatRule.Monthly(null) else d.takeIf { it in 1..31 }?.let { RepeatRule.Monthly(it) } }
                    r.byMonthDay.isEmpty() -> RepeatRule.Monthly(start.dayOfMonth)
                    else -> null
                }
            } else null
            "YEARLY" -> if (n == 1 && r.byDay.isEmpty()) {
                val months = r.byMonth.ifEmpty { listOf(start.monthValue) }
                val days = r.byMonthDay.ifEmpty { listOf(start.dayOfMonth) }
                if (months.size != 1 || days.size != 1 || days[0] !in 1..31 || months[0] !in 1..12) null
                else runCatching { RepeatRule.Yearly(months[0], days[0]) }.getOrNull()
            } else null
            else -> null
        }
    }

    // ---------- Подзадачи ----------

    /**
     * Подзадачи без своей даты, повтора и описания — пунктами «- [ ]» в описании родителя ([parentOf] — индекс родителя
     * в [tasks], null — корень). Со своей датой, повтором или описанием — отдельная задача: иначе их данные потерялись бы
     * в чужом описании. Родитель закрыт иначе (выполнен, а подзадача нет, или наоборот) — подзадача тоже остаётся
     * отдельной задачей: открытая работа не должна прятаться в закрытой. Подзадача подзадачи — с отступом.
     * Возвращает задачи без приклеенных.
     */
    private fun mergeChildren(tasks: List<ImportedTask>, parentOf: List<Int?>): List<ImportedTask> {
        val n = tasks.size
        if (n == 0 || parentOf.all { it == null }) return tasks
        fun parent(i: Int): Int? = parentOf.getOrNull(i)?.takeIf { it in 0 until n && it != i }
        fun mergeable(i: Int, into: Int): Boolean {
            val t = tasks[i]
            return t.dueDay == null && t.repeat == null && t.body.isBlank() && closed(t) == closed(tasks[into])
        }
        // holder[i] — самостоятельный предок i (или сама i). Обход итеративный: цепочка родителей в чужом файле может быть
        // любой длины и закольцована.
        val holder = IntArray(n) { -1 }
        fun top(start: Int): Int {
            val path = ArrayList<Int>()
            val onPath = HashSet<Int>()
            var cur = start
            while (holder[cur] < 0 && cur !in onPath) {
                val p = parent(cur) ?: break
                onPath += cur
                path += cur
                cur = p
            }
            var h = if (holder[cur] >= 0) holder[cur] else cur
            for (j in path.asReversed()) {
                h = if (mergeable(j, h)) h else j
                holder[j] = h
            }
            if (holder[start] < 0) holder[start] = h
            return holder[start]
        }
        val bodies = arrayOfNulls<StringBuilder>(n)
        val removed = BooleanArray(n)
        for (i in 0 until n) {
            val h = top(parent(i) ?: continue)
            if (h == i || !mergeable(i, h)) continue
            val sb = bodies[h] ?: StringBuilder(tasks[h].body).also { bodies[h] = it }
            // Отступ: сколько звеньев между подзадачей и тем, в чьё описание она идёт.
            var depth = 0
            var cur = i
            while (true) {
                val up = parent(cur) ?: break
                if (up == h || up == cur) break
                depth++
                cur = up
            }
            val tags = tasks[i].tags.filter { it.isNotBlank() }.joinToString("") { " #$it" }
            appendItem(sb, "  ".repeat(depth.coerceAtMost(8)) + "- [" + (if (tasks[i].done || tasks[i].abandoned) "x" else " ") + "] " + tasks[i].title + tags)
            removed[i] = true
        }
        return tasks.mapIndexed { i, t -> if (removed[i]) null else bodies[i]?.toString()?.let { t.copy(body = it) } ?: t }.filterNotNull()
    }

    private fun closed(t: ImportedTask): Int = if (t.abandoned) 2 else if (t.done) 1 else 0

    /** Дописать пункт списка в описание: после другого пункта — сразу, после текста — с пустой строкой. */
    private fun appendItem(sb: StringBuilder, item: String) {
        val text = sb.toString()
        when {
            text.isEmpty() || text.endsWith("\n") -> sb.append(item)
            text.substringAfterLast('\n').startsWith("- ") -> sb.append('\n').append(item)
            else -> sb.append("\n\n").append(item)
        }
    }
}
