package com.sonnik.pin.data

import com.sonnik.pin.engine.*
import java.util.concurrent.ConcurrentHashMap

/** В файле остаётся обычная wiki-ссылка. Тип документа задаёт каталог, подпись можно менять независимо. */
data class DocumentRef(
    val target: String, val label: String, val heading: String, val embed: Boolean, val range: IntRange,
) {
    /** У старой ссылки может не быть подписи. Не выводим UUID вместо названия документа. */
    fun displayLabel(document: PinDocument?): String {
        if ('/' !in target || label != target.substringAfterLast('/')) return label
        return document?.title?.takeIf { it.isNotBlank() } ?: if (identifier.matches(label)) tr("Ссылка") else label
    }

    companion object {
        private val identifier = Regex("(?i)[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
        private val headingLine = Regex("""^(#{1,6})[ \t]+(.+)$""")

        /** Та же граница кода и экранирования, что у готовой ссылки. */
        fun canLink(text: String, start: Int): Boolean {
            val opening = if (text.getOrNull(start - 1) == '!') start - 1 else start
            if (text.getOrNull(opening - 1) == '\\') return false
            WikiLinks.prose(text) { row, _, offset ->
                if (offset > opening) return false
                if (opening <= offset + row.length) {
                    return WikiLinks.CodeScan(row).isProse(opening - offset)
                }
            }
            return false
        }

        fun parse(text: String): List<DocumentRef> {
            if ("[[" !in text) return emptyList()
            val found = mutableListOf<DocumentRef>()
            visitLinks(text, withLines = false) { ref, _, _, _ -> found.add(ref) }
            return found
        }

        private fun target(address: String) = address.trim().removeSuffix(".md")

        /** Списку связанных документов не нужны подписи, позиции и номера строк. */
        internal fun visitTargets(text: String, visit: (String) -> Unit) {
            if ("[[" !in text) return
            WikiLinks.visit(text, withLines = false) { _, _, _, match ->
                val (_, raw) = match.destructured
                visit(target(WikiLinks.withoutHeading(raw)))
            }
        }

        internal fun visitLinks(text: String, withLines: Boolean = true, visit: (DocumentRef, String, Int, IntRange) -> Unit) {
            WikiLinks.visit(text, withLines) { row, line, offset, m ->
                val (_, raw, alias) = m.destructured
                val address = WikiLinks.withoutHeading(raw)
                val target = target(address)
                val ref = DocumentRef(target, alias.ifBlank { target.substringAfterLast('/') },
                    raw.drop(address.length + 1).trim(), m.value.startsWith("!"),
                    (offset + m.range.first)..(offset + m.range.last))
                visit(ref, row, line, m.range)
            }
        }

        /** Если в текст попал целый экспорт Pin, скрываем только его шапку. Номера строк важны для галочек. */
        fun previewBody(body: String): String {
            if (!body.startsWith("---") && !body.startsWith("\uFEFF---")) return body
            val doc = MdDoc.parse(body)
            if (doc.string("type") != "note" || doc.string("id") == null ||
                "created" !in doc.fields || "updated" !in doc.fields) return body
            return "\n".repeat(body.count { it == '\n' } - doc.body.count { it == '\n' }) + doc.body
        }

        fun readableLinks(text: String, documents: Documents? = null): String {
            if ("[[" !in text) return text
            val out = StringBuilder(text.length)
            var from = 0
            visitLinks(text, withLines = false) { ref, _, _, _ ->
                out.append(text, from, ref.range.first)
                val document = if ('/' in ref.target && ref.label == ref.target.substringAfterLast('/'))
                    documents?.byAddress(ref.target) else null
                out.append(ref.displayLabel(document))
                from = ref.range.last + 1
            }
            return if (from == 0) text else out.append(text, from, text.length).toString()
        }

        /** Сначала разбираем целую строку. Иначе граница фрагмента попадает внутрь адреса ссылки. */
        fun excerpt(body: String, term: String = "", documents: Documents? = null): String {
            val first = mutableListOf<String>()
            val needle = term.replace('ё', 'е', ignoreCase = true)
            for (line in previewBody(body).lineSequence()) {
                if (line.isBlank() || line.all { it in "|- :" }) continue
                val readable = readableLinks(Markdown.withoutDoneMarks(line.trim()), documents)
                    .trimStart('#', '>', '|', ' ').trimEnd('|', ' ')
                    .replace("- [ ] ", "☐ ").replace("- [x] ", "☑ ", ignoreCase = true)
                    .replace("**", "")
                if (readable.isBlank()) continue
                if (first.size < 3) first.add(readable)
                if (term.isEmpty()) {
                    if (first.size == 3) break
                } else {
                    val index = readable.replace('ё', 'е', ignoreCase = true).indexOf(needle, ignoreCase = true)
                    if (index >= 0) return readable.drop((index - 36).coerceAtLeast(0)).take(180)
                }
            }
            return first.joinToString("\n").take(180)
        }

        fun link(folder: String, id: String, title: String): String {
            val label = title.replace('[', '(').replace(']', ')').replace('\n', ' ').replace('\r', ' ').replace('|', '·')
            return "[[$folder/$id|$label]]"
        }

        data class Heading(val title: String, val level: Int, val line: Int, val offset: Int)

        /** Позиции относятся к исходному Markdown, даже с CRLF и повторяющимися заголовками. */
        fun outline(body: String): List<Heading> = buildList {
            WikiLinks.prose(body) { row, index, offset ->
                val m = headingLine.matchEntire(row.trimStart()) ?: return@prose
                val title = m.groupValues[2].trim()
                if (title.isNotEmpty()) add(Heading(title, m.groupValues[1].length, index, offset))
            }
        }

        data class Section(val text: String, val firstLine: Int)

        fun section(body: String, heading: String): String = sectionWithPosition(body, heading).text

        /** Номер строки в открытом разделе отсчитывается от строки после заголовка в исходной заметке. */
        fun sectionWithPosition(body: String, heading: String, headingLineIndex: Int? = null): Section {
            if (heading.isBlank()) return Section(body, 0)
            var first = -1
            var level = 0
            WikiLinks.prose(body) { row, index, _ ->
                val match = headingLine.matchEntire(row.trimStart()) ?: return@prose
                val depth = match.groupValues[1].length
                if (first < 0 && (headingLineIndex == null || index == headingLineIndex) && Markdown.sameName(match.groupValues[2].trim(), heading)) {
                    first = index + 1
                    level = depth
                } else if (first >= 0 && depth <= level) {
                    return Section(body.lineSequence().drop(first).take(index - first).joinToString("\n"), first)
                }
            }
            // После правки исходной заметки строка могла сместиться.
            if (first < 0 && headingLineIndex != null) return sectionWithPosition(body, heading)
            return if (first < 0) Section("", 0) else Section(body.lineSequence().drop(first).joinToString("\n"), first)
        }
    }
}

data class PinDocument(
    val kind: String, val id: String, val title: String, val body: String, val typeName: String,
    val tags: List<String> = emptyList(), val note: NoteDraft? = null, val related: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
    val closedTask: Boolean = false,
) {
    val key = "$kind/$id"
    val archived get() = note?.archived == true
    fun link() = DocumentRef.link(kind, id, title)
}

class Documents(
    entries: Collection<EntryEntity>, people: List<PersonEntity>, lists: List<ListEntity>, disabled: Set<Feature> = emptySet(),
    today: Long? = null,
) {
    val attachments = Feature.ATTACHMENTS !in disabled
    val tags = Feature.TAGS !in disabled
    val all: List<PinDocument> by lazy { buildList {
        for (e in entries) {
            if (e.deleted || e.disabled || !Feature.visible(e.entryType, disabled)) continue
            val note = if (e.entryType == EntryType.NOTE) NoteDraft.of(e) else null
            if (note?.trashed == true) continue
            val related = e.personIdList.map { "people/$it" } + listOfNotNull(e.listId?.let { "lists/$it" })
            val oldTitles = if (e.extra?.contains("pin_aliases") == true)
                MdFiles.decodeExtra(e.extra)["pin_aliases"].orEmpty().lines() else emptyList()
            val kind = MdFiles.folderOf(e.entryType)
            // Как в списке задач человека, учитываем следующий открытый повтор.
            val closed = kind == "tasks" && !Assignments.isOpenTask(if (today == null) e else e.revived(today))
            add(PinDocument(kind, e.id, e.title, e.body,
                Search.typeTitle(e.entryType), e.tagList, note, related, oldTitles, closedTask = closed))
        }
        if (Feature.PEOPLE !in disabled) for (p in people) if (!p.deleted)
            add(PinDocument("people", p.id, p.name, p.note, tr("Человек")))
        if (Feature.LISTS !in disabled) for (l in lists) if (!l.deleted)
            add(PinDocument("lists", l.id, l.name, "", tr("Список")))
    } }
    val byKey by lazy { all.associateBy { it.key } }
    private val byName by lazy { all.groupBy { Search.normalize(it.title) } }
    private val aliases by lazy { all.flatMap { doc -> doc.aliases.map { Search.normalize(it) to doc } }.groupBy({ it.first }, { it.second }) }

    fun byAddress(target: String): PinDocument? {
        byKey[target]?.let { return it }
        // Перенос между задачами и планами сохраняет id записи.
        val other = when (target.substringBefore('/')) {
            "tasks" -> "plans"
            "plans" -> "tasks"
            else -> null
        }
        if (other != null && '/' in target) byKey["$other/${target.substringAfter('/')}"]?.let { return it }
        return null
    }

    fun resolve(target: String, source: PinDocument? = null): PinDocument? {
        byAddress(target)?.let { return it }
        if (target.isBlank()) return source
        val kind = target.substringBefore('/', "")
        val name = Search.normalize(target.substringAfterLast('/'))
        val matches = byName[name].orEmpty().ifEmpty { aliases[name].orEmpty() }
        if (kind.isNotBlank()) return matches.singleOrNull { it.kind == kind }
        // Старые [[Имя]] в поручениях обозначают человека. При совпадении новая заметка выбирается по id.
        return matches.singleOrNull { it.kind == "people" } ?: matches.singleOrNull()
    }

    // В all уже нет корзины. Открытие списка ссылок и быстрый переход используют
    // один список заметок без архива, в исходном порядке.
    private val activeNotes by lazy { all.filter { it.note != null && !it.archived } }

    // У каждого снимка документов свои названия и подписи. Готовим текст для
    // подсказок только при вводе первого непустого запроса.
    private val suggestionText by lazy {
        all.map { doc ->
            Search.normalize(buildString {
                append(doc.title).append(' ').append(doc.typeName)
                doc.note?.let { append(' ').append(it.folder) }
                for (alias in doc.aliases) append(' ').append(alias)
            })
        }
    }

    /** Сначала заметки, внутри каждой группы — совпадения с начала заголовка.
     * Достаточно первых 12 в каждой группе, порядок равных сохраняется без сортировки. */
    fun suggestions(query: String, editingNote: String? = null, embed: Boolean = false): List<PinDocument> {
        val limit = 12
        if (query.isEmpty() && (embed || editingNote != null)) {
            val notes = activeNotes.asSequence().filter { it.id != editingNote }
            // Остальные документы нужны, только если заметок меньше лимита.
            val choices = if (embed) notes else notes + all.asSequence().filter { it.note == null }
            return choices.take(limit).toList()
        }
        val words = Search.words(query)
        val groups = List(4) { mutableListOf<PinDocument>() }
        for ((i, doc) in all.withIndex()) {
            if (doc.archived || (embed && doc.note == null) || (doc.note != null && doc.id == editingNote)) continue
            val base = if (editingNote != null && doc.note == null) 2 else 0
            val group = if (doc.title.startsWith(query, ignoreCase = true)) base else base + 1
            if (groups[group].size == limit) continue
            if (words.isNotEmpty() && words.any { it !in suggestionText[i] }) continue
            groups[group].add(doc)
            if (groups[0].size == limit) break
        }
        return groups.flatten().take(limit)
    }

    internal fun searchableNoteBody(body: String): String =
        Markdown.withoutDoneMarks(DocumentRef.readableLinks(DocumentRef.previewBody(body), this))

    // Список и быстрый переход разделяют разбор сохранённых заметок. Кэш живёт
    // только до смены Documents: даже без правки текста могла смениться подпись ссылки.
    private val noteBodies = ConcurrentHashMap<String, String>()
    private var remainingChars = 2 * 1024 * 1024

    // При полном сканировании вытеснение ранних заметок поздними обнулило бы
    // пользу кэша на каждой следующей букве. Остальные тексты ищем без сохранения.
    private fun normalizedBody(body: String): String {
        noteBodies[body]?.let { return it }
        val text = Search.normalize(searchableNoteBody(body))
        synchronized(noteBodies) {
            if (text.length <= remainingChars && noteBodies.size < 2048 &&
                noteBodies.putIfAbsent(body, text) == null) remainingChars -= text.length
        }
        return text
    }

    // При прокрутке карточки покидают композицию. Оставляем только недавние
    // короткие фрагменты, в том числе для возврата из быстрого перехода.
    private val excerpts = object : LinkedHashMap<Pair<String, String>, String>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, String>?) = size > 128
    }

    internal fun excerpt(body: String, term: String): String = synchronized(excerpts) {
        excerpts.getOrPut(body to term) { DocumentRef.excerpt(body, term, this) }
    }

    private fun matchesNote(note: NoteDraft, words: List<String>, heading: String): Boolean {
        val tagText = if (tags) Search.normalize(note.tags) else ""
        var body: String? = null
        for (word in words) {
            if (word in heading || word in tagText) continue
            if (body == null) body = normalizedBody(note.body)
            if (word !in body) return false
        }
        return true
    }

    internal fun matchesNote(note: NoteDraft, words: List<String>): Boolean =
        words.isEmpty() || matchesNote(note, words, Search.normalize(note.title + " " + note.folder))

    private class NoteLookup(val doc: PinDocument) {
        val title = Search.normalize(doc.title)
        val aliases = doc.aliases.map(Search::normalize)
        val heading = (listOf(title, Search.normalize(doc.note!!.folder)) + aliases).joinToString(" ")
    }

    private val noteLookups by lazy { activeNotes.map(::NoteLookup) }

    /** Точные названия выше старых имён, папок и содержимого. Пустой запрос открывает недавние. */
    fun quickNotes(query: String, recent: List<String>, excludeId: String? = null): List<PinDocument> {
        val q = Search.normalize(query)
        val words = Search.words(q)
        val rank = recent.withIndex().associate { it.value to it.index }
        return noteLookups.asSequence().filter { it.doc.id != excludeId }
            .mapNotNull { lookup ->
                val doc = lookup.doc
                val score = when {
                    q.isEmpty() || lookup.title == q -> 0
                    lookup.title.startsWith(q) -> 1
                    q in lookup.aliases -> 2
                    q in lookup.title -> 3
                    words.all { it in lookup.heading } -> 4
                    matchesNote(doc.note!!, words, lookup.heading) -> 5
                    else -> return@mapNotNull null
                }
                score to doc
            }.sortedWith(compareBy<Pair<Int, PinDocument>> { it.first }.thenBy { rank[it.second.id] ?: Int.MAX_VALUE })
            .take(20).map { it.second }.toList()
    }

    data class Backlink(
        val source: PinDocument,
        val path: String,
        val heading: DocumentRef.Companion.Heading?,
        val targetHeading: String,
        val context: String,
        val sourceLine: Int,
    )

    /** Убираем категорию на краю строки, внутри предложения оставляем читаемую подпись. */
    private fun backlinkContext(row: String, range: IntRange): String {
        val before = Markdown.withoutListMarker(row.substring(0, range.first)).trim()
        val after = Markdown.withoutDoneMark(row.substring(range.last + 1)).trim()
        val separators = "-–—:·"
        val text = when {
            before.isEmpty() && after.isEmpty() -> return ""
            after.trimEnd('.', ',', ';').isBlank() && before.isNotEmpty() && before.last() in separators ->
                before.dropLast(1)
            before.isEmpty() && after.isNotEmpty() && after.first() in separators -> after.drop(1)
            else -> Markdown.withoutListMarker(row)
        }
        return DocumentRef.readableLinks(text.trim(), this).replace("**", "")
    }

    private class LastLinks(val key: String, val section: String, val sources: List<PinDocument>, val rows: List<Backlink>)
    @Volatile private var lastLinks: LastLinks? = null

    /** При возврате в карточку важны и раздел, и фильтры. Не держим строки всех просмотренных карточек. */
    fun backlinks(key: String, section: String = "", sources: List<PinDocument> = related(key, incoming = true)): List<Backlink> {
        if (sources.isEmpty()) return emptyList()
        val cached = lastLinks
        if (cached != null && cached.key == key && cached.section == section && cached.sources == sources) return cached.rows
        val rows = collectBacklinks(key, section, sources)
        lastLinks = if (sources.size <= 1024 && rows.size <= 1024 &&
            rows.sumOf { it.context.length.toLong() + it.path.length + it.targetHeading.length } <= 256 * 1024)
            LastLinks(key, section, sources.toList(), rows) else null
        return rows
    }

    /** Граф объединяет пары документов. Здесь нужна отдельная строка для каждого вхождения. */
    private fun collectBacklinks(key: String, section: String, sources: List<PinDocument>): List<Backlink> = buildList {
        for (doc in sources) {
            if ("[[" !in doc.body) continue
            val outline = if (doc.note != null) DocumentRef.outline(doc.body) else emptyList()
            var next = 0
            val parents = mutableListOf<DocumentRef.Companion.Heading>()
            DocumentRef.visitLinks(doc.body) { ref, row, line, range ->
                if (section.isNotBlank() && !Markdown.sameName(section, ref.heading)) return@visitLinks
                if (resolve(ref.target, doc)?.key != key) return@visitLinks
                while (next < outline.size && outline[next].offset <= ref.range.first) {
                    val h = outline[next++]
                    while (parents.isNotEmpty() && parents.last().level >= h.level) parents.removeAt(parents.lastIndex)
                    parents.add(h)
                }
                val path = buildString {
                    append(doc.title)
                    for (h in parents) append('/').append(DocumentRef.readableLinks(h.title, this@Documents))
                }
                val context = if (parents.lastOrNull()?.line == line) ""
                    else backlinkContext(row, range)
                add(Backlink(doc, path, parents.lastOrNull(), ref.heading, context, line))
            }
        }
    }

    private fun targets(doc: PinDocument, visit: (PinDocument) -> Unit) {
        DocumentRef.visitTargets(doc.body) { raw ->
            resolve(raw, doc)?.takeIf { it.key != doc.key }?.let(visit)
        }
        for (key in doc.related) if (key != doc.key) byKey[key]?.let(visit)
    }

    // Источники идут в порядке каталога. Повторные упоминания и назначение
    // в той же записи дают один источник даже при нескольких разных адресатах.
    private val sourcesByTarget by lazy {
        val sources = mutableMapOf<String, MutableList<PinDocument>>()
        for (doc in all) targets(doc) { target ->
            val list = sources.getOrPut(target.key) { ArrayList() }
            if (list.lastOrNull() !== doc) list.add(doc)
        }
        sources
    }

    // Полный набор рёбер нужен только экрану графа.
    val edges by lazy {
        buildSet<Pair<String, String>> {
            for (doc in all) targets(doc) { target -> add(doc.key to target.key) }
        }
    }

    fun related(key: String, incoming: Boolean): List<PinDocument> {
        if (incoming) return sourcesByTarget[key].orEmpty()
        val doc = byKey[key] ?: return emptyList()
        val seen = mutableSetOf<String>()
        return buildList { targets(doc) { if (seen.add(it.key)) add(it) } }
    }
}

