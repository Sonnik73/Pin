package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import java.util.UUID

/** Одноразовые запросы из поиска, календаря, быстрых действий и ссылок. */
internal class NoteNavigation(val activate: () -> Unit) {
    // Сброс задержки автосохранения до остановки Activity или смены общего файла.
    var flushEditor: (() -> Unit)? = null
    var switching by mutableStateOf(false)
    fun switch() {
        switching = true
        activate()
    }
    var plan by mutableStateOf<String?>(null)
    var editorOpen by mutableStateOf(false)
    var fullScreen by mutableStateOf(false)
    var request by mutableStateOf<NoteRequest?>(null)
    fun show(id: String? = null, day: Long? = null, draft: NoteDraft? = null, heading: String = "", graph: String? = null, headingLine: Int? = null, sourceLine: Int? = null) {
        request = NoteRequest(id, day, draft, heading, graph, headingLine, sourceLine)
        activate()
    }
}
internal class NoteRequest(val id: String?, val day: Long?, val draft: NoteDraft?, val heading: String, val graph: String?, val headingLine: Int?, val sourceLine: Int?)
internal val LocalNotes = compositionLocalOf<NoteNavigation?> { null }
internal class DocumentAccess(val documents: Documents, val open: (PinDocument) -> Unit)
internal val LocalDocuments = compositionLocalOf<DocumentAccess?> { null }

@Composable
internal fun JournalButton(day: Long) {
    val nav = LocalNotes.current ?: return
    PinTextButton({ nav.show(day = day) }) { Text(tr("Дневник")) }
}

@Composable
internal fun NoteBacklinks(key: String, section: String) {
    val access = LocalDocuments.current ?: return
    val docs = access.documents
    val links = remember(docs, key, section) { docs.backlinks(key, section) }
    BacklinkRows(key, section, links, access)
}

/** В карточке уже есть прокрутка. Небольшие списки прокручиваются вместе с ней,
 * для длинных ограничиваем высоту и создаём только видимые строки. */
@Composable
private fun LinkRows(count: Int, row: @Composable (Int) -> Unit) {
    if (count <= 32) repeat(count) { row(it) }
    else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
        items(count) { row(it) }
    }
}

@Composable
private fun BacklinkRows(key: String, section: String, links: List<Documents.Backlink>, access: DocumentAccess) {
    if (links.isEmpty() && !key.startsWith("people/")) return
    val docs = access.documents
    val nav = LocalNotes.current
    Column(Modifier.fillMaxWidth()) {
        Text(tr("Обратные ссылки") + " · " + links.size, style = MaterialTheme.typography.titleSmall)
        LinkRows(links.size) { index ->
            val link = links[index]
            val doc = link.source
            PinTextButton({
                if (doc.note != null && nav != null) {
                    nav.show(doc.id, heading = link.heading?.title.orEmpty(), headingLine = link.heading?.line,
                        sourceLine = link.sourceLine.takeIf { link.context.isNotEmpty() })
                } else access.open(doc)
            }, Modifier.fillMaxWidth()) {
                val path = buildString {
                    append("↙ ").append(doc.typeName).append(" · ").append(link.path)
                    if (section.isBlank() && link.targetHeading.isNotBlank()) {
                        append(" → ").append(docs.byKey[key]?.title.orEmpty()).append('/').append(link.targetHeading)
                    }
                    if (doc.archived) append(" · ").append(tr("Архив"))
                    if (doc.closedTask && key.startsWith("people/")) append(" · ").append(tr("Закрытая задача"))
                }
                if (link.context.isEmpty()) Text(path, Modifier.fillMaxWidth())
                else Column(Modifier.fillMaxWidth()) {
                    Text(link.context, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PersonLinkOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun DocumentLinks(key: String) {
    val access = LocalDocuments.current ?: return
    val docs = access.documents
    // Назначение задачи — связь, но не упоминание. Считаем только явные ссылки в тексте.
    val person = key.startsWith("people/")
    val sources = remember(key, docs) { if (key.startsWith("notes/")) emptyList() else docs.related(key, true) }
    val targets = remember(key, docs) { docs.related(key, false) }
    var showClosed by rememberSaveable(key) { mutableStateOf(false) }
    var showArchive by rememberSaveable(key) { mutableStateOf(false) }
    if (person) {
        if (sources.any { it.closedTask } || targets.any { it.closedTask }) {
            PersonLinkOption(tr("Показывать выполненные и закрытые задачи"), showClosed) { showClosed = it }
        }
        if (sources.any { it.archived } || targets.any { it.archived }) {
            PersonLinkOption(tr("Показывать заметки из архива"), showArchive) { showArchive = it }
        }
    }
    fun visible(doc: PinDocument) = !person || ((showClosed || !doc.closedTask) && (showArchive || !doc.archived))
    // Не разбираем строки скрытых задач и архивных заметок повторно для поиска упоминаний.
    val filtered = remember(key, docs, showClosed, showArchive) { if (person) sources.filter(::visible) else sources }
    val shown = remember(key, docs, filtered) { if (person) docs.backlinks(key, sources = filtered) else emptyList() }
    BacklinkRows(key, "", shown, access)
    val incoming = remember(filtered, shown) {
        val listed = shown.mapTo(mutableSetOf()) { it.source.key }
        filtered.filterNot { it.key in listed }
    }
    val outgoing = remember(key, docs, showClosed, showArchive) { targets.filter(::visible) }
    if (incoming.isEmpty() && outgoing.isEmpty() && shown.isEmpty()) return
    val nav = LocalNotes.current
    var expanded by remember(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        NoteStrip {
            if (incoming.isNotEmpty() || outgoing.isNotEmpty()) PinTextButton({ expanded = !expanded }) {
                Text((if (expanded) "▾ " else "▸ ") + tr("Связи") + " · " + (incoming.size + outgoing.size))
            }
            if (nav != null && !key.startsWith("notes/")) PinTextButton({ nav.show(graph = key) }) { Text(tr("Граф")) }
        }
        if (expanded) LinkRows(incoming.size + outgoing.size) { index ->
            val direction = if (index < incoming.size) "↙ " else "↗ "
            val doc = incoming.getOrNull(index) ?: outgoing[index - incoming.size]
            PinTextButton({ access.open(doc) }) {
                Text(direction + doc.typeName + " · " + doc.title + when {
                    doc.archived -> " · " + tr("Архив")
                    person && doc.closedTask -> " · " + tr("Закрытая задача")
                    else -> ""
                })
            }
        }
    }
}

@Composable
internal fun NoteStrip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
internal fun folderColor(index: Int): Color = with(MaterialTheme.colorScheme) {
    when (index) { 1 -> secondary; 2 -> tertiary; 3 -> error; else -> primary }
}

@Composable
internal fun NotesPane(
    entries: Collection<EntryEntity>, people: List<PersonEntity>, journal: List<JournalEntity>, today: Long,
    desktop: Boolean, save: (NoteEdit) -> Unit, back: @Composable (Boolean, () -> Unit) -> Unit,
    chatTemplate: @Composable (onAdded: () -> Unit) -> Unit = {},
    voice: @Composable ((String) -> Unit) -> Unit = {}, folderKey: String = "noteFolders",
    files: @Composable (EntryEntity) -> Unit,
) {
    val access = LocalDocuments.current ?: return
    val nav = LocalNotes.current ?: return
    val docs = access.documents
    val notes = remember(entries) { entries.filter { !it.deleted && it.entryType == EntryType.NOTE }.associate { it.id to NoteDraft.of(it) } }
    val options = LocalPlanner.current
    val local = options[folderKey]
    val folders = remember(notes, local) { noteFolders(notes.values, local) }
    val library = rememberSaveable(saver = NoteLibrary.saver) { NoteLibrary() }
    val listState = rememberLazyGridState()
    val page = library.page
    val path = library.path
    val query = library.query
    val order = library.order
    val includeArchive = library.archive
    LaunchedEffect(query, page, path, order, includeArchive) { listState.scrollToItem(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var heading by rememberSaveable { mutableStateOf("") }
    var sourceLine by remember { mutableStateOf<Int?>(null) }
    var headingLine by rememberSaveable { mutableStateOf<Int?>(null) }
    var graph by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<Long?>(null) }
    var pending by remember { mutableStateOf<Pair<String, NoteDraft>?>(null) }
    var trail by rememberSaveable { mutableStateOf(listOf<Triple<String, String, Int?>>()) }
    var recent by remember { mutableStateOf(listOf<String>()) }
    val positions = remember { mutableMapOf<String, Int>() }
    fun open(id: String?, section: String = "", follow: Boolean = false, line: Int? = null, jump: Int? = null) {
        val previous = selected
        if (!follow) trail = emptyList()
        else if (previous != null && (previous != id || heading != section || headingLine != line)) {
            trail = (trail + Triple(previous, heading, headingLine)).takeLast(40)
        }
        if (id != null) recent = (listOf(id) + (recent - id)).take(40)
        selected = id
        heading = section
        headingLine = line
        sourceLine = jump
        graph = null
    }
    // Системный обработчик может сохранить первую ссылку на ::goBack ещё до загрузки заметок.
    // Проверяем историю по текущим данным, в том числе после создания или удаления заметки.
    val notesForBack by rememberUpdatedState(notes)
    fun goBack() {
        if (graph != null) { graph = null; return }
        val index = trail.indexOfLast { notesForBack[it.first]?.trashed == false }
        if (index < 0) { open(null); return }
        val (id, section, line) = trail[index]
        trail = trail.take(index)
        selected = id
        heading = section
        headingLine = line
        sourceLine = null
        recent = (listOf(id) + (recent - id)).take(40)
    }
    fun create(draft: NoteDraft) {
        val id = UUID.randomUUID().toString()
        val initial = draft.copy(title = draft.title.ifBlank { tr("Без названия") })
        pending = id to initial
        save(NoteEdit(id, null, initial))
        open(id, follow = true)
    }
    fun day(date: Long) {
        val existing = notes.entries.firstOrNull { it.value.journalDay == date && !it.value.trashed }
        if (existing != null) open(existing.key, follow = true) else choosing = date
    }
    val active = LocalPaneVisible.current
    LaunchedEffect(nav.request, active) {
        val req = nav.request ?: return@LaunchedEffect
        if (!active) return@LaunchedEffect
        nav.request = null
        when {
            req.graph != null -> graph = req.graph
            req.day != null -> day(req.day)
            req.id != null -> open(req.id, req.heading, follow = true, line = req.headingLine, jump = req.sourceLine)
            else -> create(req.draft ?: NoteDraft())
        }
    }
    LaunchedEffect(notes) { if (pending?.first in notes) pending = null }
    choosing?.let { date ->
        fun start(fill: Boolean) {
            choosing = null
            create(NoteDraft(RuText.dateWithYear(date), if (fill) Notebook.journal(date, entries, journal) else "", journalDay = date))
        }
        AlertDialog(onDismissRequest = { choosing = null }, title = { Text(RuText.dateWithYear(date)) },
            text = { Text(tr("Добавить выполненные дела, переносы, привычки и события дня?")) },
            confirmButton = { PinButton({ start(true) }) { Text(tr("Заполнить")) } },
            dismissButton = { PinTextButton({ start(false) }) { Text(tr("Чистый лист")) } })
    }
    if (!desktop) {
        DisposableEffect(nav, selected != null || graph != null) {
            nav.fullScreen = selected != null || graph != null
            onDispose { nav.fullScreen = false }
        }
    }
    val switching = nav.switching && active
    back(active && (graph != null || selected != null), ::goBack)
    if (graph != null && !switching) {
        NoteGraph(docs, graph.orEmpty(), { graph = null }) { doc ->
            graph = null
            if (doc.note != null) open(doc.id, follow = true) else access.open(doc)
        }
        return
    }
    val withArchive = includeArchive && query.isNotBlank()
    val ordered = remember(entries, notes, page, path, withArchive, order) {
        val titles = if (order == NoteOrder.TITLE) notes.mapValues { Search.normalize(it.value.title) } else emptyMap()
        val compare = when (order) {
            NoteOrder.EDITED -> compareByDescending<EntryEntity> { it.updatedAt }
            NoteOrder.CREATED -> compareByDescending { it.createdAt }
            NoteOrder.TITLE -> compareBy { titles[it.id] }
        }
        entries.filter { e ->
            notes[e.id]?.visible(page, path, withArchive) == true
        }.sortedWith(compareByDescending<EntryEntity> { notes[it.id]?.pinned }.then(compare).thenBy { it.id })
    }
    val filtered = remember(ordered, notes, docs, query) {
        val words = Search.words(query.removePrefix("#"))
        if (words.isEmpty()) ordered else ordered.filter { docs.matchesNote(notes.getValue(it.id), words) }
    }
    fun newNote() {
        val folder = if (page == Shelf.FOLDER) path else ""
        create(NoteDraft(folder = folder, icon = folders[folder]?.icon.orEmpty(), color = folders[folder]?.color ?: 0,
            template = page == Shelf.TEMPLATES))
    }
    val shelves = remember(notes, folders) { noteShelves(notes.values, folders) }
    val id = selected
    val current = entries.firstOrNull { it.id == id && !it.deleted && it.entryType == EntryType.NOTE }
    val note = notes[id] ?: pending?.takeIf { it.first == id }?.second
    // В двухпанельном режиме меню слева и ещё не сохранённый редактор справа работают с одним черновиком.
    val buffer = remember(folderKey, id, note != null) { if (id != null && note != null) NoteBuffer(id, note, save) else null }
    // Ссылка меняет заметку в том же редакторе. При выходе к списку возвращаем и навигацию окна.
    if (desktop && buffer != null) DisposableEffect(nav) {
        nav.editorOpen = true
        onDispose {
            nav.editorOpen = false
            nav.fullScreen = false
        }
    }
    var moving by rememberSaveable { mutableStateOf<String?>(null) }
    var addingFolder by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(notes) {
        if (deleting != null && notes[deleting]?.trashed != true) deleting = null
        if (moving != null && notes[moving]?.trashed != false) {
            moving = null
            addingFolder = false
        }
    }
    val emptyFolder = page == Shelf.FOLDER && path in local.lineSequence() &&
        folders.keys.none { it.startsWith("$path/") } && notes.values.none { !it.trashed && it.folder == path }
    fun removeFolder() {
        options[folderKey] = local.lineSequence().filterNot { it == path }.joinToString("\n")
        library.select(NoteShelf(Shelf.ALL, 0))
    }
    fun change(target: String, edit: (NoteDraft) -> NoteDraft) {
        if (buffer != null && target == buffer.id) {
            buffer.value = edit(buffer.value)
            buffer.flush()
        } else {
            val before = notes[target] ?: return
            save(NoteEdit(target, before, edit(before)))
        }
    }
    fun act(target: String, command: NoteCommand) {
        when (command) {
            NoteCommand.PIN -> change(target) { it.copy(pinned = !it.pinned) }
            NoteCommand.MOVE -> moving = target
            NoteCommand.DELETE -> deleting = target
            NoteCommand.ARCHIVE, NoteCommand.TRASH, NoteCommand.RESTORE -> {
                change(target) {
                    if (command == NoteCommand.ARCHIVE) it.copy(archived = !it.archived)
                    else it.copy(trashed = command == NoteCommand.TRASH)
                }
                if (id == target) open(null)
            }
        }
    }
    val drag = remember(folderKey, active, switching, LocalWindowActive.current) { NoteDrag() }
    fun drop(target: String, to: NoteDrop) {
        val source = notes[target] ?: return
        if (source.trashed || source.folder == to.path) return
        when (val destination = to.path) {
            null -> { moving = target; addingFolder = true }
            "" -> change(target) { it.inFolder(null) }
            else -> folders[destination]?.let { folder -> change(target) { it.inFolder(folder) } }
        }
    }
    val moveId = moving
    if (addingFolder) {
        val initial = if (page == Shelf.FOLDER) "$path/" else ""
        NoteFolderDialog(initial, folders, local, { addingFolder = false; moving = null }) { name ->
            options[folderKey] = if (local.isEmpty()) name else "$local\n$name"
            addingFolder = false
            moving = null
            if (moveId == null) {
                library.query = ""
                library.select(NoteShelf(Shelf.FOLDER, 0, name))
                open(null)
            } else change(moveId) { it.inFolder(NoteDraft(folder = name)) }
        }
    } else if (moveId != null && moveId in notes) {
        MoveNoteDialog(notes.getValue(moveId).folder, folders, { moving = null }, { addingFolder = true }) { folder ->
            moving = null
            change(moveId) { it.inFolder(folder) }
        }
    }
    deleting?.let { target ->
        val removed = notes[target]
        if (removed?.trashed == true) DeleteNoteDialog(removed.title, { deleting = null }) {
            deleting = null
            save(NoteEdit(target, removed, removed, purge = true))
            if (id == target) open(null)
        }
    }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().onGloballyPositioned { drag.pane = it }
        .onPreviewKeyEvent {
            if (drag.id != null && it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                drag.clear()
                true
            } else false
        }) {
        val split = desktop && !nav.fullScreen && maxWidth >= 740.dp
        val wide = split && maxWidth >= 980.dp
        val sidebar = wide && library.showFolders
        val folderScroll = rememberScrollState()
        Row(Modifier.fillMaxSize().then(if (switching) Modifier.clearAndSetSemantics {} else Modifier)) {
            if (sidebar) {
                Column(Modifier.width(194.dp).padding(horizontal = 10.dp).scrollNoteFolders(drag, folderScroll).verticalScroll(folderScroll)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 60.dp)) {
                        Text(tr("Заметки"), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                        NoteAction(Icons.Default.Menu, tr("Скрыть папки")) { library.showFolders = false }
                    }
                    NoteShelves(shelves, page, path, drag, library::select)
                }
                VerticalDivider(color = colors.outlineVariant)
            }
            if (split || id == null) {
                NoteList(if (split) Modifier.width(if (wide) 328.dp else 304.dp) else Modifier.weight(1f),
                    library, shelves, desktop, split, wide, listState,
                    filtered, notes, id, today, { open(it) }, ::newNote, { graph = "" }, { day(today) }, nav::switch,
                    { moving = null; addingFolder = true }, if (emptyFolder) ::removeFolder else null, ::act, drag, ::drop) {
                    chatTemplate {
                        library.select(NoteShelf(Shelf.ALL, 0))
                        library.query = ""
                        library.order = NoteOrder.EDITED
                        open(null)
                    }
                }
                if (split) VerticalDivider(color = colors.outlineVariant)
            }
            if (split || id != null) Box(Modifier.weight(1f).fillMaxHeight()) {
                if (id == null || note == null || buffer == null) {
                    Column(Modifier.align(Alignment.Center).padding(20.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(PinIcons.Sheet, null, Modifier.size(40.dp), colors.primary)
                        Text(tr("Выберите заметку"), style = MaterialTheme.typography.titleLarge)
                        if (id != null) PinTextButton({ open(null) }) { Text(tr("Назад")) }
                        PinOutlinedButton(nav::switch) { Text(tr("Быстрый переход") + "   Ctrl+O") }
                        Text(tr("Новая заметка") + "   Ctrl+Shift+N", color = colors.onSurfaceVariant)
                    }
                } else key(id) {
                    NoteEditor(id, note, buffer, { act(id, it) }, current, notes, folders, entries, people, today, desktop,
                        heading, headingLine, sourceLine, { heading = ""; headingLine = null; sourceLine = null }, ::goBack, { open(null) }, { graph = "notes/" + id }, save, voice, files,
                        back, positions, trail.isNotEmpty(), split)
                }
            }
        }
        back(drag.id != null) { drag.clear() }
        notes[drag.id]?.let { NoteDragOverlay(drag, it, folders, sidebar, split) }
        if (switching) {
            val latest = remember(entries, recent) {
                (recent + entries.filter { it.entryType == EntryType.NOTE }.sortedByDescending { it.updatedAt }
                    .take(20).map { it.id }).distinct()
            }
            back(true) { nav.switching = false }
            NoteSwitcher(docs, latest, { nav.switching = false }, { open(it, follow = true) }, { create(NoteDraft(it)) })
        }
    }
}