/** Обе платформы индексируют подписи ссылок, папку и прежние названия заметки одинаково. */
fun buildSearchItems(
    entries: Map<String, EntryEntity>, people: List<PersonEntity>, lists: Map<String, ListEntity>,
    disabled: Set<Feature> = emptySet(),
): List<SearchItem> {
    val docs = Documents(entries.values, people, lists.values.toList(), disabled)
    val names = people.associate { it.id to it.name }
    return entries.values.mapNotNull { e ->
        if (e.deleted || e.disabled || !Feature.visible(e.entryType, disabled)) return@mapNotNull null
        val note = if (e.entryType == EntryType.NOTE) NoteDraft.of(e) else null
        if (note != null && (note.archived || note.trashed)) return@mapNotNull null
        val extra = listOfNotNull(
            note?.folder,
            if (note != null && e.extra?.contains("pin_aliases") == true) MdFiles.decodeExtra(e.extra)["pin_aliases"] else null,
            e.personIdList.mapNotNull(names::get).joinToString(" ").takeIf { it.isNotEmpty() },
            e.occasionId?.let { entries[it]?.title },
            e.price,
            e.listId?.let { lists[it]?.name },
            e.commentsText().takeIf { it.isNotEmpty() },
        ).joinToString(" ")
        val body = if (note != null) docs.searchableNoteBody(e.body) else DocumentRef.readableLinks(e.body, docs)
        SearchItem(e.id, e.entryType, e.title, body, e.tagList, e.entryPriority, e.entryStatus,
            e.dueDay ?: e.momentDay, extra, e.completedDay, e.updatedAt)
    }
}
